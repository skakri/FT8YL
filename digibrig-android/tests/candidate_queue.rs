use std::{fs, process::Command};

#[test]
fn selected_and_completed_contacts_leave_other_candidates_intact() {
    let directory = std::env::temp_dir().join(format!("ft8yl-candidates-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let root = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    let status =
        Command::new("javac")
            .args(["-Xlint:all", "-Werror", "-d"])
            .arg(&directory)
            .arg(root.join(
                "../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/ft8transmit/CandidateQueue.java",
            ))
            .arg(root.join("tests/java/radio/yl3ask/ft8yl/ft8transmit/CandidateQueueTest.java"))
            .status()
            .unwrap();
    assert!(status.success());
    let status = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.ft8transmit.CandidateQueueTest")
        .status()
        .unwrap();
    assert!(status.success());
    fs::remove_dir_all(directory).unwrap();
}
