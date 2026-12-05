use std::{path::Path, process::Command};

#[test]
fn audio_monitors_and_ring_preserve_samples() {
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("python3")
        .arg(project.join("../experiments/dsp-tests/test_recorder.py"))
        .status()
        .expect("run recorder test");
    assert!(status.success(), "recorder test failed");
}
