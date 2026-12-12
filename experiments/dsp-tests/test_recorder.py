#!/usr/bin/env python3
"""Exercise the audio monitors with Android I/O stubbed."""

from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
STUBS = {
    "android/annotation/SuppressLint.java": "package android.annotation; public @interface SuppressLint { String[] value(); }",
    "android/media/AudioFormat.java": "package android.media; public class AudioFormat { public static final int CHANNEL_IN_MONO=1, ENCODING_PCM_FLOAT=2; }",
    "android/util/Log.java": "package android.util; public class Log { public static int d(String t,String m){return 0;} public static int e(String t,String m){return 0;} }",
    "radio/yl3ask/ft8yl/LogExt.java": "package radio.yl3ask.ft8yl; public class LogExt { public static void d(String t,String m){} }",
    "radio/yl3ask/ft8yl/GeneralVariables.java": "package radio.yl3ask.ft8yl; public class GeneralVariables { }",
    "radio/yl3ask/ft8yl/wave/MicRecorder.java": "package radio.yl3ask.ft8yl.wave; public class MicRecorder { public interface OnDataListener { void onDataReceived(float[] b,int n); } public void start(){} public void stopRecord(){} public void setOnDataListener(OnDataListener l){} }",
    "radio/yl3ask/ft8yl/wave/WriteWavHeader.java": "package radio.yl3ask.ft8yl.wave; import java.io.*; public class WriteWavHeader { public WriteWavHeader(int a,int b,int c,int d){} public void writeHeader(DataOutputStream d)throws IOException{} }",
    "RecorderTest.java": """import radio.yl3ask.ft8yl.wave.HamRecorder;
public class RecorderTest {
 public static void main(String[] args) {
  HamRecorder recorder=new HamRecorder(n->{}); recorder.setDataFromLan(); recorder.startRecord(); final int[] completed={0};
  recorder.getVoiceData(1,true,data->{if(data.length!=12||data[11]!=11)throw new AssertionError("first monitor");completed[0]++;});
  recorder.getVoiceData(1,true,data->{if(data.length!=12||data[11]!=11)throw new AssertionError("second monitor");completed[0]++;});
  float[] frame=new float[12];for(int i=0;i<frame.length;i++)frame[i]=i;recorder.doOnWaveDataReceived(frame.length,frame);
  if(completed[0]!=2||recorder.getVoiceMonitorCount()!=0)throw new AssertionError("self-removing monitors");
  recorder.getVoiceData(3, true, 1, data -> {
    if(data.length!=36||data[11]!=12||data[12]!=0||data[35]!=0)throw new AssertionError("checkpoint padding");
    completed[0]++;
  }, data -> {
    if(data.length!=36||data[11]!=12||data[12]!=13||data[35]!=36)throw new AssertionError("full capture");
    completed[0]++;
  });
  float[] slot=new float[36];for(int i=0;i<slot.length;i++)slot[i]=i+1;
  recorder.doOnWaveDataReceived(18,slot);
  if(completed[0]!=3)throw new AssertionError("checkpoint was not emitted before completion");
  recorder.doOnWaveDataReceived(18,java.util.Arrays.copyOfRange(slot,18,36));
  if(completed[0]!=4||recorder.getVoiceMonitorCount()!=0)throw new AssertionError("checkpoint repeated");
  // A capture that starts late reads what it missed from the history (here: from the oldest sample).
  recorder.getVoiceData(1, true, 0, null, data -> {
    if(data.length!=12||data[0]!=0||data[11]!=11)throw new AssertionError("late capture backfill");
    completed[0]++;
  }, 0);
  if(completed[0]!=5||recorder.getVoiceMonitorCount()!=0)throw new AssertionError("backfilled capture lingered");
  final int[] pending = {480};
  HamRecorder.VoiceDataMonitor spectrum = recorder.getVoiceData(20, false,
      new radio.yl3ask.ft8yl.wave.OnGetVoiceDataDone() {
        public void onGetDone(float[] data) { throw new AssertionError("missing timing"); }
        public void onGetDone(float[] data, int remaining) {
          if (remaining != pending[0]) throw new AssertionError("incorrect burst timestamp");
          pending[0] -= 240;
        }
      });
  recorder.doOnWaveDataReceived(720, new float[720]);
  if (pending[0] != -240) throw new AssertionError("missing waterfall hops");
  recorder.deleteVoiceDataMonitor(spectrum);
 }
}""",
}
with tempfile.TemporaryDirectory(prefix="ft8yl-recorder-") as temp:
    temp = Path(temp)
    files = []
    for name, content in STUBS.items():
        path = temp / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
        files.append(str(path))
    src = ROOT / "ft8yl/app/src/main/java/radio/yl3ask/ft8yl/wave"
    for name in (
        "HamRecorder.java",
        "OnVoiceMonitorChanged.java",
        "OnGetVoiceDataDone.java",
        "OnHamRecord.java",
        "AudioHistory.java",
    ):
        files.append(str(src / name))
    subprocess.run(
        ["javac", "-Xlint:all", "-Werror", "-d", str(temp / "classes"), *files],
        check=True,
    )
    subprocess.run(["java", "-cp", str(temp / "classes"), "RecorderTest"], check=True)
