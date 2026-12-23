use std::{fs, path::Path, process::Command};

/// Runs the QSO book by itself: chosen situations, then thousands of random contacts on the air.
#[test]
fn every_completed_contact_is_logged_once() {
    let directory = std::env::temp_dir().join(format!("ft8yl-qso-book-{}", std::process::id()));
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
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/ft8transmit/QsoBookTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "QSO book test compilation failed");
    let output = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.ft8transmit.QsoBookTest")
        .output()
        .unwrap();
    assert!(
        output.status.success(),
        "QSO book test failed: {}",
        String::from_utf8_lossy(&output.stderr)
    );
    fs::remove_dir_all(directory).unwrap();
}
