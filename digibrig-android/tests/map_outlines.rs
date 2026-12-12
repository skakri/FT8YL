use std::{fs, process::Command};

#[test]
fn bundled_outlines_read_and_project() {
    let directory = std::env::temp_dir().join(format!("ft8yl-map-outlines-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    let map = project.join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/map");
    let result = Command::new("javac")
        .args(["-Xlint:all", "-Werror", "-d"])
        .arg(&directory)
        .args(["AzimuthalProjection.java", "Geodesy.java", "Outlines.java"].map(|f| map.join(f)))
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/map/OutlinesTest.java"))
        .status()
        .unwrap();
    assert!(result.success(), "outlines test compilation failed");
    let result = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.map.OutlinesTest")
        .arg(project.join("../ft8yl/app/src/main/assets/map_outlines.bin"))
        .status()
        .unwrap();
    assert!(result.success(), "outlines test failed");
    fs::remove_dir_all(directory).unwrap();
}
