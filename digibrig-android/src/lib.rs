//! Blocking JNI calls intended for separate Android worker threads.

mod decimator;
mod receive_audio;
use std::{
    collections::HashMap,
    net::SocketAddr,
    sync::{
        Arc, Condvar, Mutex, MutexGuard, OnceLock,
        atomic::{AtomicI64, Ordering},
    },
    time::Duration,
};

use anyhow::{Context, Result, bail};
use digirig_bridge::{self as protocol, Control};
use ft8yl_digibrig_transport::{
    self as transport, AudioReceiver, AudioSender, ControlEvent, ControlReceiver, ControlSender,
};
use jni::{
    Env, EnvUnowned,
    errors::{self, ThrowRuntimeExAndDefault},
    jni_str,
    objects::{JByteArray, JClass, JString},
    strings::JNIString,
    sys::{JNI_FALSE, JNI_TRUE, jboolean, jbyteArray, jfloatArray, jint, jlong, jlongArray},
};
use quinn::{self, rustls::pki_types::CertificateDer};
use tokio::runtime::Runtime;

struct Client {
    runtime: Runtime,
    _endpoint: quinn::Endpoint,
    connection: quinn::Connection,
    control_send: Mutex<ControlState>,
    control_receive: Mutex<ControlReceiver>,
    audio_send: Mutex<AudioSender>,
    audio_receive: AudioReceiver,
    spectrum: Mutex<transport::Spectrum>,
    playout: Mutex<receive_audio::Receiver>,
    decimator: Mutex<receive_audio::Decimator>,
    ptt_ack: Mutex<Option<bool>>,
    ptt_ack_ready: Condvar,
}

struct ControlState {
    sender: ControlSender,
    ptt_active: bool,
    registration_pending: bool,
    generation: u64,
}

const PTT_REFRESH: Duration = Duration::from_millis(200);
/// At most this many frames (1 s) are handed to the decoder per 10 ms tick when catching up.
const CATCH_UP_FRAMES: usize = 100;
const CONTROL_TIMEOUT: Duration = Duration::from_millis(300);
const PTT_ACK_TIMEOUT: Duration = Duration::from_millis(750);
/// Releasing is not time-critical, and the router drops PTT on its own lease anyway; over mobile
/// data and a VPN the reply can take longer than a key acknowledgement may.
const PTT_RELEASE_ACK_TIMEOUT: Duration = Duration::from_millis(2_000);
/// Longer than any FT8 or FT4 transmission. Past it the transmit thread is presumed hung,
/// and refreshes stop so the router's lease unkeys the radio.
const MAX_PTT_HOLD: Duration = Duration::from_secs(20);

static CLIENTS: OnceLock<Mutex<HashMap<i64, Arc<Client>>>> = OnceLock::new();
static NEXT_ID: AtomicI64 = AtomicI64::new(1);

impl Client {
    fn close(&self, reason: &[u8]) {
        self.connection.close(0_u32.into(), reason);
    }
}

fn lock<'a, T>(mutex: &'a Mutex<T>, name: &str) -> Result<MutexGuard<'a, T>> {
    mutex
        .lock()
        .map_err(|_| anyhow::anyhow!("{name} unavailable"))
}

fn clients() -> &'static Mutex<HashMap<i64, Arc<Client>>> {
    CLIENTS.get_or_init(|| Mutex::new(HashMap::new()))
}
fn client(id: i64) -> Result<Arc<Client>> {
    lock(clients(), "client registry")?
        .get(&id)
        .cloned()
        .context("Digibrig session is closed")
}
fn reset_ptt_ack(client: &Client) -> Result<()> {
    *lock(&client.ptt_ack, "PTT acknowledgment")? = None;
    Ok(())
}

