use std::{fs, path::Path, process::Command};

/// Compiles the real RadioPanelController, SplitProfile, HamlibModels and HamlibRig against the
/// panel and QSO stubs (a fake HamlibNative shadows the JNI bridge) and runs its tests.
#[test]
fn radio_panel_queue_reapply_and_sessions() {
    let directory = std::env::temp_dir().join(format!("ft8yl-radio-panel-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let source_path = [
        project.join("tests/stubs/panel"),
        project.join("tests/stubs/qso"),
        project.join("../ft8yl/app/src/main/java"),
        project.join("../ft8yl/radio-core/src/main/java"),
        project.join("../hamlib-android/java"),
    ]
    .map(|path| path.display().to_string())
    .join(":");
    let status = Command::new("javac")
        .args(["-nowarn", "-encoding", "UTF-8", "-implicit:class", "-sourcepath"])
        .arg(source_path)
        .arg("-d")
        .arg(&directory)
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/RadioPanelControllerTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "radio panel test compilation failed");
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.RadioPanelControllerTest")
        .status()
        .unwrap();
    assert!(status.success(), "radio panel test failed");
    fs::remove_dir_all(directory).unwrap();
}
