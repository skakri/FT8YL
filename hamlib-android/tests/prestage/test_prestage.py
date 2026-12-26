#!/usr/bin/env python3
"""Exercise the real connector's pre-stage and PTT guards using fake I/O."""

from pathlib import Path
import subprocess
import tempfile
import textwrap

ROOT = Path(__file__).resolve().parents[3]
APP = ROOT / "ft8yl/app/src/main/java"
CORE = ROOT / "ft8yl/radio-core/src/main/java/radio/yl3ask/ft8yl/radio/RadioController.java"
STUBS = {
    "radio/yl3ask/ft8yl/rigs/BaseRigOperation.java": """package radio.yl3ask.ft8yl.rigs;
        public class BaseRigOperation { public static boolean checkIsWSPR2(long hz) { return false; } }""",
    "radio/yl3ask/ft8yl/BuildConfig.java": "package radio.yl3ask.ft8yl; public class BuildConfig { public static final boolean DEBUG = true; }",
    "android/os/SystemClock.java": """package android.os; public class SystemClock {
        public static long elapsedRealtime() { return System.nanoTime() / 1_000_000L; }
        public static long uptimeMillis() { return elapsedRealtime(); }
    }""",
    "android/os/Process.java": """package android.os; public class Process {
        public static final int THREAD_PRIORITY_AUDIO = -16, THREAD_PRIORITY_URGENT_AUDIO = -19;
        public static int myTid() { return 1; }
        public static int getThreadPriority(int id) { return 0; }
        public static void setThreadPriority(int value) { }
    }""",
    "android/util/Log.java": """package android.util; public class Log {
        public static int i(String t,String m) { return 0; }
        public static int w(String t,String m) { return 0; }
        public static int e(String t,String m) { return 0; }
    }""",
    "radio/yl3ask/ft8yl/connector/BaseRigConnector.java": """package radio.yl3ask.ft8yl.connector;
        public class BaseRigConnector {
            public BaseRigConnector(int mode) { }
            public void connect() { } public void disconnect() { }
            public boolean isConnected() { return true; }
            protected void onSendData(byte[] data) { }
            public Status getOnConnectorStateChanged() { return new Status(); }
            public static class Status { public void onConnected() { } public void onDisconnected() { } }
        }
    """,
    "radio/yl3ask/ft8yl/ft8transmit/FT8TransmitSignal.java": """package radio.yl3ask.ft8yl.ft8transmit;
        public class FT8TransmitSignal {
            public int sequential = 0;
            public int audioHz = 1000;
            public boolean active = true, transmitting = true;
            public boolean isTransmitAudioActive() { return transmitting; }
            public boolean isActivated() { return active; }
            public boolean isTransmitting() { return transmitting; }
            public static int keyings;
            public void keyed() { keyings++; }
            public boolean matchesTxAudioOffset(int expectedHz) { return audioHz == expectedHz; }
        }
    """,
    "radio/yl3ask/ft8yl/timer/UtcTimer.java": """package radio.yl3ask.ft8yl.timer; public class UtcTimer {
        public static long time = 15000;
        public static long getSystemTime() { return time; }
        public static int sequential(long utc, boolean ft4) { return 0; }
    }""",
    "radio/yl3ask/ft8yl/hamlib/HamlibRig.java": """package radio.yl3ask.ft8yl.hamlib;
        import java.io.IOException;
        import java.util.concurrent.CountDownLatch;
        import radio.yl3ask.ft8yl.radio.RadioController;
        public class HamlibRig implements RadioController.Backend {
            public long rx = 7074000, tx = 7075000;
            public int writes, reads;
            public CountDownLatch begin, resume;
            public long lastSplitCheckMillis;
            private final RadioController controller = new RadioController(this);
            public RadioController controller() { return controller; }
            public interface Read<T> { T get() throws IOException; }
            public synchronized <T> T coalesceReads(Read<T> work) throws IOException { return work.get(); }
            public RadioController.State read(boolean preparing) throws IOException {
                lastSplitCheckMillis = android.os.SystemClock.elapsedRealtime();
                reads++;
                if (preparing && begin != null) {
                    begin.countDown();
                    try { resume.await(); }
                    catch (InterruptedException error) { throw new IOException(error); }
                }
                return new RadioController.State(1, 2, rx, tx, RadioController.Split.ON);
            }
            public void writeTx(RadioController.State route, long value) { writes++; tx = value; }
            public void restoreRoute(RadioController.State route) { }
        }
    """,
    "radio/yl3ask/ft8yl/digibrig/HamlibCatSession.java": """package radio.yl3ask.ft8yl.digibrig;
        import java.io.IOException; import radio.yl3ask.ft8yl.hamlib.HamlibRig;
        public class HamlibCatSession {
            public interface FailureHandler { void failed(IOException e); }
            public interface BeforeKey { void check() throws IOException; }
            public interface LeaseGate { void run(BeforeKey action) throws IOException; }
            public static Runnable beforeKey; public final HamlibRig radio = new HamlibRig();
            public int keyed, released;
            public long lastReleaseMillis;
            public HamlibCatSession(long h, FailureHandler f) { }
            public void open(int m,int a) { } public void close() throws IOException { }
            public HamlibRig rig() { return radio; } public java.util.function.Supplier<String> captureTrace(long since) { return null; }
            public void keyWithLease(BeforeKey guard, LeaseGate gate) throws IOException {
                if (beforeKey != null) beforeKey.run();
                gate.run(() -> { guard.check(); keyed++; });
            }
            public void releasePtt() throws IOException {
                released++;
                lastReleaseMillis = android.os.SystemClock.elapsedRealtime();
            }
        }
    """,
    "radio/yl3ask/ft8yl/digibrig/DigibrigNative.java": """package radio.yl3ask.ft8yl.digibrig;
        import java.io.IOException; public class DigibrigNative {
            public static long connect(String a,byte[] c,String t) throws IOException { return 1; }
            public static void close(long h) throws IOException { }
            public static byte[] spectrumRow(long h,long dial,int width,int span,float center,boolean restore) throws IOException { return null; }
            public static void setBaud(long h,int b) throws IOException { }
            public static void bufferAudio(long h) throws IOException { }
            public static void setReceiveRate(long h,int hz) throws IOException { }
            public static float[] renderAudio(long h,boolean monitor) throws IOException { return new float[1]; }
            public static long[] pathStats(long h) throws IOException { return new long[5]; }
            public static long[] receiveStats(long h) throws IOException { return new long[4]; }
            public static boolean supportsCatPtt(long h) throws IOException { return true; }
            public static int txLeadMillis(long h) throws IOException { return 5000; }
            static boolean pending;
            static int activated;
            public static void stageAudio(long h,byte[] p) throws IOException {
                if (pending || p.length != 200 * 960) throw new AssertionError("invalid prefix");
                pending = true;
            }
            static boolean failReceipt;
            public static void confirmPrefix(long h) throws IOException {
                if (failReceipt) throw new IOException("missing receipt");
            }
            public static void activateAudio(long h) throws IOException {
                if (!pending) throw new AssertionError("missing prefix");
                pending = false;
                activated++;
            }
            public static void discardPendingAudio(long h) throws IOException { pending = false; }
            public static void sendAudio(long h,byte[] p) throws IOException { }
        }
    """,

}


def main():
    with tempfile.TemporaryDirectory(prefix="ft8yl-prestage-") as temp:
        temp = Path(temp)
        for name, content in STUBS.items():
            path = temp / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(textwrap.dedent(content))
        sources = list(temp.rglob("*.java"))
        sources += [
            APP / "radio/yl3ask/ft8yl/RadioState.java",
            APP / "radio/yl3ask/ft8yl/spectrum/ReceiveSpectrum.java",
            APP / "radio/yl3ask/ft8yl/digibrig/TransmitAudio.java",
            APP / "radio/yl3ask/ft8yl/digibrig/DigibrigConnector.java",
            APP / "radio/yl3ask/ft8yl/digibrig/PreparedTransmitCache.java",
            APP / "radio/yl3ask/ft8yl/digibrig/TxSlotTiming.java",
            CORE,
            Path(__file__).with_name("PrestageTest.java"),
        ]
        subprocess.run(
            ["javac", "-d", str(temp / "classes"), *map(str, sources)], check=True
        )
        subprocess.run(
            [
                "java",
                "-cp",
                str(temp / "classes"),
                "radio.yl3ask.ft8yl.digibrig.PrestageTest",
            ],
            check=True,
        )


if __name__ == "__main__":
    main()
