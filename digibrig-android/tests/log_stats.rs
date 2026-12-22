use std::{fs, path::Path, process::Command};

/// Compiles the real LogStats and CountryTable and runs their test on the shipped cty.dat.
#[test]
fn log_statistics() {
    let directory = std::env::temp_dir().join(format!("ft8yl-log-stats-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let source_path = project.join("../ft8yl/app/src/main/java");
    let status = Command::new("javac")
        .args(["-nowarn", "-encoding", "UTF-8", "-implicit:class", "-sourcepath"])
        .arg(source_path)
        .arg("-d")
        .arg(&directory)
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/count/LogStatsTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "log statistics test compilation failed");
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.count.LogStatsTest")
        .arg(project.join("../ft8yl/app/src/main/assets/cty.dat"))
        .status()
        .unwrap();
    assert!(status.success(), "log statistics test failed");
    fs::remove_dir_all(directory).unwrap();
}
