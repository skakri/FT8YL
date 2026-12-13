use std::{fs, process::Command};

#[test]
fn tx_spectrogram_finds_each_sent_symbol() {
    let directory = std::env::temp_dir().join(format!("ft8yl-tx-spectrogram-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    let result = Command::new("javac")
        .args(["-Xlint:all", "-Werror", "-d"])
        .arg(&directory)
        .arg(project.join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/spectrum/TxSpectrogram.java"))
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/spectrum/TxSpectrogramTest.java"))
        .status()
        .unwrap();
    assert!(result.success(), "TX spectrogram test compilation failed");
    let result = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.spectrum.TxSpectrogramTest")
        .status()
        .unwrap();
    assert!(result.success(), "TX spectrogram test failed");
    fs::remove_dir_all(directory).unwrap();
}
