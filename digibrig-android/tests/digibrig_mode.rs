use std::{path::Path, process::Command};

#[test]
fn mode_readiness_gates_transmit() {
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("python3")
        .arg(project.join("../experiments/cat-tests/test_digibrig_mode.py"))
        .status()
        .expect("run mode test");
    assert!(status.success(), "mode test failed");
}
