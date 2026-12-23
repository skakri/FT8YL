#!/usr/bin/env python3
"""Exercise the actual listener with controlled clocks and fake native DSP."""

from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
STUBS = {
    "android/os/SystemClock.java": """package android.os;
public class SystemClock {
    public static long now;
    public static long elapsedRealtime() { return now; }
}""",
    "android/util/Log.java": "package android.util; public class Log { public static int d(String t,String m){return 0;} public static int e(String t,String m){return 0;} }",
    "android/os/Trace.java": "package android.os; public class Trace { public static void beginSection(String name){} public static void endSection(){} }",
    "android/os/Looper.java": "package android.os; public class Looper { public static Looper getMainLooper(){return new Looper();} }",
    "android/os/Handler.java": "package android.os; public class Handler { public Handler(Looper l){} public boolean post(Runnable r){r.run();return true;} public static Runnable delayed; public boolean postDelayed(Runnable r,long ms){delayed=r;return true;} public void removeCallbacks(Runnable r){} }",
    "android/media/AudioTrack.java": "package android.media; public class AudioTrack { public static final int MODE_STREAM=1; public AudioTrack(int a,int b,int c,int d,int e,int f){} public void play(){} public int write(short[] b,int o,int l){return l;} }",
    "android/media/AudioManager.java": "package android.media; public class AudioManager { public static final int STREAM_MUSIC=1; }",
    "android/media/AudioFormat.java": "package android.media; public class AudioFormat { public static final int CHANNEL_OUT_MONO=1,ENCODING_PCM_16BIT=2; }",
    "androidx/lifecycle/MutableLiveData.java": "package androidx.lifecycle; public class MutableLiveData<T> { public void postValue(T t){} }",
    "radio/yl3ask/ft8yl/LogExt.java": 'package radio.yl3ask.ft8yl; public class LogExt { public static void d(String a,String b){} public static void i(String a,String b){} }',
    "radio/yl3ask/ft8yl/FT8Common.java": "package radio.yl3ask.ft8yl; public class FT8Common { public static final int FT4_SLOT_TIME_MILLISECOND=7500,FT8_SLOT_TIME_MILLISECOND=15000,FT8_MODE=8,FT4_MODE=4; }",
    "radio/yl3ask/ft8yl/Ft8Message.java": """package radio.yl3ask.ft8yl; public class Ft8Message { public long utcTime,band; public int signalFormat,snr,i3,n3; public float time_sec,freq_hz; public boolean isValid; public String callsignFrom="",callsignTo="",maidenGrid="",extraInfo=""; public Ft8Message(int mode){} public Ft8Message(Ft8Message x){utcTime=x.utcTime;band=x.band;} public String getMessageText(){return callsignFrom+callsignTo+extraInfo;} }""",
    "radio/yl3ask/ft8yl/ft8transmit/FT8TransmitSignal.java": """package radio.yl3ask.ft8yl.ft8transmit; import androidx.lifecycle.MutableLiveData; public class FT8TransmitSignal { public int sequential; public boolean isTransmitting(){return false;} public MutableLiveData<Integer> mutableSequential=new MutableLiveData<>(); public void announceSlot(){ mutableSequential.postValue(sequential); } public volatile long decodingSlot=-1; public void decoding(long slot){decodingSlot=slot;} public void decoded(long slot){if(slot==decodingSlot)decodingSlot=-1;} }""",
    "radio/yl3ask/ft8yl/settings/Settings.java": """package radio.yl3ask.ft8yl.settings;
        public class Settings { public int deepDecodeMode=1; public String myCallsign="MYCALL"; }""",
    "radio/yl3ask/ft8yl/AppContext.java": """package radio.yl3ask.ft8yl;
        public class AppContext {
            public static volatile radio.yl3ask.ft8yl.settings.Settings current = new radio.yl3ask.ft8yl.settings.Settings();
            public static radio.yl3ask.ft8yl.settings.Settings preferences() { return current; }
        }""",
    "radio/yl3ask/ft8yl/Ft8DecodedMessage.java": """package radio.yl3ask.ft8yl; import java.nio.*; import java.util.concurrent.*; public class Ft8DecodedMessage { public int i3,n3,snr; public float time_sec,freq_hz; public String callsignFrom=\"K1ABC\",callsignTo=\"CQ\",maidenGrid=\"AA00\"; public static volatile CountDownLatch entered,release; public static volatile String thread; public static volatile int first,bufferId; public static volatile long slot; public static volatile boolean early; public static volatile String own; public static void saveCallsign(String c){own=c;} public static Ft8DecodedMessage[] decodeFromVoice(ByteBuffer b,int max,int mode,boolean ft4,long s,boolean e0){thread=Thread.currentThread().getName();slot=s;early=e0;first=(int)b.asFloatBuffer().get(0);bufferId=System.identityHashCode(b); CountDownLatch e=entered,r=release;if(e!=null)e.countDown();if(r!=null)try{r.await();}catch(InterruptedException x){Thread.currentThread().interrupt();} return new Ft8DecodedMessage[]{new Ft8DecodedMessage()};} }""",
    "radio/yl3ask/ft8yl/database/DatabaseOpr.java": "package radio.yl3ask.ft8yl.database; public class DatabaseOpr {}",
    "radio/yl3ask/ft8yl/ft8signal/FT8Package.java": "package radio.yl3ask.ft8yl.ft8signal; public class FT8Package {}",
    "radio/yl3ask/ft8yl/ft8listener/A91List.java": "package radio.yl3ask.ft8yl.ft8listener; public class A91List { public void clear(){} }",
    "radio/yl3ask/ft8yl/timer/OnUtcTimer.java": "package radio.yl3ask.ft8yl.timer; public interface OnUtcTimer { void doHeartBeatTimer(long t); void doOnSecTimer(long t); }",
    "radio/yl3ask/ft8yl/timer/UtcTimer.java": """package radio.yl3ask.ft8yl.timer; public class UtcTimer { public static int delay; private boolean running; public static OnUtcTimer callback; public UtcTimer(int n,boolean b,OnUtcTimer t){callback=t;} public static long now; public static long getSystemTime(){return now;} public static String getTimeStr(long t){return \"\";} public static int sequential(long t){return 0;} public int getTime_sec(){return 0;} public void start(){running=true;} public void stop(){running=false;} public void delete(){} public boolean isRunning(){return running;} }""",
    "ListenerTest.java": """import java.util.*; import java.util.concurrent.*; import java.util.concurrent.atomic.*; import radio.yl3ask.ft8yl.*; import radio.yl3ask.ft8yl.ft8listener.*;
public class ListenerTest {
 static final RadioState.Writer writer=RadioState.openSession();
 static void waitFor(CountDownLatch l)throws Exception{if(!l.await(3,TimeUnit.SECONDS))throw new AssertionError(\"timeout\");}
 static class Observer implements OnFt8Listen {
  volatile CountDownLatch done=new CountDownLatch(1);
  volatile int count;
  volatile radio.yl3ask.ft8yl.settings.Settings received;
  volatile CountDownLatch early=new CountDownLatch(1);
  long simulatedMs, receivedMs;
  boolean receivedFt4;
  public void onEarlyDecode(ArrayList<Ft8Message> m){if(!m.isEmpty())early.countDown();}
  public void beforeListen(long t){android.os.SystemClock.now += simulatedMs;}
  public void afterDecode(long t,float d,RadioState state,long durationMs,ArrayList<Ft8Message> m,boolean deep,radio.yl3ask.ft8yl.settings.Settings settings){
   received = settings;
   receivedMs = durationMs;
   boolean ft4=state.isFT4;
   receivedFt4 = ft4;
   count++;
   done.countDown();
  }
 }
 static void checkDecode(FT8SignalListener listener, Observer o, boolean ft4, long ms)throws Exception {
  writer.mode(false,ft4);
  o.simulatedMs = ms;
  o.done = new CountDownLatch(1);
  listener.decodeFt8(100, new float[]{7});
  waitFor(o.done);
  if(o.receivedMs != ms || o.receivedFt4 != ft4)
   throw new AssertionError("wrong reply decision for ft4=" + ft4 + " duration=" + ms);
 }
 static void block(){Ft8DecodedMessage.entered=new CountDownLatch(1);Ft8DecodedMessage.release=new CountDownLatch(1);} static void unblock(){Ft8DecodedMessage.release.countDown();Ft8DecodedMessage.entered=null;Ft8DecodedMessage.release=null;}
 public static void main(String[] args)throws Exception {
  writer.tune(7074000);
  RadioState initialState=RadioState.current();
  writer.receive(initialState.band,initialState.receiveSpectrum,false);
  if(!initialState.isCurrent())throw new AssertionError("identical CAT poll invalidated work");
  writer.tune(14074000);
  RadioState moved=RadioState.current();
  if(initialState.isCurrent() || moved.generation!=initialState.generation+1
      || moved.spectrumContext!=initialState.spectrumContext)throw new AssertionError("dial context");
  writer.receive(initialState.band,radio.yl3ask.ft8yl.spectrum.ReceiveSpectrum.UPPER,true);
  RadioState routed=RadioState.current();
  if(routed.band!=initialState.band || routed.receiveSpectrum==initialState.receiveSpectrum
      || routed.spectrumContext!=moved.spectrumContext+1)throw new AssertionError("route context");
  writer.mode(true,false); writer.mode(false,false);
  if(routed.isCurrent())throw new AssertionError("phone round trip reused generation");
  Observer o=new Observer(); radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal tx=new radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal(); FT8SignalListener listener=new FT8SignalListener(null,()->tx,o); AtomicReference<radio.yl3ask.ft8yl.wave.OnGetVoiceDataDone> preview = new AtomicReference<>(), complete = new AtomicReference<>();
  AtomicInteger captures = new AtomicInteger();
  AtomicLong starts = new AtomicLong();
  listener.setOnWaveDataListener((duration,start,checkpoint,early,done)->{
    captures.incrementAndGet(); starts.set(start - System.nanoTime() / 1_000_000L);
    if(duration!=13800||checkpoint!=11300)throw new AssertionError("incorrect FT8 capture windows");
    preview.set(early); complete.set(done);
  });
  listener.startListen();
  radio.yl3ask.ft8yl.timer.UtcTimer.now = 538;
  android.os.Handler.delayed.run();
  Runnable nextSlot = android.os.Handler.delayed;
  preview.get().onGetDone(new float[]{9,0});
  waitFor(o.early);
  if(o.count!=0||Ft8DecodedMessage.first!=9)throw new AssertionError("preview used normal decode path");
  if(!Ft8DecodedMessage.early)throw new AssertionError("preview not marked early");
  long previewSlot=Ft8DecodedMessage.slot;
  complete.get().onGetDone(new float[]{8,1});
  waitFor(o.done);
  if(o.count!=1||Ft8DecodedMessage.first!=8)throw new AssertionError("final pass lost after preview");
  if(Ft8DecodedMessage.early||Ft8DecodedMessage.slot!=previewSlot)throw new AssertionError("final decode not matched to its preview's slot");
  radio.yl3ask.ft8yl.timer.UtcTimer.now = 15580;
  nextSlot.run();
  if (captures.get()!=2) throw new AssertionError("late wakeup skipped a slot");
  Runnable afterPause = android.os.Handler.delayed;
  radio.yl3ask.ft8yl.timer.UtcTimer.now = 60575;
  afterPause.run();
  if (captures.get()!=3) throw new AssertionError("did not catch up to the current slot");
  // Paused 1.5 s past the capture point: still captured, starting 1.5 s back in the history.
  Runnable frozen = android.os.Handler.delayed;
  radio.yl3ask.ft8yl.timer.UtcTimer.now = 77000;
  frozen.run();
  if (captures.get()!=4) throw new AssertionError("a frozen callback skipped the slot");
  if (Math.abs(starts.get() + 1500) > 20) throw new AssertionError("late capture start " + starts.get());
  o.done=new CountDownLatch(1);
  var original = AppContext.current;
  block(); listener.decodeFt8(0,new float[]{1}); waitFor(Ft8DecodedMessage.entered);
  if(tx.decodingSlot!=0)throw new AssertionError("a running decode was not announced");
  AppContext.current = new radio.yl3ask.ft8yl.settings.Settings();
  AppContext.current.myCallsign = "NEWCALL";
  unblock(); waitFor(o.done);
  if(o.received != original) throw new AssertionError("mixed settings within a slot");
  o.done = new CountDownLatch(1);
  block(); listener.decodeFt8(1,new float[]{1}); waitFor(Ft8DecodedMessage.entered); listener.decodeFt8(2,new float[]{2}); listener.decodeFt8(3,new float[]{3}); unblock(); waitFor(o.done); if(!\"ft8yl-dsp\".equals(Ft8DecodedMessage.thread))throw new AssertionError(\"wrong FT8 thread\");
  for(int n=0;n<100&&Ft8DecodedMessage.first!=3;n++)Thread.sleep(10); if(Ft8DecodedMessage.first!=3)throw new AssertionError(\"latest FT8 job lost\");
  Thread.sleep(100); int count=o.count; block(); listener.decodeFt8(4,new float[]{4}); waitFor(Ft8DecodedMessage.entered); writer.tune(14074000); unblock(); Thread.sleep(150); if(o.count!=count)throw new AssertionError(\"stale band published\");
  writer.tune(7074000); block(); listener.decodeFt8(5,new float[]{5}); waitFor(Ft8DecodedMessage.entered); writer.mode(false,true); unblock(); Thread.sleep(150); if(o.count!=count)throw new AssertionError(\"stale mode published\");
  writer.mode(false,false); block(); listener.decodeFt8(6,new float[]{6}); waitFor(Ft8DecodedMessage.entered); listener.restartTimer(); unblock(); Thread.sleep(150); if(o.count!=count)throw new AssertionError(\"stale timer published\");
  block(); listener.decodeFt8(7,new float[]{7}); waitFor(Ft8DecodedMessage.entered);
  writer.tune(14074000); writer.tune(7074000);
  unblock(); Thread.sleep(150); if(o.count!=count)throw new AssertionError("A-B-A dial published stale DSP");
  block(); listener.decodeFt8(8,new float[]{8}); waitFor(Ft8DecodedMessage.entered);
  writer.mode(false,true); writer.mode(false,false);
  unblock(); Thread.sleep(150); if(o.count!=count)throw new AssertionError("A-B-A mode published stale DSP");
  block(); listener.decodeFt8(9,new float[]{9}); waitFor(Ft8DecodedMessage.entered);
  writer.disconnect();
  unblock(); Thread.sleep(150); if(o.count!=count)throw new AssertionError("disconnect published stale DSP");
  // The transmitter waits for a decode only while one runs, also when its result is thrown away.
  if(tx.decodingSlot!=-1)throw new AssertionError("a dropped decode still holds the slot: "+tx.decodingSlot);
  if(!"MYCALL".equals(Ft8DecodedMessage.own)&&!"NEWCALL".equals(Ft8DecodedMessage.own))throw new AssertionError("own callsign not given to the decoder");
  for(boolean ft4 : new boolean[]{false, true}) checkDecode(listener, o, ft4, ft4 ? 1400 : 2300);
  count=o.count;
  block(); listener.decodeFt8(10,new float[]{10}); waitFor(Ft8DecodedMessage.entered);
  RadioState.Writer next=RadioState.openSession();
  RadioState active=RadioState.current();
  writer.tune(21074000); writer.close();
  if(!active.isCurrent() || !next.active())throw new AssertionError("retired writer changed state");
  unblock(); Thread.sleep(150); if(o.count!=count)throw new AssertionError("old session published DSP");
  listener.stopListen();
 }
} """,
}
with tempfile.TemporaryDirectory(prefix="ft8yl-listener-") as temp:
    temp = Path(temp)
    files = []
    for name, content in STUBS.items():
        path = temp / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
        files.append(str(path))
    base = ROOT / "ft8yl/app/src/main/java/radio/yl3ask/ft8yl"
    for source in (
        "RadioState.java", "spectrum/ReceiveSpectrum.java",
        "ft8listener/FT8SignalListener.java",
        "ft8listener/SlotCaptureGate.java",
        "ft8listener/OnFt8Listen.java",
        "wave/OnGetVoiceDataDone.java",
        "dsp/DspWorker.java",
    ):
        files.append(str(base / source))
    subprocess.run(
        [
            "javac",
            "-Xlint:all,-this-escape",
            "-Werror",
            "-d",
            str(temp / "classes"),
            *files,
        ],
        check=True,
    )
    subprocess.run(["java", "-cp", str(temp / "classes"), "ListenerTest"], check=True)
