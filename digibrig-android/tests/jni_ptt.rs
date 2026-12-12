use digirig_bridge::{self as protocol, Control, transport};
use quinn::rustls::pki_types::PrivatePkcs8KeyDer;
use std::{fs, process::Command, time::Duration};
use tokio::{io::AsyncReadExt, time};

#[tokio::test(flavor = "multi_thread")]
async fn java_refreshes_and_releases_each_cat_ptt_lease() {
    run_ptt_test("normal").await;
}

#[tokio::test(flavor = "multi_thread")]
async fn missing_key_acknowledgment_closes_the_session() {
    run_ptt_test("no-ack").await;
}

#[tokio::test(flavor = "multi_thread")]
async fn stop_during_arm_does_not_send_key() {
    run_ptt_test("cancel").await;
}

async fn run_ptt_test(mode: &'static str) {
    let dir = std::env::temp_dir().join(format!("digibrig-jni-ptt-{}-{mode}", std::process::id()));
    fs::create_dir_all(&dir).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    assert!(
        Command::new("javac")
            .arg("-d")
            .arg(&dir)
            .arg(
                project.join(
                    "../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/digibrig/DigibrigNative.java"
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
    // cargo test does not link a cdylib-only crate, so build the library Java loads.
    assert!(
        Command::new(env!("CARGO"))
            .args(["build", "-q"])
            .current_dir(project)
            .status()
            .unwrap()
            .success(),
        "native library build failed"
    );
    let native_dir = project.join("target/debug");
    let child = tokio::task::spawn_blocking(move || {
        Command::new("java")
            .arg(format!("-Djava.library.path={}", native_dir.display()))
            .arg("-cp")
            .arg(&dir)
            .arg("JniPttSmoke")
            .arg(address.to_string())
            .arg(cert)
            .arg(mode)
            .status()
            .unwrap()
    });
    let run = async {
        let connection = server.accept().await.unwrap().await.unwrap();
        let (mut send, mut recv) =
            transport::authenticate_server(&connection, "0123456789abcdef0123456789abcdef")
                .await
                .unwrap();
        protocol::write_control(
            &mut send,
            &Control::Ready {
                version: protocol::PROTOCOL_VERSION,
                cat_ptt_watchdog: true,
                teardown_watchdog: true,
                tx_lead_ms: 0,
            },
        )
        .await
        .unwrap();
        for _ in 0..2 {
            let start = protocol::read_control(&mut recv).await.unwrap();
            assert_eq!(
                start,
                Control::TeardownRegister {
                    steps: vec![vec![3, 4]]
                }
            );
            send_ack(&mut send, false).await;
            assert_eq!(
                protocol::read_control(&mut recv).await.unwrap(),
                Control::TeardownArm
            );
            if mode == "no-ack" {
                time::timeout(Duration::from_secs(3), connection.closed())
                    .await
                    .expect("client failed to close after missing acknowledgment");
                assert!(child.await.unwrap().success());
                return;
            }
            if mode == "cancel" {
                loop {
                    match protocol::read_control(&mut recv).await.unwrap() {
                        Control::TeardownKeepalive => (),
                        Control::TeardownRun => break,
                        other => panic!("key or unexpected command before stop: {other:?}"),
                    }
                }
                send_ack(&mut send, true).await;
                send_ack(&mut send, false).await;
                assert!(child.await.unwrap().success());
                return;
            }
            send_ack(&mut send, true).await;
            assert_eq!(
                protocol::read_control(&mut recv).await.unwrap(),
                Control::Serial { bytes: vec![1, 2] }
            );
            assert_eq!(
                protocol::read_control(&mut recv).await.unwrap(),
                Control::Serial { bytes: vec![5, 6] }
            );
            let mut refreshes = 0;
            loop {
                let message = protocol::read_control(&mut recv).await.unwrap();
                match message {
                    Control::TeardownKeepalive => refreshes += 1,
                    Control::TeardownRun => break,
                    _ => panic!("unexpected control message: {message:?}"),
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

async fn send_ack(stream: &mut quinn::SendStream, keyed: bool) {
    protocol::write_control(stream, &Control::TeardownState { armed: keyed })
        .await
        .unwrap();
}