fn wait_ptt_ack(client: &Client, keyed: bool) -> Result<()> {
    let timeout = if keyed {
        PTT_ACK_TIMEOUT
    } else {
        PTT_RELEASE_ACK_TIMEOUT
    };
    let ack = lock(&client.ptt_ack, "PTT acknowledgment")?;
    let (ack, _) = client
        .ptt_ack_ready
        .wait_timeout_while(ack, timeout, |state| *state != Some(keyed))
        .map_err(|_| anyhow::anyhow!("PTT acknowledgment unavailable"))?;
    if *ack != Some(keyed) {
        bail!("router did not acknowledge CAT PTT");
    }
    Ok(())
}

fn jni_call<'local, T: Default>(
    mut env: EnvUnowned<'local>,
    operation: impl FnOnce(&mut Env<'local>) -> Result<T>,
) -> T {
    env.with_env(|env| match operation(env) {
        Ok(value) => Ok::<T, errors::Error>(value),
        Err(error) => {
            if !env.exception_check() {
                env.throw_new(
                    jni_str!("java/io/IOException"),
                    JNIString::new(format!("{error:#}")),
                )?;
            }
            Ok(T::default())
        }
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_connect(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    address: JString<'_>,
    cert: JByteArray<'_>,
    token: JString<'_>,
) -> jlong {
    jni_call(env, |env| -> Result<i64> {
        let address: SocketAddr = address
            .try_to_string(env)?
            .parse()
            .context("invalid Digibrig address")?;
        let certificate = CertificateDer::from(env.convert_byte_array(cert)?);
        let token = token.try_to_string(env)?;
        let runtime = tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .worker_threads(2)
            // quinn's drivers do the actual UDP sends of lease refreshes and TX audio here, so they
            // need the same audio priority as the threads that queue them.
            // SAFETY: setpriority on PRIO_PROCESS 0 changes only the calling thread on Linux.
            .on_thread_start(|| unsafe {
                libc::setpriority(libc::PRIO_PROCESS as _, 0, -19);
            })
            .build()?;
        let parts = runtime
            .block_on(transport::Session::connect(address, certificate, &token))?
            .split();
        let client = Arc::new(Client {
            runtime,
            _endpoint: parts.endpoint,
            connection: parts.connection,
            control_send: Mutex::new(ControlState {
                sender: parts.control_send,
                ptt_active: false,
                registration_pending: false,
                generation: 0,
            }),
            control_receive: Mutex::new(parts.control_receive),
            audio_send: Mutex::new(parts.audio_send),
            audio_receive: parts.audio_receive,
            spectrum: Mutex::new(parts.spectrum),
            // Cover the five-second audio timeout, including the refill cushion. Audio that
            // queued up is played out late instead of overflowing, resyncing and being lost.
            playout: Mutex::new(receive_audio::Receiver::with_capacity(true, 512)),
            decimator: Mutex::new(receive_audio::Decimator::default()),
            ptt_ack: Mutex::new(None),
            ptt_ack_ready: Condvar::new(),
        });
        let id = NEXT_ID.fetch_add(1, Ordering::Relaxed);
        lock(clients(), "client registry")?.insert(id, client);
        Ok(id)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_close(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
) {
    jni_call(env, |_| -> Result<()> {
        let removed = lock(clients(), "client registry")?.remove(&id);
        if let Some(client) = removed {
            client.close(b"client disconnect");
        }
        Ok(())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_sendSerial(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
    bytes: JByteArray<'_>,
) {
    jni_call(env, |env| -> Result<()> {
        let client = client(id)?;
        let bytes = env.convert_byte_array(bytes)?;
        send_control(&client, &Control::Serial { bytes })
    })
}

/// A stalled stream must not hold `control_send` and block the PTT release behind it.
/// A timed-out frame may be half written, so the connection cannot be reused.
fn send_control(client: &Client, message: &Control) -> Result<()> {
    let mut send = lock(&client.control_send, "control sender")?;
    let sent = client
        .runtime
        .block_on(async { tokio::time::timeout(CONTROL_TIMEOUT, send.sender.send(message)).await });
    match sent {
        Ok(Ok(())) => Ok(()),
        Ok(Err(error)) => {
            client.close(b"control send failed");
            Err(error)
        }
        Err(error) => {
            client.close(b"control send timed out");
            Err(error.into())
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_setBaud(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
    baud: jint,
) {
    jni_call(env, |_| -> Result<()> {
        if !(300..=4_000_000).contains(&baud) {
            bail!("unsupported serial baud rate");
        }
        let client = client(id)?;
        send_control(&client, &Control::SerialSettings { baud: baud as u32 })
    })
}

/// CAT keying is available only if the router explicitly advertised its lease.
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_supportsCatPtt(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
) -> jboolean {
    jni_call(env, |_| -> Result<jboolean> {
        let client = client(id)?;
        let state = lock(&client.control_send, "control sender")?;
        Ok(if state.sender.supports_teardown() {
            JNI_TRUE
        } else {
            JNI_FALSE
        })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_txLeadMillis(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
) -> jint {
    jni_call(env, |_| -> Result<jint> {
        let client = client(id)?;
        let state = lock(&client.control_send, "control sender")?;
        Ok(jint::try_from(state.sender.tx_lead_ms()).unwrap_or(0))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_stageAudio(
    env: EnvUnowned<'_>, _: JClass<'_>, id: jlong, pcm: JByteArray<'_>,
) {
    jni_call(env, |env| -> Result<()> {
        let client = client(id)?;
        let bytes = env.convert_byte_array(pcm)?;
        let mut audio = lock(&client.audio_send, "audio sender")?;
        client.runtime.block_on(audio.stage(&bytes))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_confirmPrefix(
    env: EnvUnowned<'_>, _: JClass<'_>, id: jlong,
) {
    jni_call(env, |_| -> Result<()> {
        let client = client(id)?;
        let mut audio = lock(&client.audio_send, "audio sender")?;
        client.runtime.block_on(audio.confirm_prefix())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_activateAudio(
    env: EnvUnowned<'_>, _: JClass<'_>, id: jlong,
) {
    jni_call(env, |_| -> Result<()> {
        let client = client(id)?;
        let mut audio = lock(&client.audio_send, "audio sender")?;
        client.runtime.block_on(audio.activate())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_discardPendingAudio(
    env: EnvUnowned<'_>, _: JClass<'_>, id: jlong,
) {
    jni_call(env, |_| -> Result<()> {
        let client = client(id)?;
        lock(&client.audio_send, "audio sender")?.discard_pending();
        Ok(())
    })
}

// Wait for the router to acknowledge the release lease before permitting any key bytes.
fn arm_cat_ptt(client: &Arc<Client>, off: Vec<u8>) -> Result<u64> {
    let generation;
    {
        let mut state = lock(&client.control_send, "control sender")?;
        if !state.sender.supports_teardown() {
            bail!("router does not support the teardown watchdog");
        }
        if state.ptt_active {
            bail!("CAT PTT already active");
        }
        reset_ptt_ack(client)?;
        let sent = client.runtime.block_on(async {
            tokio::time::timeout(CONTROL_TIMEOUT, async {
                state.sender.register_teardown(&[off]).await?;
                state.sender.arm_teardown().await
            })
            .await
        });
        match sent {
            Ok(Ok(())) => {
                state.generation = state.generation.wrapping_add(1);
                generation = state.generation;
                state.ptt_active = true;
                state.registration_pending = true;
            }
            Ok(Err(error)) => {
                client.close(b"CAT PTT start failed");
                return Err(error);
            }
            Err(error) => {
                client.close(b"CAT PTT start timed out");
                return Err(error.into());
            }
        }
    }
    let weak = Arc::downgrade(client);
    std::thread::Builder::new()
        .name("digibrig-ptt-lease".into())
        .spawn(move || {
            // Android starves a backgrounded app's threads for up to a second; a missed refresh
            // makes the router unkey mid-transmission. Run at the audio thread priority (-19).
            // SAFETY: setpriority on PRIO_PROCESS 0 changes only the calling thread on Linux.
            unsafe { libc::setpriority(libc::PRIO_PROCESS as _, 0, -19) };
            let keyed_at = std::time::Instant::now();
            loop {
                std::thread::sleep(PTT_REFRESH);
                if keyed_at.elapsed() > MAX_PTT_HOLD {
                    break;
                }
                let Some(client) = weak.upgrade() else {
                    break;
                };
                let Ok(mut state) = client.control_send.lock() else {
                    client.close(b"CAT PTT state unavailable");
                    break;
                };
                if !state.ptt_active || state.generation != generation {
                    break;
                }
                let refreshed = client.runtime.block_on(async {
                    tokio::time::timeout(CONTROL_TIMEOUT, state.sender.refresh_teardown()).await
                });
                if !matches!(refreshed, Ok(Ok(()))) {
                    state.ptt_active = false;
                    client.close(b"CAT PTT refresh failed");
                    break;
                }
            }
        })
        .inspect_err(|_| {
            // The router will unkey on close even if a refresh thread cannot be started.
            client.close(b"CAT PTT refresh unavailable");
        })?;
    if let Err(error) = wait_ptt_ack(client, true) {
        if let Ok(mut state) = client.control_send.lock() {
            state.ptt_active = false;
            state.generation = state.generation.wrapping_add(1);
        }
        client.close(b"CAT PTT acknowledgment missing");
        return Err(error);
    }
    Ok(generation)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_armCatPtt(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
    off: JByteArray<'_>,
) -> jlong {
    jni_call(env, |env| -> Result<jlong> {
        let client = client(id)?;
        let off = env.convert_byte_array(off)?;
        if off.is_empty() || off.len() > transport::MAX_COMMAND_BYTES {
            bail!("invalid CAT PTT release command length");
        }
        let generation = arm_cat_ptt(&client, off)?;
        let state = lock(&client.control_send, "control sender")?;
        if !state.ptt_active || state.generation != generation {
            bail!("CAT PTT start was cancelled");
        }
        Ok(generation as jlong)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_sendCatPtt(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
    generation: jlong,
    bytes: JByteArray<'_>,
) {
    jni_call(env, |env| -> Result<()> {
        let client = client(id)?;
        let bytes = env.convert_byte_array(bytes)?;
        if bytes.is_empty() || bytes.len() > transport::MAX_COMMAND_BYTES {
            bail!("invalid CAT PTT command length");
        }
        let mut state = lock(&client.control_send, "control sender")?;
        if !state.ptt_active || state.generation != generation as u64 {
            bail!("CAT PTT start was cancelled");
        }
        let sent = client.runtime.block_on(async {
            tokio::time::timeout(
                CONTROL_TIMEOUT,
                state.sender.send(&Control::Serial { bytes }),
            )
            .await
        });
        if !matches!(sent, Ok(Ok(()))) {
            state.ptt_active = false;
            state.generation = state.generation.wrapping_add(1);
            client.close(b"CAT PTT key failed");
            bail!("could not send CAT PTT key command");
        }
        Ok(())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_stopCatPtt(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
) {
    jni_call(env, |_| -> Result<()> {
        let client = client(id)?;
        {
            let mut state = lock(&client.control_send, "control sender")?;
            if !state.ptt_active {
                return Ok(());
            }
            state.ptt_active = false;
            state.generation = state.generation.wrapping_add(1);
            reset_ptt_ack(&client)?;
            let stopped = client.runtime.block_on(async {
                tokio::time::timeout(CONTROL_TIMEOUT, state.sender.run_teardown()).await
            });
            match stopped {
                Ok(Ok(())) => (),
                Ok(Err(error)) => {
                    client.close(b"CAT PTT stop failed");
                    return Err(error);
                }
                Err(error) => {
                    client.close(b"CAT PTT stop timed out");
                    return Err(error.into());
                }
            }
        }
        if let Ok(mut audio) = client.audio_send.try_lock() {
            audio.finish_inactive();
        }
        if let Err(error) = wait_ptt_ack(&client, false) {
            client.close(b"CAT PTT release acknowledgment missing");
            return Err(error);
        }
        Ok(())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_readSerial(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
) -> jbyteArray {
    jni_call(env, |env| -> Result<jbyteArray> {
        let client = client(id)?;
        let mut receive = lock(&client.control_receive, "control receiver")?;
        loop {
            match client.runtime.block_on(receive.read_event())? {
                ControlEvent::Message(Control::Serial { bytes }) => {
                    drop(receive);
                    return Ok(env.byte_array_from_slice(&bytes)?.into_raw());
                }
                ControlEvent::Message(Control::Error { message }) => bail!("router: {message}"),
                ControlEvent::TeardownState { armed: keyed } => {
                    let unexpected_release = if !keyed {
                        let mut state = lock(&client.control_send, "control sender")?;
                        if state.registration_pending {
                            state.registration_pending = false;
                            continue;
                        }
                        let active = state.ptt_active;
                        if active {
                            state.ptt_active = false;
                            state.generation = state.generation.wrapping_add(1);
                        }
                        active
                    } else {
                        false
                    };
                    *lock(&client.ptt_ack, "PTT acknowledgment")? = Some(keyed);
                    client.ptt_ack_ready.notify_all();
                    if unexpected_release {
                        client.close(b"CAT PTT lease expired");
                        bail!("router released CAT PTT unexpectedly");
                    }
                }
                _ => bail!("unexpected control message"),
            }
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_sendAudio(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
    pcm: JByteArray<'_>,
) {
    jni_call(env, |env| -> Result<()> {
        let client = client(id)?;
        // Called every 10 ms while transmitting: copy into a stack frame, not a new Vec.
        if pcm.len(env)? != protocol::PCM_BYTES {
            bail!("expected one 10 ms PCM frame");
        }
        let mut frame = [0_i8; protocol::PCM_BYTES];
        pcm.get_region(env, 0, &mut frame)?;
        let mut send = lock(&client.audio_send, "audio sender")?;
        client.runtime.block_on(send.send(&frame.map(|byte| byte as u8)))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_setReceiveRate(
    env: EnvUnowned<'_>, _: JClass<'_>, id: jlong, hz: jint,
) {
    jni_call(env, |_| -> Result<()> {
        if !matches!(hz, 12000 | 48000) { bail!("invalid receive rate"); }
        let client = client(id)?;
        let mut state = lock(&client.control_send, "control sender")?;
        let sent = client.runtime.block_on(async {
            tokio::time::timeout(CONTROL_TIMEOUT, state.sender.receive_rate(hz as u32)).await
        });
        if !matches!(sent, Ok(Ok(()))) {
            client.close(b"receive rate command failed");
            bail!("receive rate command failed");
        }
        let mut rx = lock(&client.playout, "playout")?;
        if rx.samples != hz as usize / 100 {
            rx.set_rate(hz as usize);
            *lock(&client.decimator, "audio filter")? = receive_audio::Decimator::default();
        }
        Ok(())
    })
}

/// Read and enqueue a datagram. Call on one dedicated reader thread.
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_bufferAudio(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
) {
    jni_call(env, |_| -> Result<()> {
        let client = client(id)?;
        loop {
            if let Some((sequence, pcm, samples)) =
                client.runtime.block_on(client.audio_receive.receive_capture())?
            {
                let mut playout = lock(&client.playout, "playout")?;
                if samples != playout.samples { continue; }
                playout.push(sequence, &pcm);
                return Ok(());
            }
        }
    })
}

/// Connection-wide QUIC counters and current smoothed RTT and congestion window.
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_pathStats(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
) -> jlongArray {
    jni_call(env, |env| -> Result<jlongArray> {
        let path = client(id)?.connection.stats().path;
        let values = [
            path.rtt.as_micros() as u64,
            path.cwnd,
            path.sent_packets,
            path.lost_packets,
            path.congestion_events,
        ].map(|v| jlong::try_from(v).unwrap_or(jlong::MAX));
        let array = env.new_long_array(values.len())?;
        array.set_region(env, 0, &values)?;
        Ok(array.into_raw())
    })
}

/// Receive playout totals for diagnostics: missing frames (played as silence), late frames
/// (dropped), resyncs (the backlog dropped, which shifts the audio timeline) and refill frames
/// (silence while the buffer rebuilds its depth, left out of the receive audio).
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_receiveStats(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
) -> jlongArray {
    jni_call(env, |env| -> Result<jlongArray> {
        let client = client(id)?;
        let stats = lock(&client.playout, "playout")?.stats();
        let totals = [stats.missing, stats.late, stats.resyncs, stats.rebuffering]
            .map(|total| jlong::try_from(total).unwrap_or(jlong::MAX));
        let array = env.new_long_array(totals.len())?;
        array.set_region(env, 0, &totals)?;
        Ok(array.into_raw())
    })
}

/// Render on a stable 10 ms clock, independently of packet arrival.
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_renderAudio(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
    monitor: jboolean,
) -> jfloatArray {
    jni_call(env, |env| -> Result<jfloatArray> {
        let client = client(id)?;
        let mut playout = lock(&client.playout, "playout")?;
        let mut decimator = lock(&client.decimator, "audio filter")?;
        let backlog = playout
            .buffered_frames()
            .saturating_sub(playout.target_frames() + 2);
        let mut output =
            Vec::with_capacity(protocol::FRAME_SAMPLES / 4 * backlog.clamp(1, CATCH_UP_FRAMES));
        // One frame per 10 ms tick, plus any backlog beyond the target: after Android froze the
        // app, the queued audio reaches the decoder at once instead of lagging (and shifting DT)
        // until the 0.1% clock correction slowly drains it.
        playout.monitoring = monitor != JNI_FALSE;
        receive_audio::render_tick(&mut playout, &mut decimator, &mut output, CATCH_UP_FRAMES);
        // One JNI transfer. The decoder block is followed by four times
        // as many full-band monitor samples only in Phone mode.
        if playout.monitoring {
            if playout.samples != protocol::FRAME_SAMPLES { output.clear(); }
            output.extend_from_slice(&playout.monitor);
        }
        let array = env.new_float_array(output.len())?;
        array.set_region(env, 0, &output)?;
        Ok(array.into_raw())
    })
}

/// A separate low-priority stream. A missing card, old bridge, or partial
/// response drops only this subscription. Never consume a decoder datagram.
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_spectrumRow(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
    dial: jlong,
    width: jint,
    span: jint,
    center: f32,
    restore: jboolean,
) -> jbyteArray {
    jni_call(env, |env| -> Result<jbyteArray> {
        let client = client(id)?;
        let mut spectrum = lock(&client.spectrum, "spectrum")?;
        if width == 0 {
            if dial == 0 {
                spectrum.close();
                return Ok(std::ptr::null_mut());
            }
            let supported = client.runtime.block_on(async {
                tokio::time::timeout(
                    Duration::from_millis(1500),
                    spectrum.cache(&client.connection, dial.try_into()?),
                )
                .await
                .context("I/Q cache timed out")?
            })?;
            return if supported {
                Ok(env.byte_array_from_slice(&[])?.into_raw())
            } else {
                Ok(std::ptr::null_mut())
            };
        }
        let view = transport::iq::View::new(
            dial.try_into()?, width.try_into()?, span.try_into()?, center,
        )?;
        let row = client.runtime.block_on(async {
            tokio::time::timeout(
                Duration::from_millis(1500),
                spectrum.read(&client.connection, view, restore != JNI_FALSE),
            )
            .await
            .context("I/Q stream timed out")?
        })?;
        Ok(env.byte_array_from_slice(&row)?.into_raw())
    })
}
