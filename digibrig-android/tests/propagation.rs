use std::{fs, process::Command};

fn run(test: &str, sources: &[&str], args: &[&std::path::Path]) {
    let directory = std::env::temp_dir().join(format!("ft8yl-propagation-{}-{}", test, std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    let main = project.join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl");
    let result = Command::new("javac")
        .args(["-Xlint:all", "-Werror", "-d"])
        .arg(&directory)
        .args(sources.iter().map(|s| main.join(s)))
        .arg(project.join(format!("tests/java/radio/yl3ask/ft8yl/propagation/{test}.java")))
        .status()
        .unwrap();
    assert!(result.success(), "{test} compilation failed");
    let result = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg(format!("radio.yl3ask.ft8yl.propagation.{test}"))
        .args(args)
        .status()
        .unwrap();
    assert!(result.success(), "{test} failed");
    fs::remove_dir_all(directory).unwrap();
}

#[test]
fn ccir_maps_match_pyiri() {
    let asset = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../ft8yl/app/src/main/assets/ccir.bin");
    run("CcirTest", &["propagation/Ccir.java"], &[&asset]);
}

#[test]
fn path_muf_geometry_absorption_and_data() {
    let assets = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../ft8yl/app/src/main/assets");
    run(
        "PathMufTest",
        &[
            "propagation/Ccir.java", "propagation/Modip.java", "propagation/SolarIndex.java",
            "propagation/MufDeciles.java", "propagation/Drap.java", "propagation/Ionosphere.java", "propagation/PathMuf.java", "propagation/MufShade.java",
            "map/AzimuthalProjection.java", "map/Geodesy.java", "map/Sun.java",
        ],
        &[&assets.join("ccir.bin"), &assets.join("modip.bin"),
          &std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("tests/p533.csv"), &assets.join("p1239.bin")],
    );
}
