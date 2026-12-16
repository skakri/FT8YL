use std::{fs, path::Path, process::Command};

/// Compiles the real MessageHistory and QthLookup against the QSO stubs and runs their tests.
#[test]
fn message_history_rules_and_cost() {
    let directory = std::env::temp_dir().join(format!("ft8yl-message-history-{}", std::process::id()));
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
        .args(["-nowarn", "-encoding", "UTF-8", "-implicit:class", "-sourcepath"])
        .arg(source_path)
        .arg("-d")
        .arg(&directory)
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/MessageHistoryTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "message history test compilation failed");
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.MessageHistoryTest")
        .status()
        .unwrap();
    assert!(status.success(), "message history test failed");
    fs::remove_dir_all(directory).unwrap();
}
