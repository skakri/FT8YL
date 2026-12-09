use std::{fs, path::Path, process::Command};

/// Compiles the real FT8TransmitSignal, GeneralVariables and Ft8Message against the Android and
/// app stubs in tests/stubs/qso (listed first on the source path, so they shadow the real
/// classes) and runs the auto-sequencer characterization test.
#[test]
fn auto_sequencer_follows_the_qso_steps() {
    let directory = std::env::temp_dir().join(format!("ft8yl-sequencer-{}", std::process::id()));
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
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/ft8transmit/QsoSequencerTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "sequencer test compilation failed");
    let output = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.ft8transmit.QsoSequencerTest")
        .output()
        .unwrap();
    // The app logs candidate removals to stdout; show only the failure output.
    assert!(
        output.status.success(),
        "sequencer test failed: {}",
        String::from_utf8_lossy(&output.stderr)
    );
    fs::remove_dir_all(directory).unwrap();
}
