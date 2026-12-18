use std::{path::Path, process::Command};

/// The decoder's SNR reports, measured on synthesized FT8 at known SNRs.
#[test]
fn reports_follow_the_true_snr() {
    let project = Path::new(env!("CARGO_MANIFEST_DIR"));
    let cpp = project.join("../ft8yl/app/src/main/cpp");
    let lib = cpp.join("ft8_lib");
    let binary = std::env::temp_dir().join(format!("ft8yl-snr-{}", std::process::id()));
    let mut cc = Command::new("cc");
    // The app builds the codec with -O3 -ffast-math; decoder output depends on it.
    cc.args(["-O3", "-ffast-math", "-o"])
        .arg(&binary)
        .arg("-I")
        .arg(&lib)
        .arg("-I")
        .arg(cpp.join("ft8tw"));
    for source in [
        "common/monitor.c",
        "fft/kiss_fft.c",
        "fft/kiss_fftr.c",
        "ft8/constants.c",
        "ft8/crc.c",
        "ft8/decode.c",
        "ft8/encode.c",
        "ft8/ldpc.c",
        "ft8/message.c",
        "ft8/text.c",
    ] {
        cc.arg(lib.join(source));
    }
    cc.arg(cpp.join("ft8tw/signal.c"))
        .arg(project.join("../ft8yl/app/src/testNative/snr_test.c"))
        .arg("-lm");
    assert!(
        cc.status().unwrap().success(),
        "SNR test compilation failed"
    );
    let output = Command::new(&binary).output().unwrap();
    print!("{}", String::from_utf8_lossy(&output.stdout));
    let _ = std::fs::remove_file(&binary);
    assert!(
        output.status.success(),
        "reported SNR strays from the true SNR"
    );
}
