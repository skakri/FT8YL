use std::{fs, path::Path, process::Command};

#[test]
fn prepared_transmit_cache_is_session_bound_and_single_use() {
    let directory = std::env::temp_dir().join(format!("ft8yl-prepared-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("javac")
        .arg("-d")
        .arg(&directory)
        .arg(project.join(
            "../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/digibrig/PreparedTransmitCache.java",
        ))
        .arg(project.join(
            "../ft8yl/radio-core/src/main/java/radio/yl3ask/ft8yl/radio/RadioController.java",
        ))
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/digibrig/PreparedTransmitCacheTest.java"))
        .status()
        .unwrap();
    assert!(
        status.success(),
        "prepared transmit test compilation failed"
    );
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.digibrig.PreparedTransmitCacheTest")
        .status()
        .unwrap();
    assert!(status.success(), "prepared transmit test failed");
    fs::remove_dir_all(directory).unwrap();
}
