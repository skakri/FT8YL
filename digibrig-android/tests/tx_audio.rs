use std::{fs, process::Command};

#[test]
fn java_transmit_pacing_and_unkey_behaviour() {
    let directory = std::env::temp_dir().join(format!("digibrig-tx-audio-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    let result = Command::new("javac")
        .arg("-d")
        .arg(&directory)
        .arg(
            project
                .join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/digibrig/TransmitAudio.java"),
        )
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/digibrig/TransmitAudioTest.java"))
        .status()
        .unwrap();
    assert!(result.success(), "transmit test compilation failed");
    let result = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.digibrig.TransmitAudioTest")
        .status()
        .unwrap();
    assert!(result.success(), "transmit test failed");
    fs::remove_dir_all(directory).unwrap();
}
