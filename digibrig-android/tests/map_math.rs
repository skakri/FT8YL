use std::{fs, process::Command};

#[test]
fn azimuthal_projection_great_circles_and_sun_position() {
    let directory = std::env::temp_dir().join(format!("ft8yl-map-math-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    let map = project.join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/map");
    let result = Command::new("javac")
        .args(["-Xlint:all", "-Werror", "-d"])
        .arg(&directory)
        .arg(map.join("AzimuthalProjection.java"))
        .arg(map.join("Geodesy.java"))
        .arg(map.join("Sun.java"))
        .arg(map.join("NightShade.java"))
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/map/MapMathTest.java"))
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/map/NightShadeTest.java"))
        .status()
        .unwrap();
    assert!(result.success(), "map math test compilation failed");
    let result = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.map.MapMathTest")
        .status()
        .unwrap();
    assert!(result.success(), "map math test failed");
    let result = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.map.NightShadeTest")
        .status()
        .unwrap();
    assert!(result.success(), "night shade test failed");
    fs::remove_dir_all(directory).unwrap();
}
