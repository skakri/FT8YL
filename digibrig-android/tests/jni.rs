use digirig_bridge::{self as protocol, Control};
use quinn::rustls::pki_types::PrivatePkcs8KeyDer;
use std::{fs, process::Command, time::Duration};

#[tokio::test(flavor = "multi_thread")]
async fn java_calls_carry_serial_and_audio_to_loopback_server() {
    let dir = std::env::temp_dir().join(format!("digibrig-jni-{}", std::process::id()));
    fs::create_dir_all(&dir).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    let java_source =
        project.join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/digibrig/DigibrigNative.java");
    assert!(
        Command::new("javac")
            .arg("-d")
            .arg(&dir)
            .arg(java_source)
            .arg(project.join(
                "../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/digibrig/PairingMaterial.java"
            ))
            .arg(project.join("tests/JniSmoke.java"))
            .status()
            .unwrap()
            .success()
    );
    let generated = rcgen::generate_simple_self_signed(vec!["digibrig".into()]).unwrap();
    let cert = dir.join("cert.der");
    fs::write(&cert, generated.cert.der()).unwrap();
    let key = PrivatePkcs8KeyDer::from(generated.signing_key.serialize_der());
    let config =
        quinn::ServerConfig::with_single_cert(vec![generated.cert.der().clone()], key.into())
            .unwrap();
    let server = quinn::Endpoint::server(config, "127.0.0.1:0".parse().unwrap()).unwrap();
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
            .arg("JniSmoke")
            .arg(address.to_string())
            .arg(cert)
            .output()
            .unwrap()
    });
    let run = async {
        let connection = server.accept().await.unwrap().await.unwrap();
        let (mut send, mut recv) = protocol::transport::authenticate_server(
            &connection,
            "0123456789abcdef0123456789abcdef",
        )
        .await
        .unwrap();
        protocol::write_control(
            &mut send,
            &Control::Ready {
                version: protocol::PROTOCOL_VERSION,
                cat_ptt_watchdog: false,
                teardown_watchdog: false,
                tx_lead_ms: 0,
            },
        )
        .await
        .unwrap();
        assert_eq!(
            protocol::read_control(&mut recv).await.unwrap(),
            Control::SerialSettings { baud: 19200 }
        );
        assert_eq!(
            protocol::read_control(&mut recv).await.unwrap(),
            Control::Serial {
                bytes: vec![1, 2, 3]
            }
        );
        protocol::write_control(&mut send, &Control::Serial { bytes: vec![4, 5] })
            .await
            .unwrap();
        let data = connection.read_datagram().await.unwrap();
        assert_eq!(
            protocol::decode_audio(&data).unwrap(),
            (0, [17; protocol::PCM_BYTES])
        );
        for sequence in 7..14 {
            connection
                .send_datagram(
                    protocol::encode_audio(sequence, &[42; protocol::PCM_BYTES])
                        .unwrap()
                        .into(),
                )
                .unwrap();
        }
        for hz in [12000u16, 48000] {
            let mut magic = [0; protocol::CONTROL_MAGIC.len()];
            recv.read_exact(&mut magic).await.unwrap();
            assert_eq!(magic, protocol::CONTROL_MAGIC);
            let mut header = [0; 5];
            recv.read_exact(&mut header).await.unwrap();
            assert_eq!(header[0], protocol::CONTROL_VERSION);
            let mut expected = b"\xa2\x64type\x6creceive_rate\x62hz\x19".to_vec();
            expected.extend_from_slice(&hz.to_be_bytes());
            if hz == 12000 {
                expected[0] = 0xa3;
                expected.extend_from_slice(b"\x64rice\xf5");
            }
            assert_eq!(&header[1..], &(expected.len() as u32).to_be_bytes());
            let mut payload = vec![0; expected.len()];
            recv.read_exact(&mut payload).await.unwrap();
            assert_eq!(payload, expected);
            let samples = [0,64].repeat(480);
            for seq in 14u32..20 {
                let packet = if hz == 12000 {
                    let mut packet = b"RX12".to_vec();
                    packet.extend_from_slice(&seq.to_be_bytes());
                    packet.extend_from_slice(&samples[..240]);
                    if seq % 2 == 0 {
                        let mut buf = [0; 248];
                        ft8yl_digibrig_transport::rice::compress(
                            packet.as_slice().try_into().unwrap(), &mut buf,
                        ).to_vec()
                    } else {
                        packet
                    }
                } else {
                    protocol::encode_audio(seq + 6, &samples).unwrap()
                };
                connection.send_datagram(packet.into()).unwrap();
            }
        }
        let (mut rows, mut requests) = connection.accept_bi().await.unwrap();
        let mut magic = [0; 4];
        requests.read_exact(&mut magic).await.unwrap();
        assert_eq!(&magic, b"IQ02");
        for value in [23, 249] {
            requests.read_exact(&mut [0]).await.unwrap();
            rows.write_all(&[value; 16384]).await.unwrap();
        }
        let output = child.await.unwrap();
        assert!(
            output.status.success(),
            "Java failed: {}",
            String::from_utf8_lossy(&output.stderr)
        );
    };
    tokio::time::timeout(Duration::from_secs(20), run)
        .await
        .expect("JNI test timed out");
}
