//! Blocking JNI calls intended for separate Android worker threads.

mod receive_audio;
use std::{
    collections::HashMap,
    net::SocketAddr,
    ptr,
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
    JNIEnv,
    objects::{JByteArray, JClass, JString},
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
const CONTROL_TIMEOUT: Duration = Duration::from_millis(300);
const PTT_ACK_TIMEOUT: Duration = Duration::from_millis(750);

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

fn throw(env: &mut JNIEnv<'_>, err: impl std::fmt::Display) {
    let _ = env.throw_new("java/io/IOException", format!("{err:#}"));
}
fn string(env: &mut JNIEnv<'_>, value: &JString<'_>) -> Result<String> {
    Ok(env.get_string(value)?.into())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_connect(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    address: JString<'_>,
    cert: JByteArray<'_>,
    token: JString<'_>,
) -> jlong {
    let result = (|| -> Result<i64> {
        let address: SocketAddr = string(&mut env, &address)?
            .parse()
            .context("invalid Digibrig address")?;
        let certificate = CertificateDer::from(env.convert_byte_array(cert)?);
        let token = string(&mut env, &token)?;
        let runtime = tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .worker_threads(2)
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
            playout: Mutex::new(protocol::playout::Playout::new(true)),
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
    })();
    match result {
        Ok(id) => id,
        Err(err) => {
            throw(&mut env, err);
            0
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_close(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
) {
    let result = (|| -> Result<()> {
        let removed = clients()
            .lock()
            .map_err(|_| anyhow::anyhow!("client registry unavailable"))?
            .remove(&id);
        if let Some(client) = removed {
            client.connection.close(0_u32.into(), b"client disconnect");
        }
        Ok(())
    })();
    if let Err(err) = result {
        throw(&mut env, err);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_sendSerial(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
    bytes: JByteArray<'_>,
) {
    let result = (|| -> Result<()> {
        let client = client(id)?;
        let bytes = env.convert_byte_array(bytes)?;
        let mut send = client
            .control_send
            .lock()
            .map_err(|_| anyhow::anyhow!("control sender unavailable"))?;
        client
            .runtime
            .block_on(send.sender.send(&Control::Serial { bytes }))
    })();
    if let Err(err) = result {
        throw(&mut env, err);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_setBaud(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
    baud: jint,
) {
    let result = (|| -> Result<()> {
        if !(300..=4_000_000).contains(&baud) {
            bail!("unsupported serial baud rate");
        }
        let client = client(id)?;
        let mut send = client
            .control_send
            .lock()
            .map_err(|_| anyhow::anyhow!("control sender unavailable"))?;
        client.runtime.block_on(
            send.sender
                .send(&Control::SerialSettings { baud: baud as u32 }),
        )
    })();
    if let Err(err) = result {
        throw(&mut env, err);
    }
}

/// CAT keying is available only if the router explicitly advertised its lease.
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_supportsCatPtt(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
) -> jboolean {
    let result = (|| -> Result<bool> {
        let client = client(id)?;
        let state = client
            .control_send
            .lock()
            .map_err(|_| anyhow::anyhow!("control sender unavailable"))?;
        Ok(state.sender.supports_teardown())
    })();
    match result {
        Ok(true) => JNI_TRUE,
        Ok(false) => JNI_FALSE,
        Err(err) => {
            throw(&mut env, err);
            JNI_FALSE
        }
    }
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
            loop {
                std::thread::sleep(PTT_REFRESH);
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
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
    off: JByteArray<'_>,
) -> jlong {
    let result = (|| -> Result<u64> {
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
        Ok(generation)
    })();
    match result {
        Ok(generation) => generation as jlong,
        Err(err) => {
            throw(&mut env, err);
            0
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_sendCatPtt(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
    generation: jlong,
    bytes: JByteArray<'_>,
) {
    let result = (|| -> Result<()> {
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
    })();
    if let Err(err) = result {
        throw(&mut env, err);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_stopCatPtt(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
) {
    let result = (|| -> Result<()> {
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
    })();
    if let Err(err) = result {
        throw(&mut env, err);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_readSerial(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
) -> jbyteArray {
    let result = (|| -> Result<Vec<u8>> {
        let client = client(id)?;
        let mut receive = client
            .control_receive
            .lock()
            .map_err(|_| anyhow::anyhow!("control receiver unavailable"))?;
        loop {
            match client.runtime.block_on(receive.read_event())? {
                ControlEvent::Message(Control::Serial { bytes }) => return Ok(bytes),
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
    })();
    match result.and_then(|data| Ok(env.byte_array_from_slice(&data)?.into_raw())) {
        Ok(value) => value,
        Err(err) => {
            throw(&mut env, err);
            ptr::null_mut()
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_sendAudio(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
    pcm: JByteArray<'_>,
) {
    let result = (|| -> Result<()> {
        let client = client(id)?;
        let pcm = env.convert_byte_array(pcm)?;
        let mut send = client
            .audio_send
            .lock()
            .map_err(|_| anyhow::anyhow!("audio sender unavailable"))?;
        send.send(&pcm)
    })();
    if let Err(err) = result {
        throw(&mut env, err);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_readAudio(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
) -> jbyteArray {
    let result = (|| -> Result<Vec<u8>> {
        let client = client(id)?;
        loop {
            if let Some((seq, pcm)) = client.runtime.block_on(client.audio_receive.receive())? {
                let mut frame = Vec::with_capacity(4 + protocol::PCM_BYTES);
                frame.extend_from_slice(&seq.to_be_bytes());
                frame.extend_from_slice(&pcm);
                return Ok(frame);
            }
        }
    })();
    match result.and_then(|data| Ok(env.byte_array_from_slice(&data)?.into_raw())) {
        Ok(value) => value,
        Err(err) => {
            throw(&mut env, err);
            ptr::null_mut()
        }
    }
}

/// Read and enqueue a datagram. Call on one dedicated reader thread.
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_bufferAudio(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
) {
    let result = (|| -> Result<()> {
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
    })();
    if let Err(error) = result {
        throw(&mut env, error);
    }
}

/// Render on a stable 10 ms clock, independently of packet arrival.
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_renderAudio(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    id: jlong,
) -> jfloatArray {
    let result = (|| -> Result<jfloatArray> {
        let client = client(id)?;
        let mut samples = [0_i16; protocol::FRAME_SAMPLES];
        client
            .playout
            .lock()
            .map_err(|_| anyhow::anyhow!("playout unavailable"))?
            .render(&mut samples);
        let mut output = Vec::with_capacity(protocol::FRAME_SAMPLES / 4);
        client
            .decimator
            .lock()
            .map_err(|_| anyhow::anyhow!("audio filter unavailable"))?
            .process(&samples, &mut output);
        let array = env.new_float_array(output.len() as i32)?;
        env.set_float_array_region(&array, 0, &output)?;
        Ok(array.into_raw())
    })();
    match result {
        Ok(value) => value,
        Err(error) => {
            throw(&mut env, error);
            ptr::null_mut()
        }
    }
}

/// Discovery returns candidate endpoints only; authentication happens at connect.
#[unsafe(no_mangle)]
pub extern "system" fn Java_radio_yl3ask_ft8yl_digibrig_DigibrigNative_discover(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    timeout_ms: jint,
) -> jobjectArray {
    let result = (|| -> Result<jobjectArray> {
        if !(1..=10_000).contains(&timeout_ms) {
            bail!("invalid discovery timeout");
        }
        let runtime = tokio::runtime::Builder::new_current_thread()
            .enable_all()
            .build()?;
        let addresses = runtime.block_on(protocol::discovery::discover(
            std::time::Duration::from_millis(timeout_ms as u64),
        ))?;
        let array = env.new_object_array(
            addresses.len() as i32,
            "java/lang/String",
            jni::objects::JObject::null(),
        )?;
        for (index, address) in addresses.into_iter().enumerate() {
            let text = env.new_string(address.to_string())?;
            env.set_object_array_element(&array, index as i32, text)?;
        }
        Ok(array.into_raw())
    })();
    match result {
        Ok(array) => array,
        Err(error) => {
            throw(&mut env, error);
            ptr::null_mut()
        }
    }
}
