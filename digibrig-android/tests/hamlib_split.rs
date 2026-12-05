use std::{fs, path::Path, process::Command};

#[test]
fn split_sequence_and_failures() {
    let directory = std::env::temp_dir().join(format!("ft8yl-hamlib-split-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let root = project.join("../hamlib-android");
    let status = Command::new("javac")
        .arg("-Xlint:all")
        .arg("-Werror")
        .arg("-d")
        .arg(&directory)
        .arg(root.join("java/radio/yl3ask/ft8yl/hamlib/SplitController.java"))
        .arg(root.join("tests/radio/yl3ask/ft8yl/hamlib/SplitControllerTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "split test compilation failed");
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.hamlib.SplitControllerTest")
        .status()
        .unwrap();
    assert!(status.success(), "split test failed");
    fs::remove_dir_all(directory).unwrap();
}
