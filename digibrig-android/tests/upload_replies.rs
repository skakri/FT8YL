use std::{fs, path::Path, process::Command};

#[test]
fn logbook_replies_decide_upload_outcomes() {
    let directory = std::env::temp_dir().join(format!("ft8yl-upload-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let source = project.join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/log");
    let status = Command::new("javac")
        .arg("-Xlint:all")
        .arg("-Werror")
        .arg("-d")
        .arg(&directory)
        .arg(project.join("tests/stubs/settings/radio/yl3ask/ft8yl/settings/Settings.java"))
        .arg(source.join("LogUploader.java"))
        .arg(source.join("UploadReplies.java"))
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/log/UploadRepliesTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "upload reply test compilation failed");
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.log.UploadRepliesTest")
        .status()
        .unwrap();
    assert!(status.success(), "upload reply test failed");
    fs::remove_dir_all(directory).unwrap();
}
