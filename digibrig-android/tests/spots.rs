use std::{fs, process::Command};

#[test]
fn psk_reporter_mqtt_client_topics_and_spots() {
    let directory = std::env::temp_dir().join(format!("ft8yl-spots-{}", std::process::id()));
    fs::create_dir_all(&directory).unwrap();
    let project = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));
    let spots = project.join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/spots");
    let result = Command::new("javac")
        .args(["-Xlint:all", "-Werror", "-d"])
        .arg(&directory)
        .args(["MqttClient.java", "Spot.java", "PskTopics.java"].map(|f| spots.join(f)))
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/spots/SpotsTest.java"))
        .status()
        .unwrap();
    assert!(result.success(), "spots test compilation failed");
    let result = Command::new("java")
        .arg("-cp")
        .arg(&directory)
        .arg("radio.yl3ask.ft8yl.spots.SpotsTest")
        .status()
        .unwrap();
    assert!(result.success(), "spots test failed");
    fs::remove_dir_all(directory).unwrap();
}
