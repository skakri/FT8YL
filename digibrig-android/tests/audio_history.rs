use std::{fs, process::Command};

#[test]
fn java_audio_history_keeps_slot_timing_through_freezes() {
    let directory = std::env::temp_dir().join(format!("digibrig-audio-history-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    let result = Command::new("javac")
        .arg("-d")
        .arg(&directory)
        .arg(
            project
                .join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/wave/AudioHistory.java"),
        )
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/wave/AudioHistoryTest.java"))
        .status()
        .unwrap();
    assert!(result.success(), "audio history test compilation failed");
    let result = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.wave.AudioHistoryTest")
        .status()
        .unwrap();
    assert!(result.success(), "audio history test failed");
    fs::remove_dir_all(directory).unwrap();
}
