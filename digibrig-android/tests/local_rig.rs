use std::{path::Path, process::Command};

#[test]
fn local_rig_owns_cat_and_releases_ptt() {
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("python3")
        .arg(project.join("../hamlib-android/tests/transport/test_local_rig.py"))
        .status()
        .expect("run local rig test");
    assert!(status.success(), "local rig test failed");
}
