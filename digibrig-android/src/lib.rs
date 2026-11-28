//! Blocking JNI calls intended for separate Android worker threads.

mod receive_audio;
use std::{
    collections::HashMap,
    net::SocketAddr,
    ptr,
    sync::{
        Arc, Mutex, OnceLock,
        atomic::{AtomicI64, Ordering},
    },
};

use anyhow::{Context, Result, bail};
use digirig_bridge::{self as protocol, Control};
use ft8yl_digibrig_transport::{
    self as transport, AudioReceiver, AudioSender, ControlReceiver, ControlSender,
};
use jni::{
    JNIEnv,
    objects::{JByteArray, JClass, JString},
    sys::{jbyteArray, jfloatArray, jint, jlong, jobjectArray},
};
use quinn::{self, rustls::pki_types::CertificateDer};
use tokio::runtime::Runtime;

struct Client {
    runtime: Runtime,
    _endpoint: quinn::Endpoint,
    connection: quinn::Connection,
    control_send: Mutex<ControlSender>,
    control_receive: Mutex<ControlReceiver>,
    audio_send: Mutex<AudioSender>,
    audio_receive: AudioReceiver,
    playout: Mutex<protocol::playout::Playout>,
    decimator: Mutex<receive_audio::Decimator>,
}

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
fn throw(env: &mut JNIEnv<'_>, err: impl std::fmt::Display) {
    let _ = env.throw_new("java/io/IOException", format!("{err:#}"));
}
fn string(env: &mut JNIEnv<'_>, value: &JString<'_>) -> Result<String> {
    Ok(env.get_string(value)?.into())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_bg7yoz_ft8cn_digibrig_DigibrigNative_connect(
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
            control_send: Mutex::new(parts.control_send),
            control_receive: Mutex::new(parts.control_receive),
            audio_send: Mutex::new(parts.audio_send),
            audio_receive: parts.audio_receive,
            playout: Mutex::new(protocol::playout::Playout::new(true)),
            decimator: Mutex::new(receive_audio::Decimator::default()),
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
pub extern "system" fn Java_com_bg7yoz_ft8cn_digibrig_DigibrigNative_close(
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
pub extern "system" fn Java_com_bg7yoz_ft8cn_digibrig_DigibrigNative_sendSerial(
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
            .block_on(send.send(&Control::Serial { bytes }))
    })();
    if let Err(err) = result {
        throw(&mut env, err);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_bg7yoz_ft8cn_digibrig_DigibrigNative_setBaud(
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
        client
            .runtime
            .block_on(send.send(&Control::SerialSettings { baud: baud as u32 }))
    })();
    if let Err(err) = result {
        throw(&mut env, err);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_bg7yoz_ft8cn_digibrig_DigibrigNative_readSerial(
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
        match client.runtime.block_on(receive.read())? {
            Control::Serial { bytes } => Ok(bytes),
            Control::Error { message } => bail!("router: {message}"),
            _ => bail!("unexpected control message"),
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
pub extern "system" fn Java_com_bg7yoz_ft8cn_digibrig_DigibrigNative_sendAudio(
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
pub extern "system" fn Java_com_bg7yoz_ft8cn_digibrig_DigibrigNative_readAudio(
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
pub extern "system" fn Java_com_bg7yoz_ft8cn_digibrig_DigibrigNative_bufferAudio(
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
pub extern "system" fn Java_com_bg7yoz_ft8cn_digibrig_DigibrigNative_renderAudio(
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
pub extern "system" fn Java_com_bg7yoz_ft8cn_digibrig_DigibrigNative_discover(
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
