"""Exercise the actual spectrum worker with controlled Android clocks and audio."""
from pathlib import Path
import tempfile
import subprocess

src = Path(__file__).resolve().parents[2] / "ft8yl/app/src/main/java/radio/yl3ask/ft8yl"
package = "radio.yl3ask.ft8yl"
stubs = {
    "android.os.SystemClock": """public static volatile long now=10000;
        public static long elapsedRealtime(){return now;}""",
    "androidx.lifecycle.LiveData": "",
    "androidx.lifecycle.MutableLiveData": "public void postValue(T value){}",
    "FT8Common": "public static final int SAMPLE_RATE=12000, FT4_SLOT_TIME_MILLISECOND=7500, FT8_SLOT_TIME_MILLISECOND=15000;",
    "GeneralVariables": """public static volatile boolean isFT4,phoneMode;
        public static long band; public static volatile radio.yl3ask.ft8yl.spectrum.ReceiveSpectrum receiveSpectrum =
            radio.yl3ask.ft8yl.spectrum.ReceiveSpectrum.UPPER;
        public static final java.util.concurrent.atomic.AtomicLong receiveContext=new java.util.concurrent.atomic.AtomicLong();
        public static final radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal ft8TransmitSignal=new radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal();""",
    "ft8transmit.FT8TransmitSignal": "public volatile boolean tx; public boolean isTransmitAudioActive(){return tx;}",
    "timer.UtcTimer": "public static long getSystemTime(){return android.os.SystemClock.now;}",
    "Ft8Message": "public int band,signalFormat; public long getSlotStartUtc(){return 0;}",
    "Ft8DecodedMessage": """public static volatile int calls;
        public static float getFFTDataInt(float[] audio,int[] bins,float noise){calls++;
            float center=audio[(audio.length/480)*240+120];
            if(center!=0) {
                for(int i=120;i<audio.length;i+=240)
                    if(audio[i]!=0 && audio[i]!=center) throw new AssertionError("mixed dials");
                bins[audio.length==1200?5:8]=(int)center;
            }
            bins[0]=100;
            return 0;}""",
    "wave.HamRecorder": """public static class VoiceDataMonitor {}
        public OnGetVoiceDataDone listener;
        public boolean isRunning(){return true;}
        public VoiceDataMonitor getVoiceData(int ms,boolean once,OnGetVoiceDataDone cb){listener=cb;return null;}
        public void deleteVoiceDataMonitor(VoiceDataMonitor m){}""",
}
with tempfile.TemporaryDirectory() as tmp:
    files = [src / "spectrum/ReceiveSpectrum.java", src / "spectrum/SpectrumListener.java", src / "wave/OnGetVoiceDataDone.java"]
    for name, body in stubs.items():
        full = name if name.startswith("android") else package + "." + name
        namespace, cls = full.rsplit(".", 1)
        file = Path(tmp) / (cls + ".java")
        if cls.endswith("LiveData"):
            cls += "<T>"
            if cls.startswith("Mutable"):
                cls += " extends LiveData<T>"
        file.write_text(f"package {namespace}; public class {cls} {{ {body} }}")
        files.append(file)
    test = Path(tmp) / "Timing.java"
    test.write_text("""import radio.yl3ask.ft8yl.*;
import radio.yl3ask.ft8yl.spectrum.SpectrumListener;
import radio.yl3ask.ft8yl.spectrum.ReceiveSpectrum;
import radio.yl3ask.ft8yl.wave.HamRecorder;
import android.os.SystemClock;
class Timing {
    static void await(SpectrumListener listener, int rows) throws Exception {
        for(int i=0;i<200 && listener.framesAfter(0).size()<rows;i++) Thread.sleep(5);
        assert listener.framesAfter(0).size()==rows : "expected "+rows+" got "+listener.framesAfter(0).size();
    }
    public static void main(String[] args) throws Exception {
        assert ReceiveSpectrum.fromMode("PKTUSB").sideband==1;
        assert ReceiveSpectrum.fromMode("PKTLSB").sideband==-1;
        assert ReceiveSpectrum.fromMode("CW").sideband==0;
        assert ReceiveSpectrum.fromMode("CWR").sideband==0;
        assert ReceiveSpectrum.fromMode("").sideband==0;
        for(String mode : new String[]{"AM","FM","FMN","WFM"}) {
            ReceiveSpectrum broadcast=ReceiveSpectrum.fromMode(mode);
            assert broadcast.sideband==0 && broadcast.spanHz(true)==5000;
            assert broadcast.spanHz(false)==3000;
        }
        GeneralVariables.phoneMode=true;
        HamRecorder phone=new HamRecorder();
        SpectrumListener display=new SpectrumListener(phone,()->true);
        try {
            long previous=0;
            for(String name : new String[]{"USB","AM","LSB","CW","FM"}) {
                ReceiveSpectrum mode=ReceiveSpectrum.fromMode(name);
                GeneralVariables.receiveSpectrum=mode;
                GeneralVariables.receiveContext.incrementAndGet();
                int duration=mode==ReceiveSpectrum.BROADCAST?80:100;
                for(int k=0;k<duration/20;k++) {
                    SystemClock.now+=20;
                    phone.listener.onGetDone(new float[240]);
                }
                for(int k=0;k<200 && display.framesAfter(previous).isEmpty();k++) Thread.sleep(5);
                var rows=display.framesAfter(0);
                assert rows.size()==1 : "previous axis retained";
                var frame=rows.get(0);
                assert frame.number>previous && frame.slotDuration==0;
                assert frame.utc==SystemClock.now-duration/2;
                assert frame.spanHz==mode.spanHz(true) && frame.receiveSideband==mode.sideband;
                previous=frame.number;
            }
        } finally { display.close(); }
        GeneralVariables.phoneMode=false;
        GeneralVariables.receiveSpectrum=ReceiveSpectrum.UPPER;
        for(boolean ft4 : new boolean[]{false,true}) {
            GeneralVariables.isFT4=ft4;
            GeneralVariables.ft8TransmitSignal.tx=false;
            Ft8DecodedMessage.calls=0;
            HamRecorder recorder=new HamRecorder();
            SpectrumListener listener=new SpectrumListener(recorder,()->true);
            try {
                float[] chunk=new float[240]; chunk[0]=1;
                long start=SystemClock.now;
                for(int i=(ft4?5:16)+8-1;i>=0;i--) recorder.listener.onGetDone(chunk,i*240);
                await(listener,9);
                assert Ft8DecodedMessage.calls==(ft4?9:5);
                long center=start-(ft4?50:160);
                int i=0;
                for(var row:listener.framesAfter(0)) {
                    assert row.utc==center-160+20*i++;
                    assert row.bins[0]==100;
                }
                GeneralVariables.ft8TransmitSignal.tx=true;
                SystemClock.now+=35000; // longer than the entire visible history
                Thread.sleep(120); // allow at least two silence timer ticks without recorder callbacks
                await(listener,9);
                assert !listener.hasRecentFrame();
                assert listener.framesAfter(9).isEmpty() : "scrolled during TX";
                GeneralVariables.ft8TransmitSignal.tx=false;
                // The first complete hop after TX must update without waiting
                // for the full FFT window. No pre-TX audio may survive.
                SystemClock.now+=20;
                recorder.listener.onGetDone(new float[240]);
                await(listener,10);
                assert listener.framesAfter(9).get(0).utc == center+35020 : "TX changed UTC";
                assert listener.framesAfter(9).get(0).bins[0]==0;
                for(int k=0;k<2;k++) {
                    SystemClock.now+=20;
                    recorder.listener.onGetDone(chunk);
                }
                await(listener,12);
                assert listener.hasRecentFrame();
                assert listener.framesAfter(11).get(0).bins[0]==100;
                assert Ft8DecodedMessage.calls==(ft4?11:6);
                // Simulate 160 ms of scheduler jitter followed by a burst of
                // individual callbacks. All samples are present.
                SystemClock.now+=160;
                for(int k=0;k<8;k++) recorder.listener.onGetDone(chunk);
                await(listener,20);
                for(var row:listener.framesAfter(12)) assert row.bins[0]==100 : "false gap during catch-up";
                // TX may also continue delivering callbacks. The very first
                // non-silent RX hop must publish without waiting for a full window.
                GeneralVariables.ft8TransmitSignal.tx=true;
                SystemClock.now+=20;
                recorder.listener.onGetDone(chunk);
                Thread.sleep(100);
                await(listener,20);
                GeneralVariables.ft8TransmitSignal.tx=false;
                SystemClock.now+=20;
                recorder.listener.onGetDone(chunk);
                await(listener,21);
                assert listener.framesAfter(20).get(0).bins[0]==100 : "first RX hop lost";
                SystemClock.now+=600;
                for(int k=0;k<200 && listener.framesAfter(21).isEmpty();k++) Thread.sleep(5);
                assert !listener.framesAfter(21).isEmpty();
                for(var row:listener.framesAfter(21)) assert row.bins[0]==0 : "real gap hidden";
            } finally { listener.close(); }
            // Retune every 100 ms, faster than the FT8 window. Tag each
            // capture so a blended or mislabelled row cannot pass.
            recorder=new HamRecorder();
            listener=new SpectrumListener(recorder,()->true);
            try {
                int hops=ft4?5:16;
                long start=SystemClock.now;
                for(int k=0;k<hops+40;k++) {
                    int tag=1+k/5;
                    GeneralVariables.band=7074000+tag;
                    float[] audio=new float[240];
                    java.util.Arrays.fill(audio,tag);
                    SystemClock.now+=20;
                    recorder.listener.onGetDone(audio);
                    if(k>=hops-1 && (ft4 || (k-hops+1)%2==0)) await(listener,k-hops+2);
                }
                var frames=listener.framesAfter(0);
                assert frames.size()==41;
                for(var row:frames) {
                    assert row.bins[0]==100 : "blank while tuning";
                    assert row.receiveDialHz==7074000+row.bins[8] : "wrong capture dial";
                    long time=row.utc-start;
                    // An FT8 transform supplies two adjacent display rows.
                    long tag=1+(time+(!ft4 && row.number%2==0?20:0))/100;
                    assert row.bins[8]==tag : "misaligned center hop";
                }
                GeneralVariables.receiveContext.incrementAndGet();
                SystemClock.now+=20;
                recorder.listener.onGetDone(new float[240]);
                assert listener.framesAfter(41).isEmpty();
            } finally { listener.close(); }
        }
    }
}""")
    subprocess.run(["javac", "-sourcepath", "", "-d", tmp, *files, test], check=True)
    subprocess.run(["java", "-ea", "-cp", tmp, "Timing"], check=True)
