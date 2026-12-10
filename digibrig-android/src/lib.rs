//! Blocking JNI calls intended for separate Android worker threads.

mod receive_audio;
use std::{
    collections::HashMap,
    net::SocketAddr,
    sync::{
        Arc, Condvar, Mutex, OnceLock,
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
    objects::{JByteArray, JClass, JObjectArray, JString},
    strings::JNIString,
    sys::{JNI_FALSE, JNI_TRUE, jboolean, jbyteArray, jfloatArray, jint, jlong, jobjectArray},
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
    playout: Mutex<protocol::playout::Playout>,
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
/// Longer than any FT8 or FT4 transmission. Past it the transmit thread is presumed hung,
/// and refreshes stop so the router's lease unkeys the radio.
const MAX_PTT_HOLD: Duration = Duration::from_secs(20);

static CLIENTS: OnceLock<Mutex<HashMap<i64, Arc<Client>>>> = OnceLock::new();
static NEXT_ID: AtomicI64 = AtomicI64::new(1);

fn clients() -> &'static Mutex<HashMap<i64, Arc<Client>>> {
    CLIENTS.get_or_init(|| Mutex::new(HashMap::new()))
}
fn client(id: i64) -> Result<Arc<Client>> {
    clients()
        .lock()
        .map_err(|_| anyhow::anyhow!("client registry unavailable"))?
        .get(&id)
        .cloned()
        .context("Digibrig session is closed")
}
fn reset_ptt_ack(client: &Client) -> Result<()> {
    *client
        .ptt_ack
        .lock()
        .map_err(|_| anyhow::anyhow!("PTT acknowledgment unavailable"))? = None;
    Ok(())
}

fn wait_ptt_ack(client: &Client, keyed: bool) -> Result<()> {
    let ack = client
        .ptt_ack
        .lock()
        .map_err(|_| anyhow::anyhow!("PTT acknowledgment unavailable"))?;
    let (ack, _) = client
        .ptt_ack_ready
        .wait_timeout_while(ack, PTT_ACK_TIMEOUT, |state| *state != Some(keyed))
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
            // 3 s of room: when Android freezes the app for a second or so, the receive audio that
            // queued up is played out late instead of overflowing, resyncing and being lost.
            playout: Mutex::new(protocol::playout::Playout::with_capacity(true, 300)),
            decimator: Mutex::new(receive_audio::Decimator::default()),
            ptt_ack: Mutex::new(None),
            ptt_ack_ready: Condvar::new(),
        });
        let id = NEXT_ID.fetch_add(1, Ordering::Relaxed);
        clients()
            .lock()
            .map_err(|_| anyhow::anyhow!("client registry unavailable"))?
            .insert(id, client);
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
        let removed = clients()
            .lock()
            .map_err(|_| anyhow::anyhow!("client registry unavailable"))?
            .remove(&id);
        if let Some(client) = removed {
            client.connection.close(0_u32.into(), b"client disconnect");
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
    let mut send = client
        .control_send
        .lock()
        .map_err(|_| anyhow::anyhow!("control sender unavailable"))?;
    let sent = client
        .runtime
        .block_on(async { tokio::time::timeout(CONTROL_TIMEOUT, send.sender.send(message)).await });
    match sent {
        Ok(Ok(())) => Ok(()),
        Ok(Err(error)) => {
            client
                .connection
                .close(0_u32.into(), b"control send failed");
            Err(error)
        }
        Err(error) => {
            client
                .connection
                .close(0_u32.into(), b"control send timed out");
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
        let state = client
            .control_send
            .lock()
            .map_err(|_| anyhow::anyhow!("control sender unavailable"))?;
        Ok(if state.sender.supports_teardown() {
            JNI_TRUE
        } else {
            JNI_FALSE
        })
    })
}

