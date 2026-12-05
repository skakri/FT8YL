use std::{fs, path::Path, process::Command};

#[test]
fn hamlib_model_selection_requires_explicit_choice() {
    let directory = std::env::temp_dir().join(format!("ft8yl-models-{}", std::process::id()));
    let stub = directory.join("stub");
    for subdir in [
        "android/content",
        "radio/yl3ask/ft8yl",
        "radio/yl3ask/ft8yl/hamlib",
    ] {
        fs::create_dir_all(stub.join(subdir)).unwrap();
    }
    fs::write(stub.join("android/content/Context.java"), "package android.content; public class Context { public Context getApplicationContext(){return this;} public SharedPreferences getSharedPreferences(String n,int m){return null;} }").unwrap();
    fs::write(stub.join("android/content/SharedPreferences.java"), "package android.content; public interface SharedPreferences { int getInt(String n,int v); }").unwrap();
    fs::write(
        stub.join("radio/yl3ask/ft8yl/GeneralVariables.java"),
        "package radio.yl3ask.ft8yl; public class GeneralVariables { public static String rigName; }",
    )
    .unwrap();
    fs::write(stub.join("radio/yl3ask/ft8yl/hamlib/HamlibRig.java"), "package radio.yl3ask.ft8yl.hamlib; public class HamlibRig { public static String[] listModels(){return new String[0];} }").unwrap();
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let mut javac = Command::new("javac");
    javac
        .arg("-Xlint:all")
        .arg("-Werror")
        .arg("-d")
        .arg(&directory);
    for source in [
        "android/content/Context.java",
        "android/content/SharedPreferences.java",
        "radio/yl3ask/ft8yl/GeneralVariables.java",
        "radio/yl3ask/ft8yl/hamlib/HamlibRig.java",
    ] {
        javac.arg(stub.join(source));
    }
    javac
        .arg(
            project
                .join("../ft8yl/app/src/main/java/radio/yl3ask/ft8yl/digibrig/HamlibModels.java"),
        )
        .arg(project.join("tests/java/radio/yl3ask/ft8yl/digibrig/HamlibModelsTest.java"));
    assert!(
        javac.status().unwrap().success(),
        "model test compilation failed"
    );
    assert!(
        Command::new("java")
            .arg("-cp")
            .arg(&directory)
            .arg("radio.yl3ask.ft8yl.digibrig.HamlibModelsTest")
            .status()
            .unwrap()
            .success()
    );
    fs::remove_dir_all(directory).unwrap();
}
