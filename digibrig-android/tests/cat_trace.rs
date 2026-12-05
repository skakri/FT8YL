use std::{fs, path::Path, process::Command};

#[test]
fn cat_trace_is_bounded_and_thread_safe() {
    let directory = std::env::temp_dir().join(format!("ft8yl-cat-trace-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let root = project.join("../hamlib-android");
    let status = Command::new("javac")
        .args(["-Xlint:all", "-Werror", "-d"])
        .arg(&directory)
        .arg(root.join("java/radio/yl3ask/ft8yl/digibrig/CatTrace.java"))
        .arg(root.join("tests/radio/yl3ask/ft8yl/digibrig/CatTraceTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "CAT trace test compilation failed");
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.digibrig.CatTraceTest")
        .status()
        .unwrap();
    assert!(status.success(), "CAT trace test failed");
    fs::remove_dir_all(directory).unwrap();
}
