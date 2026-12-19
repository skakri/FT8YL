//! Loopback only. Compare the same PCM framing under deterministic UDP loss.
//! No serial control, hardware, pairing files or external addresses.
use ciborium::cbor;
use digirig_bridge::{self as protocol, PCM_BYTES, transport};
use ft8yl_digibrig_transport::tx_rice;
use quinn::rustls::pki_types::PrivatePkcs8KeyDer;
use std::{collections::VecDeque, net::SocketAddr, time::Duration};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::{
    net::UdpSocket,
    time::{Instant, sleep_until, timeout},
};

const FRAMES: usize = 1264;
const DELAY: Duration = Duration::from_millis(25);
const FRAME: Duration = Duration::from_millis(10);

#[derive(Clone, Copy, Debug)]
enum Loss {
    None,
    TenPackets,
    Outage(Duration),
    SlowStart { packets: usize },
}

// Delay both directions without serializing packets. Start counting large
// client packets only after the handshake. Encrypted packets can span frames.
async fn relay(
    socket: UdpSocket,
    server: SocketAddr,
    mut start: tokio::sync::oneshot::Receiver<()>,
    drop_at: usize,
    loss: Loss,
) {
    let mut client = None;
    let mut queue = VecDeque::new();
    let mut buf = [0; 65536];
    let mut armed = false;
    let mut index = 0;
    let mut outage_end = None;
    let mut uplink = Instant::now();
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
                let dest = if from == server { client.unwrap() } else {
                    assert_eq!(from, *client.get_or_insert(from));
                    if armed && size > 800 {
                        index += 1;
                        match loss {
                            Loss::Outage(length) if index == drop_at => outage_end = Some(Instant::now() + length),
                            Loss::TenPackets if (drop_at..drop_at+10).contains(&index) => continue,
                            _ => {}
                        }
                        if outage_end.is_some_and(|end| Instant::now() < end) { continue; }
                    }
                    server
                };
                let mut due = Instant::now() + DELAY;
                if let Loss::SlowStart { packets } = loss {
                    // Queue the uplink only. Return ACKs must be able to pass it.
                    if dest == server && armed {
                        due = due.max(uplink);
                        if size > 800 && index <= packets {
                            due += Duration::from_millis(30);
                        }
                        uplink = due;
                    }
                    let position = queue.partition_point(|(at, _, _)| *at <= due);
                    queue.insert(position, (due, dest, buf[..size].to_vec()));
                } else {
                    queue.push_back((due, dest, buf[..size].to_vec()));
                }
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

// Earliest uninterrupted playback, measured from the first scheduled send.
// This is an optimistic bound: no device, control round trip or clock error.
fn earliest_start(arrivals: &[Duration], depth: usize) -> Duration {
    arrivals
        .iter()
        .enumerate()
        .fold(arrivals[depth - 1], |start, (i, at)| {
            start.max(at.saturating_sub(FRAME * i as u32))
        })
}

#[test]
fn startup_requires_both_prefill_and_continuous_delivery() {
    let times = [25, 30, 35, 430, 435].map(Duration::from_millis);
    assert_eq!(earliest_start(&times, 2), Duration::from_millis(400));
    assert_eq!(earliest_start(&times, 5), Duration::from_millis(435));
}

async fn trial(reliable: bool, drop_at: usize, loss: Loss) {
    let identity = rcgen::generate_simple_self_signed(vec!["digibrig".into()]).unwrap();
    let cert = identity.cert.der().clone();
    let key = PrivatePkcs8KeyDer::from(identity.signing_key.serialize_der());
    let local = "127.0.0.1:0".parse().unwrap();
    let server = transport::server_endpoint(local, cert.clone(), key.into()).unwrap();

    let socket = UdpSocket::bind(local).await.unwrap();
    let proxy = socket.local_addr().unwrap();
    let (arm, start) = tokio::sync::oneshot::channel();
    let relay = tokio::spawn(relay(
        socket,
        server.local_addr().unwrap(),
        start,
        drop_at,
        loss,
    ));
    let (client, rx) = connect(&server, proxy, cert, reliable, false).await;
    let mut client = client.split();
    client.control_send.arm_teardown().await.unwrap();
    arm.send(()).unwrap();
    let baseline = client.connection.stats().path;
    let start = Instant::now();
    let send = async {
        for i in 0..FRAMES {
            let at = (5 * i).max((10 * i).saturating_sub(2000));
            sleep_until(start + Duration::from_millis(at as u64)).await;
            client.audio_send.send(&samples(i as u32)).await.unwrap();
        }
    };
    let receive = async {
        let mut input = if reliable {
            Some(open_audio(&rx, 1, false).await)
        } else {
            None
        };
        let mut arrived = [None; FRAMES];
        let mut buf = [0; PCM_BYTES + protocol::AUDIO_HEADER_BYTES];
        loop {
            if let Some(reader) = &mut input {
                let size = reader.read_u16().await.unwrap() as usize;
                assert_eq!(size, buf.len());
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
        let times = arrivals.map(Option::unwrap);
        let budget = Duration::from_millis(250);
        let rejected = times
            .iter()
            .enumerate()
            .position(|(i, at)| *at > times[0] + FRAME * i as u32 + budget);
        let starts = [12, 24, 48].map(|depth| earliest_start(&times, depth));
        println!(
            "startup loss={loss:?} first_deadline_rejection={rejected:?} frame24={:?} earliest[12,24,48]={starts:?} advance_for_250ms={:?}",
            times[23],
            starts[1].saturating_sub(budget)
        );
        let path = client.connection.stats().path;
        let (index, gap) = arrivals
            .windows(2)
            .enumerate()
            .map(|(i, pair)| (i + 1, pair[1].unwrap() - pair[0].unwrap()))
            .max_by_key(|(_, gap)| *gap)
            .unwrap();
        let deadline = arrivals[23].unwrap() + FRAME * index as u32;
        println!(
            "TX01 drop_at={drop_at} loss={loss:?} max_gap={gap:?} frame={index} remaining={:?} declared_lost={} congestion_events={}",
            deadline.saturating_sub(arrivals[index].unwrap()),
            path.lost_packets - baseline.lost_packets,
            path.congestion_events - baseline.congestion_events
        );
        assert_eq!(missing, 0);
        let playback = arrivals[23].unwrap();
        let underruns = arrivals
            .iter()
            .enumerate()
            .filter(|(i, time)| time.unwrap() > playback + FRAME * *i as u32)
            .count();
        println!("TX01 drop_at={drop_at} startup={playback:?} underruns={underruns}");
        assert_eq!(underruns, 0);
    } else {
        assert!(missing > 0);
    }
}

#[tokio::test]
#[ignore = "real-time loopback loss experiment"]
async fn compare_startup_delivery() {
    timeout(Duration::from_secs(30), async {
        tokio::join!(
            trial(true, 0, Loss::None),
            trial(true, 0, Loss::SlowStart { packets: 16 }),
            trial(true, 0, Loss::SlowStart { packets: 32 }),
        );
    })
    .await
    .unwrap();
}

#[tokio::test]
#[ignore = "real-time loopback loss experiment"]
async fn compare_tx_delivery() {
    timeout(Duration::from_secs(30), async {
        tokio::join!(
            trial(false, 500, Loss::TenPackets),
            trial(true, 500, Loss::TenPackets),
            trial(true, 4, Loss::TenPackets),
            trial(true, 20, Loss::TenPackets),
            trial(false, 4, Loss::TenPackets),
            trial(true, 0, Loss::None),
            trial(true, 700, Loss::Outage(Duration::from_millis(350)))
        );
    })
    .await
    .unwrap();
}

async fn connect(
    server: &quinn::Endpoint,
    addr: SocketAddr,
    cert: quinn::rustls::pki_types::CertificateDer<'static>,
    reliable: bool,
    rice: bool,
) -> (ft8yl_digibrig_transport::Session, quinn::Connection) {
    const TOKEN: &str = "0123456789abcdef0123456789abcdef";
    let router = async {
        let conn = server.accept().await.unwrap().await.unwrap();
        let mut hello = transport::authenticate_server_with_capabilities(&conn, TOKEN)
            .await
            .unwrap();
        assert!(hello.tx_lead);
        if reliable {
            conn.set_max_concurrent_uni_streams(1_u8.into());
        }
        let mut data = Vec::new();
        let mut ready = cbor!({
                "type"=>"ready","version"=>protocol::PROTOCOL_VERSION,
                "teardown_watchdog"=>true,"tx_lead_ms"=>2000,"reliable_tx"=>reliable,"staged_tx"=>reliable
            }).unwrap();
        if rice {
            ready
                .as_map_mut()
                .unwrap()
                .push(("tx_rice".into(), true.into()));
        }
        ciborium::into_writer(&ready, &mut data).unwrap();
        hello
            .send
            .write_all(&protocol::CONTROL_MAGIC)
            .await
            .unwrap();
        hello
            .send
            .write_u8(protocol::CONTROL_VERSION)
            .await
            .unwrap();
        hello.send.write_u32(data.len() as u32).await.unwrap();
        hello.send.write_all(&data).await.unwrap();
        tokio::spawn(
            async move { while protocol::read_control(&mut hello.receive).await.is_ok() {} },
        );
        conn
    };
    let (client, conn) = tokio::join!(
        ft8yl_digibrig_transport::Session::connect(addr, cert, TOKEN),
        router
    );
    (client.unwrap(), conn)
}

async fn open_audio(rx: &quinn::Connection, epoch: u64, rice: bool) -> quinn::RecvStream {
    let mut stream = rx.accept_uni().await.unwrap();
    let mut magic = [0; 4];
    stream.read_exact(&mut magic).await.unwrap();
    assert_eq!(magic, if rice { tx_rice::STREAM } else { *b"TX01" });
    assert_eq!(stream.read_u64().await.unwrap(), epoch);
    stream
}

#[tokio::test]
async fn reliable_streams_are_scoped_to_one_transmission() {
    timeout(Duration::from_secs(5), async {
        let identity = rcgen::generate_simple_self_signed(vec!["digibrig".into()]).unwrap();
        let cert = identity.cert.der().clone();
        let key = PrivatePkcs8KeyDer::from(identity.signing_key.serialize_der());
        let server =
            transport::server_endpoint("127.0.0.1:0".parse().unwrap(), cert.clone(), key.into())
                .unwrap();
        for rice in [false, true] {
            let (mut client, rx) = connect(
                &server,
                server.local_addr().unwrap(),
                cert.clone(),
                true,
                rice,
            )
            .await;
            let pcm = [9; PCM_BYTES];
            for epoch in [1, 3] {
                assert!(client.audio_send.send(&pcm).await.is_err());
                client.control_send.arm_teardown().await.unwrap();
                client.audio_send.send(&pcm).await.unwrap();
                let mut stream = open_audio(&rx, epoch, rice).await;
                let len = stream.read_u16().await.unwrap() as usize;
                assert!(len < PCM_BYTES);
                let mut data = vec![0; len];
                stream.read_exact(&mut data).await.unwrap();
                let decoded = if rice {
                    tx_rice::decode(&data)
                } else {
                    protocol::decode_audio(&data)
                };
                assert_eq!(decoded, Some((0, pcm)));
                client.control_send.run_teardown().await.unwrap();
                drop(stream);
                if epoch == 1 {
                    client.audio_send.finish_inactive();
                }
            }
            client.close();
        }
    })
    .await
    .unwrap();
}

#[tokio::test]
async fn staged_audio_needs_an_armed_window_and_resumes_after_the_prefix() {
    for rice in [false, true] {
        check_staged(rice).await;
    }
}

async fn check_staged(rice: bool) {
    use ft8yl_digibrig_transport::wire;
    timeout(Duration::from_secs(5), async {
        let identity = rcgen::generate_simple_self_signed(vec!["digibrig".into()]).unwrap();
        let cert = identity.cert.der().clone();
        let key = PrivatePkcs8KeyDer::from(identity.signing_key.serialize_der());
        let server =
            transport::server_endpoint("127.0.0.1:0".parse().unwrap(), cert.clone(), key.into())
                .unwrap();
        let (mut client, rx) =
            connect(&server, server.local_addr().unwrap(), cert, true, rice).await;
        let audio = &mut client.audio_send;
        let prefix = vec![3; wire::TX_PREFIX_FRAMES * PCM_BYTES];
        audio.stage(&prefix).await.unwrap();
        audio.discard_pending();
        let mut cancelled = rx.accept_uni().await.unwrap();
        assert!(cancelled.read_to_end(prefix.len() + 12).await.is_err());
        audio.stage(&prefix).await.unwrap();
        let mut input = rx.accept_uni().await.unwrap();
        assert_eq!(
            input.read_u32().await.unwrap(),
            u32::from_be_bytes(if rice {
                tx_rice::STAGED
            } else {
                wire::TX_STAGED
            })
        );
        assert_eq!(input.read_u64().await.unwrap(), 1);
        if rice {
            for i in 0..wire::TX_PREFIX_FRAMES {
                let mut packet = vec![0; input.read_u16().await.unwrap() as usize];
                assert!(packet.len() < PCM_BYTES);
                input.read_exact(&mut packet).await.unwrap();
                assert_eq!(tx_rice::decode(&packet), Some((i as u32, [3; PCM_BYTES])));
            }
        } else {
            let mut data = vec![0; prefix.len()];
            input.read_exact(&mut data).await.unwrap();
            assert_eq!(data, prefix);
        }
        receipt(&rx, &cancelled).await;
        receipt(&rx, &input).await;
        audio.confirm_prefix().await.unwrap();
        client.control_send.arm_teardown().await.unwrap();
        assert!(
            audio
                .send(&samples(wire::TX_PREFIX_FRAMES as u32))
                .await
                .is_err()
        );
        audio.activate().await.unwrap();
        assert_eq!(
            input.read_u16().await.unwrap(),
            u16::from_be_bytes(wire::TX_ACTIVATE)
        );
        let next = wire::TX_PREFIX_FRAMES as u32;
        audio.send(&samples(next)).await.unwrap();
        let mut packet = vec![0; input.read_u16().await.unwrap() as usize];
        input.read_exact(&mut packet).await.unwrap();
        let (seq, pcm) = if rice {
            assert_eq!(packet.len(), tx_rice::MAX_PACKET);
            tx_rice::decode(&packet)
        } else {
            protocol::decode_audio(&packet)
        }
        .unwrap();
        assert_eq!(seq, next);
        assert_eq!(pcm, samples(next));
        client.control_send.run_teardown().await.unwrap();
        audio.finish_inactive();
        drop(input);
        audio.stage(&prefix).await.unwrap();
        assert!(audio.activate().await.is_err());
    })
    .await
    .unwrap();
}

async fn receipt(router: &quinn::Connection, input: &quinn::RecvStream) {
    let (mut out, _) = router.open_bi().await.unwrap();
    out.write_all(&ft8yl_digibrig_transport::wire::TX_READY)
        .await
        .unwrap();
    out.write_u64(input.id().index()).await.unwrap();
    out.finish().unwrap();
}

/// Simulate the time between verification starting and the first audio tick.
/// The mock control reader consumes arm requests without operating any hardware.
async fn staged_trial(packets: usize, preparation_ms: u64) {
    use ft8yl_digibrig_transport::wire;
    let identity = rcgen::generate_simple_self_signed(vec!["digibrig".into()]).unwrap();
    let cert = identity.cert.der().clone();
    let key = PrivatePkcs8KeyDer::from(identity.signing_key.serialize_der());
    let local = "127.0.0.1:0".parse().unwrap();
    let server = transport::server_endpoint(local, cert.clone(), key.into()).unwrap();
    let socket = UdpSocket::bind(local).await.unwrap();
    let proxy = socket.local_addr().unwrap();
    let (arm, start) = tokio::sync::oneshot::channel();
    let relay = tokio::spawn(relay(
        socket,
        server.local_addr().unwrap(),
        start,
        0,
        Loss::SlowStart { packets },
    ));
    let (mut client, rx) = connect(&server, proxy, cert, true, false).await;
    let prefix: Vec<_> = (0..wire::TX_PREFIX_FRAMES as u32)
        .flat_map(samples)
        .collect();
    arm.send(()).unwrap();
    let start = Instant::now();
    let target = start + Duration::from_millis(preparation_ms);
    let (activation, activated) = tokio::sync::oneshot::channel();
    let send = async {
        client.audio_send.stage(&prefix).await.unwrap();
        client.audio_send.confirm_prefix().await.unwrap();
        sleep_until(target - Duration::from_millis(100)).await;
        client.control_send.arm_teardown().await.unwrap();
        let target = Instant::now() + Duration::from_millis(100);
        activation.send(target).unwrap();
        sleep_until(target).await;
        client.audio_send.activate().await.unwrap();
        for i in wire::TX_PREFIX_FRAMES..FRAMES {
            let at = (5 * (i - wire::TX_PREFIX_FRAMES)).max((10 * i).saturating_sub(2000));
            sleep_until(target + Duration::from_millis(at as u64)).await;
            client.audio_send.send(&samples(i as u32)).await.unwrap();
        }
    };
    let receive = async {
        let mut input = rx.accept_uni().await.unwrap();
        assert_eq!(
            input.read_u32().await.unwrap(),
            u32::from_be_bytes(wire::TX_STAGED)
        );
        assert_eq!(input.read_u64().await.unwrap(), 1);
        let mut data = vec![0; prefix.len()];
        input.read_exact(&mut data).await.unwrap();
        assert_eq!(data, prefix);
        let ready = start.elapsed();
        receipt(&rx, &input).await;
        let actual = activated.await.unwrap();
        assert_eq!(
            input.read_u16().await.unwrap(),
            u16::from_be_bytes(wire::TX_ACTIVATE)
        );
        let go = Instant::now();
        let mut late = 0;
        for i in wire::TX_PREFIX_FRAMES..FRAMES {
            let mut packet = vec![0; input.read_u16().await.unwrap() as usize];
            input.read_exact(&mut packet).await.unwrap();
            if go.elapsed() > FRAME * i as u32 {
                late += 1;
            }
            let (seq, pcm) = protocol::decode_audio(&packet).unwrap();
            assert_eq!(seq as usize, i);
            assert_eq!(pcm, samples(seq));
        }
        println!(
            "TX02 packets={packets} preparation_ms={preparation_ms} prefix_ready={ready:?} start_shift={:?} activation_delay={:?} late={late}",
            actual.duration_since(target),
            go.duration_since(actual)
        );
    };
    tokio::join!(send, receive);
    relay.abort();
}

#[tokio::test]
#[ignore = "real-time staged PCM loopback experiment"]
async fn compare_staged_startup() {
    timeout(Duration::from_secs(30), async {
        tokio::join!(
            staged_trial(0, 500),
            staged_trial(16, 500),
            staged_trial(32, 500),
            staged_trial(32, 1000)
        );
    })
    .await
    .unwrap();
}
