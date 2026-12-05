use std::{fs, process::Command};
#[test]
fn final_73_completion_preserves_user_changes() {
    let dir = std::env::temp_dir().join(format!("ft8yl-final-{}", std::process::id()));
    fs::create_dir_all(&dir).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    assert!(
        Command::new("javac")
            .arg("-d")
            .arg(&dir)
            .arg(project.join(
                "../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/ft8transmit/FinalMessageCompletion.java"
            ))
            .arg(
                project.join("tests/java/radio/yl3ask/ft8yl/ft8transmit/FinalMessageCompletionTest.java")
            )
            .status()
            .unwrap()
            .success()
    );
    assert!(
        Command::new("java")
            .arg("-cp")
            .arg(&dir)
            .arg("radio.yl3ask.ft8yl.ft8transmit.FinalMessageCompletionTest")
            .status()
            .unwrap()
            .success()
    );
    fs::remove_dir_all(dir).unwrap();
}
