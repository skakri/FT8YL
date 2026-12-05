use std::{fs, path::Path, process::Command};

#[test]
fn local_cat_ptt_release_and_failures() {
    let directory = std::env::temp_dir().join(format!("ft8yl-direct-ptt-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR")).join("../hamlib-android");
    let status = Command::new("javac")
        .args(["-Xlint:all", "-Werror", "-d"])
        .arg(&directory)
        .arg(project.join("java/radio/yl3ask/ft8yl/hamlib/DirectCatPtt.java"))
        .arg(project.join("tests/radio/yl3ask/ft8yl/hamlib/DirectCatPttTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "local CAT PTT test did not compile");
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.hamlib.DirectCatPttTest")
        .status()
        .unwrap();
    assert!(status.success(), "local CAT PTT test failed");
    fs::remove_dir_all(directory).unwrap();
}
