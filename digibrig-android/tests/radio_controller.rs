use std::{fs, process::Command};

#[test]
fn radio_controller_split_plans_and_dial_restoration() {
    let directory = std::env::temp_dir().join(format!("ft8yl-radio-controller-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let core = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../ft8yl/radio-core/src");
    let main = core.join("main/java/radio/yl3ask/ft8yl/radio");
    let result = Command::new("javac")
        .arg("-d")
        .arg(&directory)
        .args(["RadioController.java", "DialFrequency.java", "DialUpdates.java", "SpectrumDialController.java"].map(|f| main.join(f)))
        .arg(core.join("test/java/radio/yl3ask/ft8yl/radio/RadioControllerTest.java"))
        .arg(core.join("test/java/radio/yl3ask/ft8yl/radio/SpectrumDialControllerTest.java"))
        .status()
        .unwrap();
    assert!(result.success(), "radio controller test compilation failed");
    let result = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.radio.RadioControllerTest")
        .status()
        .unwrap();
    assert!(result.success(), "radio controller test failed");
    fs::remove_dir_all(directory).unwrap();
}
