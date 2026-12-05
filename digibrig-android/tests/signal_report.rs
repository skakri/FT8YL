use std::{fs, path::Path, process::Command};

#[test]
fn reports_follow_the_current_target_decode() {
    let directory = std::env::temp_dir().join(format!("ft8yl-report-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("javac")
        .arg("-Xlint:all")
        .arg("-Werror")
        .arg("-d")
        .arg(&directory)
        .arg(project.join(
            "../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/ft8transmit/TransmitCallsign.java",
        ))
        .arg(project.join(
            "../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/ft8transmit/SignalReportSelection.java",
        ))
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/ft8transmit/SignalReportTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "report test compilation failed");
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.ft8transmit.SignalReportTest")
        .status()
        .unwrap();
    assert!(status.success(), "report test failed");
    fs::remove_dir_all(directory).unwrap();
}
