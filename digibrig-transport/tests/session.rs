use digirig_bridge::{self as protocol, Control};
use ft8yl_digibrig_transport::Session;
use quinn::rustls::pki_types::PrivatePkcs8KeyDer;
use std::time::Duration;
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    time,
};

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
        protocol::write_control(
            &mut send,
            &Control::Ready {
                version: protocol::PROTOCOL_VERSION,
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
    assert!(client.control_send.start_cat_ptt(&[1], &[2]).await.is_err());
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
    assert!(client.audio_send.send(&[0; 2]).is_err());
    client.audio_send.send(&[17; protocol::PCM_BYTES]).unwrap();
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
async fn watchdog_capability_is_required_for_cat_ptt_messages() {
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
        let ready = br#"{"type":"ready","version":2,"cat_ptt_watchdog":true}"#;
        send.write_u32(ready.len() as u32).await.unwrap();
        send.write_all(ready).await.unwrap();
        for expected in [
            serde_json::json!({"type":"cat_ptt_start", "on":[1,2], "off":[3,4]}),
            serde_json::json!({"type":"cat_ptt_keepalive"}),
            serde_json::json!({"type":"cat_ptt_stop"}),
        ] {
            let length = recv.read_u32().await.unwrap() as usize;
            let mut bytes = vec![0; length];
            recv.read_exact(&mut bytes).await.unwrap();
            assert_eq!(
                serde_json::from_slice::<serde_json::Value>(&bytes).unwrap(),
                expected
            );
        }
    });
    let mut client = Session::connect(address, cert, token).await.unwrap();
    assert!(client.control_send.supports_cat_ptt());
    assert!(client.control_send.start_cat_ptt(&[], &[1]).await.is_err());
    client
        .control_send
        .start_cat_ptt(&[1, 2], &[3, 4])
        .await
        .unwrap();
    client.control_send.refresh_cat_ptt().await.unwrap();
    client.control_send.stop_cat_ptt().await.unwrap();
    server_task.await.unwrap();
}
