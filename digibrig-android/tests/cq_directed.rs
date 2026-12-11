use std::{fs, process::Command};

#[test]
fn directed_cqs_are_answered_only_by_stations_they_include() {
    let directory = std::env::temp_dir().join(format!("ft8yl-cq-directed-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let root = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    let status =
        Command::new("javac")
            .args(["-Xlint:all", "-Werror", "-d"])
            .arg(&directory)
            .arg(root.join(
                "../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/ft8transmit/CqDirected.java",
            ))
            .arg(root.join("tests/java/radio/yl3ask/ft8yl/ft8transmit/CqDirectedTest.java"))
            .status()
            .unwrap();
    assert!(status.success());
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.ft8transmit.CqDirectedTest")
        .status()
        .unwrap();
    assert!(status.success());
    fs::remove_dir_all(directory).unwrap();
}
