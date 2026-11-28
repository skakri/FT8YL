use digirig_bridge::{self as protocol, transport};
use quinn::rustls::pki_types::PrivatePkcs8KeyDer;
use std::{fs, process::Command, time::Duration};
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    time,
};

#[tokio::test(flavor = "multi_thread")]
async fn java_refreshes_and_releases_each_cat_ptt_lease() {
    run_ptt_test(false).await;
}

#[tokio::test(flavor = "multi_thread")]
async fn missing_key_acknowledgment_closes_the_session() {
    run_ptt_test(true).await;
}

async fn run_ptt_test(no_ack: bool) {
    let dir =
        std::env::temp_dir().join(format!("digibrig-jni-ptt-{}-{no_ack}", std::process::id()));
    fs::create_dir_all(&dir).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    assert!(
        Command::new("javac")
            .arg("-d")
            .arg(&dir)
            .arg(
                project.join(
                    "../ft8cn/app/src/main/java/com/bg7yoz/ft8cn/digibrig/DigibrigNative.java"
                )
            )
            .arg(project.join("tests/JniPttSmoke.java"))
            .status()
            .unwrap()
            .success()
    );
    let generated = rcgen::generate_simple_self_signed(vec!["digibrig".into()]).unwrap();
    let cert = dir.join("cert.der");
    fs::write(&cert, generated.cert.der()).unwrap();
    let key = PrivatePkcs8KeyDer::from(generated.signing_key.serialize_der());
    let server = transport::server_endpoint(
        "127.0.0.1:0".parse().unwrap(),
        generated.cert.der().clone(),
        key.into(),
    )
    .unwrap();
    let address = server.local_addr().unwrap();
    let native_dir = project.join("target/debug");
    let child = tokio::task::spawn_blocking(move || {
        Command::new("java")
            .arg(format!("-Djava.library.path={}", native_dir.display()))
            .arg("-cp")
            .arg(&dir)
            .arg("JniPttSmoke")
            .arg(address.to_string())
            .arg(cert)
            .args(if no_ack { vec!["no-ack"] } else { vec![] })
            .status()
            .unwrap()
    });
    let run = async {
        let connection = server.accept().await.unwrap().await.unwrap();
        let (mut send, mut recv) =
            transport::authenticate_server(&connection, "0123456789abcdef0123456789abcdef")
                .await
                .unwrap();
        let ready = br#"{"type":"ready","version":2,"cat_ptt_watchdog":true}"#;
        send.write_u32(ready.len() as u32).await.unwrap();
        send.write_all(ready).await.unwrap();
        for _ in 0..2 {
            let start = read_json(&mut recv).await;
            assert_eq!(
                start,
                serde_json::json!({"type":"cat_ptt_start", "on":[1,2], "off":[3,4]})
            );
            if no_ack {
                time::timeout(Duration::from_secs(3), connection.closed())
                    .await
                    .expect("client failed to close after missing acknowledgment");
                assert!(child.await.unwrap().success());
                return;
            }
            send_ack(&mut send, true).await;
            let mut refreshes = 0;
            loop {
                let message = read_json(&mut recv).await;
                match message["type"].as_str() {
                    Some("cat_ptt_keepalive") => refreshes += 1,
                    Some("cat_ptt_stop") => break,
                    _ => panic!("unexpected control message: {message}"),
                }
            }
            assert!(refreshes >= 1, "PTT was not refreshed");
            send_ack(&mut send, false).await;
        }
        // No stale heartbeat may follow the second stop.
        assert!(
            time::timeout(Duration::from_millis(240), recv.read_u32())
                .await
                .is_err()
        );
        let status = child.await.unwrap();
        assert!(status.success(), "Java failed: {status}");
    };
    time::timeout(Duration::from_secs(20), run)
        .await
        .expect("JNI PTT test timed out");
}

async fn read_json(stream: &mut quinn::RecvStream) -> serde_json::Value {
    let len = stream.read_u32().await.unwrap() as usize;
    assert!(len <= protocol::MAX_CONTROL_FRAME);
    let mut data = vec![0; len];
    stream.read_exact(&mut data).await.unwrap();
    serde_json::from_slice(&data).unwrap()
}

async fn send_ack(stream: &mut quinn::SendStream, keyed: bool) {
    let data =
        serde_json::to_vec(&serde_json::json!({"type": "cat_ptt_state", "keyed": keyed})).unwrap();
    stream.write_u32(data.len() as u32).await.unwrap();
    stream.write_all(&data).await.unwrap();
}
