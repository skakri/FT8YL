//! Loopback only. Compare the same PCM framing under deterministic UDP loss.
//! No serial control, hardware, pairing files or external addresses.
use digirig_bridge::{self as protocol, PCM_BYTES, transport};
use quinn::rustls::pki_types::PrivatePkcs8KeyDer;
use std::{collections::VecDeque, net::SocketAddr, time::Duration};
use tokio::{
    net::UdpSocket,
    time::{Instant, sleep_until, timeout},
};

const FRAMES: usize = 1264;
const DELAY: Duration = Duration::from_millis(25);
const FRAME: Duration = Duration::from_millis(10);

// Delay both directions without serializing packets. Start counting large
// client packets only after the handshake. Encrypted packets can span frames.
async fn relay(
    socket: UdpSocket,
    server: SocketAddr,
    client: SocketAddr,
    mut start: tokio::sync::oneshot::Receiver<()>,
    drop_at: usize,
) {
    let mut queue = VecDeque::new();
    let mut buf = [0; 65536];
    let mut armed = false;
    let mut index = 0;
    loop {
        let next = queue
            .front()
            .map(|(at, _, _)| *at)
            .unwrap_or_else(Instant::now);
        tokio::select! {
            biased;
            _ = &mut start, if !armed => armed = true,
            _ = sleep_until(next), if !queue.is_empty() => {
                let (_, dest, bytes): (_, SocketAddr, Vec<u8>) = queue.pop_front().unwrap();
                socket.send_to(&bytes, dest).await.unwrap();
            }
            result = socket.recv_from(&mut buf) => {
                let (size, from) = result.unwrap();
                let dest = if from == server { client } else {
                    assert_eq!(from, client);
                    if armed && size > 800 {
                        index += 1;
                        if (drop_at..drop_at+10).contains(&index) { continue; }
                    }
                    server
                };
                queue.push_back((Instant::now()+DELAY, dest, buf[..size].to_vec()));
            }
        }
    }
}

// Incompressible synthetic PCM keeps each packet at the full wire size.
fn samples(sequence: u32) -> [u8; PCM_BYTES] {
    let mut x = sequence + 1;
    std::array::from_fn(|_| {
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        x as u8
    })
}

async fn trial(reliable: bool, drop_at: usize) {
    let identity = rcgen::generate_simple_self_signed(vec!["digibrig".into()]).unwrap();
    let cert = identity.cert.der().clone();
    let key = PrivatePkcs8KeyDer::from(identity.signing_key.serialize_der());
    let local = "127.0.0.1:0".parse().unwrap();
    let server = transport::server_endpoint(local, cert.clone(), key.into()).unwrap();
    let client = transport::client_endpoint(local, cert).unwrap();
    let socket = UdpSocket::bind(local).await.unwrap();
    let proxy = socket.local_addr().unwrap();
    let (arm, start) = tokio::sync::oneshot::channel();
    let relay = tokio::spawn(relay(
        socket,
        server.local_addr().unwrap(),
        client.local_addr().unwrap(),
        start,
        drop_at,
    ));
    let (tx, rx) = tokio::join!(client.connect(proxy, "digibrig").unwrap(), async {
        server.accept().await.unwrap().await
    });
    let (tx, rx) = (tx.unwrap(), rx.unwrap());
    let mut stream = if reliable {
        Some(tx.open_bi().await.unwrap().0)
    } else {
        None
    };
    arm.send(()).unwrap();
    let start = Instant::now();
    let send = async {
        for i in 0..FRAMES {
            let at = (5 * i).max((10 * i).saturating_sub(2000));
            sleep_until(start + Duration::from_millis(at as u64)).await;
            let packet = protocol::encode_audio(i as u32, &samples(i as u32)).unwrap();
            assert_eq!(packet.len(), PCM_BYTES + protocol::AUDIO_HEADER_BYTES);
            if let Some(out) = &mut stream {
                out.write_all(&packet).await.unwrap();
            } else {
                tx.send_datagram(packet.into()).unwrap();
            }
        }
        if let Some(out) = &mut stream {
            out.finish().unwrap();
        }
    };
    let receive = async {
        let mut input = if reliable {
            Some(rx.accept_bi().await.unwrap().1)
        } else {
            None
        };
        let mut arrived = [None; FRAMES];
        let mut buf = [0; PCM_BYTES + protocol::AUDIO_HEADER_BYTES];
        loop {
            if let Some(reader) = &mut input {
                reader.read_exact(&mut buf).await.unwrap();
            } else {
                buf.copy_from_slice(&rx.read_datagram().await.unwrap());
            }
            let (seq, pcm) = protocol::decode_audio(&buf).unwrap();
            assert_eq!(pcm, samples(seq));
            arrived[seq as usize] = Some(start.elapsed());
            if seq as usize == FRAMES - 1 {
                break;
            }
        }
        arrived
    };
    let (_, arrivals) = tokio::join!(send, receive);
    relay.abort();
    let missing = arrivals.iter().filter(|t| t.is_none()).count();
    // Fixed nominal deadline, independent of how long recovery delayed the first frame.
    let max_lag = arrivals
        .iter()
        .enumerate()
        .filter_map(|(i, t)| t.map(|time| time.saturating_sub(DELAY + FRAME * i as u32)))
        .max()
        .unwrap();
    let late = [40, 80, 120, 160].map(|ms| {
        arrivals
            .iter()
            .enumerate()
            .filter(|(i, t)| {
                t.is_some_and(|time| time > DELAY + FRAME * *i as u32 + Duration::from_millis(ms))
            })
            .count()
    });
    println!(
        "reliable={reliable} drop_at={drop_at} missing={missing} late[40,80,120,160]={late:?} max_lag={max_lag:?}"
    );
    if reliable {
        assert_eq!(missing, 0);
    } else {
        assert!(missing > 0);
    }
}

#[tokio::test]
#[ignore = "real-time loopback loss experiment"]
async fn compare_tx_delivery() {
    timeout(Duration::from_secs(30), async {
        tokio::join!(
            trial(false, 500),
            trial(true, 500),
            trial(true, 4),
            trial(true, 20),
            trial(false, 4)
        );
    })
    .await
    .unwrap();
}
