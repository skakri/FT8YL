use std::{fs, path::Path, process::Command};

#[test]
fn key_wait_tracks_the_requested_audio_offset() {
    let directory = std::env::temp_dir().join(format!("ft8yl-slot-timing-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("javac")
        .args(["-Xlint:all", "-Werror", "-d"])
        .arg(&directory)
        .arg(
            project
                .join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/digibrig/TxSlotTiming.java"),
        )
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/digibrig/TxSlotTimingTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "slot timing test compilation failed");
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.digibrig.TxSlotTimingTest")
        .status()
        .unwrap();
    assert!(status.success(), "slot timing test failed");
    fs::remove_dir_all(directory).unwrap();
}
