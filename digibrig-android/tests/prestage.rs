use std::{path::Path, process::Command};

#[test]
fn prestage_reuses_cat_and_fails_closed_before_ptt() {
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("python3")
        .arg(project.join("../hamlib-android/tests/prestage/test_prestage.py"))
        .status()
        .expect("run pre-stage integration test");
    assert!(status.success(), "pre-stage integration test failed");
}
