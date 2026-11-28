use std::{fs, process::Command};
#[test]
fn java_civ_guard_rejects_unknown_or_different_transmit_frequency() {
    let directory = std::env::temp_dir().join(format!("digibrig-civ-guard-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    assert!(Command::new("javac").arg("-d").arg(&directory)
        .arg(project.join("../ft8cn/app/src/main/java/com/bg7yoz/ft8cn/digibrig/CivTransmitGuard.java"))
        .arg(project.join("tests/java/com/bg7yoz/ft8cn/digibrig/CivTransmitGuardTest.java"))
        .status().unwrap().success());
    assert!(Command::new("java").arg("-cp").arg(&directory)
        .arg("com.bg7yoz.ft8cn.digibrig.CivTransmitGuardTest")
        .status().unwrap().success());
    fs::remove_dir_all(directory).unwrap();
}
