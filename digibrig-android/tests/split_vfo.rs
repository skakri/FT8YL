use std::{path::Path, process::Command};

#[test]
fn hamlib_rig_with_unreadable_split_tx_vfo() {
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("python3")
        .arg(project.join("../hamlib-android/tests/split/test_unknown_split_vfo.py"))
        .status()
        .expect("run split VFO test");
    assert!(status.success(), "split VFO test failed");
}
