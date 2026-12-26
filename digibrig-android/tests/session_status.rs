use std::{fs, path::Path, process::Command};

/// Runs the session notification texts by themselves: every operating state and its values.
#[test]
fn session_status_describes_every_state() {
    let directory = std::env::temp_dir().join(format!("ft8yl-session-status-{}", std::process::id()));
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
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/SessionStatusTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "session status test compilation failed");
    let output = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.SessionStatusTest")
        .output()
        .unwrap();
    assert!(
        output.status.success(),
        "session status test failed: {}",
        String::from_utf8_lossy(&output.stderr)
    );
    fs::remove_dir_all(directory).unwrap();
}
