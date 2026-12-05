use std::{path::Path, process::Command};

#[test]
fn cat_writes_report_transport_failures() {
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("python3")
        .arg(project.join("../hamlib-android/tests/transport/test_cat_transport.py"))
        .status()
        .expect("run CAT transport test");
    assert!(status.success(), "CAT transport test failed");
}
