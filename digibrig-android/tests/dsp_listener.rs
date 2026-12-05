use std::{path::Path, process::Command};

#[test]
fn listener_serializes_dsp_and_rejects_stale_results() {
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("python3")
        .arg(project.join("../experiments/dsp-tests/test_listener.py"))
        .status()
        .expect("run DSP listener test");
    assert!(status.success(), "DSP listener test failed");
}