// Wait for the router to acknowledge the release lease before permitting any key bytes.
fn arm_cat_ptt(client: &Arc<Client>, off: Vec<u8>) -> Result<u64> {
    let generation;
    {
        let mut state = client
            .control_send
            .lock()
            .map_err(|_| anyhow::anyhow!("control sender unavailable"))?;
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
                client
                    .connection
                    .close(0_u32.into(), b"CAT PTT start failed");
                return Err(error);
            }
            Err(error) => {
                client
                    .connection
                    .close(0_u32.into(), b"CAT PTT start timed out");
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
                    client
                        .connection
                        .close(0_u32.into(), b"CAT PTT state unavailable");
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
                    client
                        .connection
                        .close(0_u32.into(), b"CAT PTT refresh failed");
                    break;
                }
            }
        })
        .inspect_err(|_| {
            // The router will unkey on close even if a refresh thread cannot be started.
            client
                .connection
                .close(0_u32.into(), b"CAT PTT refresh unavailable");
        })?;
    if let Err(error) = wait_ptt_ack(client, true) {
        if let Ok(mut state) = client.control_send.lock() {
            state.ptt_active = false;
            state.generation = state.generation.wrapping_add(1);
        }
        client
            .connection
            .close(0_u32.into(), b"CAT PTT acknowledgment missing");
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
        if off.is_empty() || off.len() > 256 {
            bail!("invalid CAT PTT release command length");
        }
        let generation = arm_cat_ptt(&client, off)?;
        let state = client
            .control_send
            .lock()
            .map_err(|_| anyhow::anyhow!("control sender unavailable"))?;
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
        if bytes.is_empty() || bytes.len() > 256 {
            bail!("invalid CAT PTT command length");
        }
        let mut state = client
            .control_send
            .lock()
            .map_err(|_| anyhow::anyhow!("control sender unavailable"))?;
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
            client.connection.close(0_u32.into(), b"CAT PTT key failed");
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
            let mut state = client
                .control_send
                .lock()
                .map_err(|_| anyhow::anyhow!("control sender unavailable"))?;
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
                    client
                        .connection
                        .close(0_u32.into(), b"CAT PTT stop failed");
                    return Err(error);
                }
                Err(error) => {
                    client
                        .connection
                        .close(0_u32.into(), b"CAT PTT stop timed out");
                    return Err(error.into());
                }
            }
        }
        if let Err(error) = wait_ptt_ack(&client, false) {
            client
                .connection
                .close(0_u32.into(), b"CAT PTT release acknowledgment missing");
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
        let mut receive = client
            .control_receive
            .lock()
            .map_err(|_| anyhow::anyhow!("control receiver unavailable"))?;
        loop {
            match client.runtime.block_on(receive.read_event())? {
                ControlEvent::Message(Control::Serial { bytes }) => {
                    drop(receive);
                    return Ok(env.byte_array_from_slice(&bytes)?.into_raw());
                }
                ControlEvent::Message(Control::Error { message }) => bail!("router: {message}"),
                ControlEvent::TeardownState { armed: keyed } => {
                    let unexpected_release = if !keyed {
                        let mut state = client
                            .control_send
                            .lock()
                            .map_err(|_| anyhow::anyhow!("control sender unavailable"))?;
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
                    *client
                        .ptt_ack
                        .lock()
                        .map_err(|_| anyhow::anyhow!("PTT acknowledgment unavailable"))? =
                        Some(keyed);
                    client.ptt_ack_ready.notify_all();
                    if unexpected_release {
                        client
                            .connection
                            .close(0_u32.into(), b"CAT PTT lease expired");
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
        let pcm = env.convert_byte_array(pcm)?;
        let mut send = client
            .audio_send
            .lock()
            .map_err(|_| anyhow::anyhow!("audio sender unavailable"))?;
        send.send(&pcm)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_readAudio(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
) -> jbyteArray {
    jni_call(env, |env| -> Result<jbyteArray> {
        let client = client(id)?;
        loop {
            if let Some((seq, pcm)) = client.runtime.block_on(client.audio_receive.receive())? {
                let mut frame = Vec::with_capacity(4 + protocol::PCM_BYTES);
                frame.extend_from_slice(&seq.to_be_bytes());
                frame.extend_from_slice(&pcm);
                return Ok(env.byte_array_from_slice(&frame)?.into_raw());
            }
        }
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
            if let Some((sequence, pcm)) =
                client.runtime.block_on(client.audio_receive.receive())?
            {
                let mut playout = client
                    .playout
                    .lock()
                    .map_err(|_| anyhow::anyhow!("playout unavailable"))?;
                playout.push(sequence, &pcm);
                return Ok(());
            }
        }
    })
}

/// Render on a stable 10 ms clock, independently of packet arrival.
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_renderAudio(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    id: jlong,
) -> jfloatArray {
    jni_call(env, |env| -> Result<jfloatArray> {
        let client = client(id)?;
        let mut playout = client
            .playout
            .lock()
            .map_err(|_| anyhow::anyhow!("playout unavailable"))?;
        let mut decimator = client
            .decimator
            .lock()
            .map_err(|_| anyhow::anyhow!("audio filter unavailable"))?;
        let mut samples = [0_i16; protocol::FRAME_SAMPLES];
        let mut output = Vec::with_capacity(protocol::FRAME_SAMPLES / 4);
        // One frame per 10 ms tick, plus any backlog beyond the target: after Android froze the
        // app, the queued audio reaches the decoder at once instead of lagging (and shifting DT)
        // until the 0.1% clock correction slowly drains it.
        let mut frames = 0;
        loop {
            playout.render(&mut samples);
            decimator.process(&samples, &mut output);
            frames += 1;
            if frames >= CATCH_UP_FRAMES || playout.buffered_frames() <= playout.target_frames() + 2 {
                break;
            }
        }
        let array = env.new_float_array(output.len())?;
        array.set_region(env, 0, &output)?;
        Ok(array.into_raw())
    })
}

/// Discovery returns candidate endpoints only; authentication happens at connect.
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_discover(
    env: EnvUnowned<'_>,
    _: JClass<'_>,
    timeout_ms: jint,
) -> jobjectArray {
    jni_call(env, |env| -> Result<jobjectArray> {
        if !(1..=10_000).contains(&timeout_ms) {
            bail!("invalid discovery timeout");
        }
        let runtime = tokio::runtime::Builder::new_current_thread()
            .enable_all()
            .build()?;
        let addresses = runtime.block_on(protocol::discovery::discover(
            std::time::Duration::from_millis(timeout_ms as u64),
        ))?;
        let array = JObjectArray::<JString>::new(env, addresses.len(), JString::null())?;
        for (index, address) in addresses.into_iter().enumerate() {
            let text = env.new_string(address.to_string())?;
            array.set_element(env, index, text)?;
        }
        Ok(array.into_raw())
    })
}
