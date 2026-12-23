use std::{fs, path::Path, process::Command};

/// Runs the operator watchdog by itself, with a clock the test moves.
#[test]
fn operator_watchdog_limits_unattended_transmission() {
    let directory = std::env::temp_dir().join(format!("ft8yl-watchdog-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let source_path = [
        project.join("tests/stubs/qso"),
        project.join("../ft8yl/app/src/main/java"),
        project.join("../ft8yl/radio-core/src/main/java"),
    ]
    .map(|path| path.display().to_string())
    .join(":");
    let status = Command::new("javac")
        .args([
            "-nowarn",
            "-encoding",
            "UTF-8",
            "-implicit:class",
            "-sourcepath",
        ])
        .arg(source_path)
        .arg("-d")
        .arg(&directory)
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/OperatorWatchdogTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "operator watchdog test compilation failed");
    let output = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.OperatorWatchdogTest")
        .output()
        .unwrap();
    assert!(
        output.status.success(),
        "operator watchdog test failed: {}",
        String::from_utf8_lossy(&output.stderr)
    );
    fs::remove_dir_all(directory).unwrap();
}
