use std::{fs, path::Path, process::Command};

/// Compiles CallingCommands with the real FT8TransmitSignal against the QSO stubs (listed first
/// on the source path, so they shadow the real classes) and runs each calling entry point.
#[test]
fn calling_commands_change_the_target_once() {
    let directory = std::env::temp_dir().join(format!("ft8yl-calling-{}", std::process::id()));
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
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/CallingCommandsTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "calling command test compilation failed");
    let output = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.CallingCommandsTest")
        .output()
        .unwrap();
    // The app logs candidate removals to stdout; show only the failure output.
    assert!(
        output.status.success(),
        "calling command test failed: {}",
        String::from_utf8_lossy(&output.stderr)
    );
    fs::remove_dir_all(directory).unwrap();
}
