use std::{path::Path, process::Command};

#[test]
fn adapter_initialization_does_not_change_radio_frequency() {
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("python3")
        .arg(project.join("../experiments/cat-tests/test_band_spinner.py"))
        .status()
        .expect("run band spinner test");
    assert!(status.success(), "band spinner test failed");
}
