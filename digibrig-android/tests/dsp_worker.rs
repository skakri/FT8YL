use std::{fs, path::Path, process::Command};

#[test]
fn decoder_worker_is_bounded_and_discards_stale_results() {
    let directory = std::env::temp_dir().join(format!("ft8yl-dsp-worker-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let status = Command::new("javac")
        .args(["-Xlint:all", "-Werror", "-d"])
        .arg(&directory)
        .arg(project.join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/dsp/DspWorker.java"))
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/dsp/DspWorkerTest.java"))
        .status()
        .unwrap();
    assert!(status.success(), "DSP worker test did not compile");
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.dsp.DspWorkerTest")
        .status()
        .unwrap();
    assert!(status.success(), "DSP worker test failed");
    fs::remove_dir_all(directory).unwrap();
}
