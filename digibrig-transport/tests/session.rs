use digirig_bridge::{self as protocol, Control};
use ft8yl_digibrig_transport::Session;
use quinn::rustls::pki_types::PrivatePkcs8KeyDer;
use std::time::Duration;
use tokio::time;

#[tokio::test]
async fn transfers_cat_and_audio_with_a_pinned_local_server() {
    let generated = rcgen::generate_simple_self_signed(vec!["digibrig".into()]).unwrap();
    let cert = generated.cert.der().clone();
    let key = PrivatePkcs8KeyDer::from(generated.signing_key.serialize_der());
    let server = protocol::transport::server_endpoint(
        "127.0.0.1:0".parse().unwrap(),
        cert.clone(),
        key.into(),
    )
    .unwrap();
    let address = server.local_addr().unwrap();
    let token = "0123456789abcdef0123456789abcdef";
    let server_task = tokio::spawn(async move {
        let connection = server.accept().await.unwrap().await.unwrap();
        let (mut send, mut recv) = protocol::transport::authenticate_server(&connection, token)
            .await
            .unwrap();
        // A default-push router must never be able to start a spectrum stream.
        assert!(time::timeout(Duration::from_millis(50), connection.open_uni()).await.is_err());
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
        connection
            .send_datagram(
                protocol::encode_audio(7, &[42; protocol::PCM_BYTES])
                    .unwrap()
                    .into(),
            )
            .unwrap();
        time::sleep(Duration::from_millis(100)).await;
    });
    let mut client = Session::connect(address, cert, token).await.unwrap();
    assert!(!client.control_send.supports_cat_ptt());
    assert_eq!(client.control_send.tx_lead_ms(), 0, "an older router keeps TX in real time");
    client
        .control_send
        .send(&Control::Serial {
            bytes: vec![1, 2, 3],
        })
        .await
        .unwrap();
    assert_eq!(
        client.control_receive.read().await.unwrap(),
        Control::Serial { bytes: vec![4, 5] }
    );
    assert!(client.audio_send.send(&[0; 2]).await.is_err());
    client.audio_send.send(&[17; protocol::PCM_BYTES]).await.unwrap();
    assert_eq!(
        time::timeout(Duration::from_secs(2), client.audio_receive.receive())
            .await
            .unwrap()
            .unwrap(),
        Some((7, [42; protocol::PCM_BYTES]))
    );
    server_task.await.unwrap();
}

#[tokio::test]
async fn rejects_untrusted_server_before_authentication() {
    let generated = rcgen::generate_simple_self_signed(vec!["digibrig".into()]).unwrap();
    let other = rcgen::generate_simple_self_signed(vec!["digibrig".into()]).unwrap();
    let key = PrivatePkcs8KeyDer::from(generated.signing_key.serialize_der());
    let server = protocol::transport::server_endpoint(
        "127.0.0.1:0".parse().unwrap(),
        generated.cert.der().clone(),
        key.into(),
    )
    .unwrap();
    let address = server.local_addr().unwrap();
    let server_task = tokio::spawn(async move { server.accept().await.unwrap().await.is_err() });
    assert!(
        Session::connect(
            address,
            other.cert.der().clone(),
            "0123456789abcdef0123456789abcdef"
        )
        .await
        .is_err()
    );
    assert!(server_task.await.unwrap());
}

#[tokio::test]
async fn teardown_messages_reach_the_router_in_order() {
    let generated = rcgen::generate_simple_self_signed(vec!["digibrig".into()]).unwrap();
    let cert = generated.cert.der().clone();
    let key = PrivatePkcs8KeyDer::from(generated.signing_key.serialize_der());
    let server = protocol::transport::server_endpoint(
        "127.0.0.1:0".parse().unwrap(),
        cert.clone(),
        key.into(),
    )
    .unwrap();
    let address = server.local_addr().unwrap();
    let token = "0123456789abcdef0123456789abcdef";
    let server_task = tokio::spawn(async move {
        let connection = server.accept().await.unwrap().await.unwrap();
        let accepted =
            protocol::transport::authenticate_server_with_capabilities(&connection, token)
                .await
                .unwrap();
        assert!(accepted.tx_lead, "the app asks for a TX lead");
        let (mut send, mut recv) = (accepted.send, accepted.receive);
        protocol::write_control(
            &mut send,
            &Control::Ready {
                version: protocol::PROTOCOL_VERSION,
                cat_ptt_watchdog: true,
                teardown_watchdog: true,
                tx_lead_ms: protocol::TX_LEAD_MS,
            },
        )
        .await
        .unwrap();
        for expected in [
            Control::TeardownRegister {
                steps: vec![vec![3, 4], vec![5]],
            },
            Control::TeardownArm,
            Control::TeardownKeepalive,
            Control::TeardownRun,
        ] {
            assert_eq!(protocol::read_control(&mut recv).await.unwrap(), expected);
        }
    });
    let mut client = Session::connect(address, cert, token).await.unwrap();
    assert!(client.control_send.supports_teardown());
    assert_eq!(client.control_send.tx_lead_ms(), protocol::TX_LEAD_MS);
    assert!(client.control_send.register_teardown(&[]).await.is_err());
    client
        .control_send
        .register_teardown(&[vec![3, 4], vec![5]])
        .await
        .unwrap();
    client.control_send.arm_teardown().await.unwrap();
    client.control_send.refresh_teardown().await.unwrap();
    client.control_send.run_teardown().await.unwrap();
    server_task.await.unwrap();
}
