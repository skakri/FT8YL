use std::{fs, process::Command};

#[test]
fn first_slot_and_timer_tick_are_captured_once() {
    let directory = std::env::temp_dir().join(format!("ft8yl-slot-capture-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    let status =
        Command::new("javac")
            .args(["-Xlint:all", "-Werror", "-d"])
            .arg(&directory)
            .arg(project.join(
                "../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/ft8listener/SlotCaptureGate.java",
            ))
            .arg(project.join("tests/java/radio/yl3ask/ft8yl/ft8listener/SlotCaptureGateTest.java"))
            .status()
            .unwrap();
    assert!(status.success());
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.ft8listener.SlotCaptureGateTest")
        .status()
        .unwrap();
    assert!(status.success());
    fs::remove_dir_all(directory).unwrap();
}
