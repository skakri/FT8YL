#!/usr/bin/env python3
"""HamlibRig against a fake Hamlib: unreadable split TX VFO, and input flush after a router write."""

from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[3]
HAMLIB = ROOT / "hamlib-android/java/radio/yl3ask/ft8yl/hamlib"
FAKE_NATIVE = """package radio.yl3ask.ft8yl.hamlib; import java.io.*;
final class HamlibNative {
 static boolean single, keepSplit;
 static int splitWrites;
 static int selected=1, switches;
 static long[] dial={0,7074000,7074000};
 static boolean directFrequency(long h){return !single;}
 static boolean directOther; static boolean directOtherVfo(long h){return directOther;}
 static long otherFrequency(long h)throws IOException{return dial[3-selected];}
 static void setOtherFrequency(long h,long f)throws IOException{dial[3-selected]=f;}
 static String txMode; static String otherMode(long h)throws IOException{return txMode==null?mode:txMode;}
 static void setOtherMode(long h,String m)throws IOException{txMode=m;}
 static void setSplitMode(long h,String m)throws IOException{txMode=m;}
 static long hz=7074000; static boolean split=true, dropSplitOnWrite; static String mode="USB";
 static String[] listModels(){return new String[0];} static byte[] capturePttOff(long h)throws IOException{return new byte[0];}
 static void setDirectPtt(long h,boolean on)throws IOException{} static void pttReleasedExternally(long h){} static long openRig(int m,String e,int c,PrivateSerialBridge.SerialWriter w)throws IOException{return 1;}
 static void close(long h)throws IOException{} static void setUsbMode(long h,boolean d)throws IOException{}
 static long getFrequency(long h)throws IOException{return single?dial[selected]:hz;} static void setFrequency(long h,long f)throws IOException{if(single) dial[selected]=f; else hz=f; if(dropSplitOnWrite)split=false;}
 static long getSplitInfo(long h,boolean r)throws IOException{return split?(single?((3-selected)*2+1):1):0;} // TX VFO field is 0: unreadable
 static String getMode(long h,boolean s)throws IOException{return mode;} static String[] receiveModes(long h)throws IOException{return new String[]{"USB","PKTUSB","LSB"};}
 static void setReceiveMode(long h,String m)throws IOException{mode=m; if(dropSplitOnWrite)split=false;}
 static String[] agcOptions(long h)throws IOException{return new String[0];} static double receiveLevel(long h,boolean g)throws IOException{return 0;}
 static boolean canSetReceiveLevel(long h,boolean g)throws IOException{return false;} static void setReceiveLevel(long h,boolean g,double v)throws IOException{}
 static long getVfo(long h)throws IOException{return single?0:1;} static long[] listVfos(long h)throws IOException{return new long[]{1,2};} static String vfoName(long v){return "VFO";}
 static void selectVfo(long h,long v)throws IOException{selected=(int)v;switches++;if(!keepSplit)split=false;} static int splitCapabilities(long h)throws IOException{return single?3:1;}
 static void setSplit(long h,boolean e,long v)throws IOException{splitWrites++;split=e;} static void enableSplit(long h,long v)throws IOException{split=true;}
 static int flushes; static void flushInput(long h){flushes++;}
 static long getSplitFrequency(long h)throws IOException{throw new IOException("unreadable");} static void setSplitFrequency(long h,long f)throws IOException{}
}"""
TEST = """package radio.yl3ask.ft8yl.hamlib;
import radio.yl3ask.ft8yl.radio.RadioController.Policy; import java.io.IOException;
public class SplitUnknownTest {
 static void check(boolean b,String why)throws IOException{if(!b)throw new AssertionError(why);}
 public static void main(String[] a)throws Exception{
  HamlibRig rig=new HamlibRig(1,"/dev/fake",-1);
  rig.tuneReceive(14074000); check(rig.getFrequency()==14074000,"band change with unreadable TX VFO");
  rig.setReceiveMode("PKTUSB"); check("PKTUSB".equals(rig.receiveModes()[1]),"mode change with unreadable TX VFO");
  Class<?> n=Class.forName("radio.yl3ask.ft8yl.hamlib.HamlibNative"); java.lang.reflect.Field drop=n.getDeclaredField("dropSplitOnWrite"); drop.setAccessible(true); drop.setBoolean(null,true);
  try{rig.tuneReceive(7074000);throw new AssertionError("dropped split not reported");}catch(IOException expected){check(expected.getMessage().contains("split"),expected.getMessage());}
  java.lang.reflect.Field flushes=n.getDeclaredField("flushes"); flushes.setAccessible(true); drop.setBoolean(null,false);
  rig.getFrequency(); check(flushes.getInt(null)==0,"flushed without a router write");
  rig.discardInputBeforeNextCommand(); rig.getFrequency(); rig.getFrequency();
  check(flushes.getInt(null)==1,"router write must flush exactly once before the next command");
  HamlibNative.single=true;
  HamlibNative.split=true;
  try {rig.controller().prepare(7074000,700,Policy.CENTER_TONE);throw new AssertionError("unselected VFO");}
  catch(IOException expected){check(expected.getMessage().contains("Select"),expected.getMessage());}
  for(int rx:new int[]{1,2}) {
   int tx=3-rx;
   HamlibNative.dial[1]=HamlibNative.dial[2]=7074000;
   rig.selectVfo(rx);
   rig.setSplit(true,tx);
   var state=rig.read(false);
   check(state.rxVfo==rx && state.txVfo==tx,"equal dials must keep selected route");
   int count=HamlibNative.switches;
   for(int i=0;i<20;i++) check(rig.readActivePanel().txHz==7074000,"panel cache");
   var warm=rig.controller().prepare(7074000,1700,Policy.CENTER_TONE);
   check(HamlibNative.switches==count,"polling and warm pre-stage should not switch VFOs");
   var plan=rig.controller().prepare(7074000,700,Policy.CENTER_TONE);
   check(HamlibNative.switches==count+2 && HamlibNative.selected==rx && HamlibNative.split,"one visit sets the new TX dial while receiving");
   check(HamlibNative.dial[rx]==7074000 && HamlibNative.dial[tx]==7073000,"only TX dial changed");
   try(var attempt=rig.controller().begin(plan)){
    check(HamlibNative.switches==count+2,"keying trusts the dial from our own visit");
   }
   check(HamlibNative.switches==count+2 && HamlibNative.dial[tx]==7073000 && HamlibNative.selected==rx,"no restore visit");
   var trusted=rig.controller().prepare(7074000,2700,Policy.CENTER_TONE);
   HamlibNative.dial[tx]++;
   count=HamlibNative.switches;
   rig.controller().begin(trusted).close();
   check(HamlibNative.switches==count && HamlibNative.dial[tx]==7075001 && HamlibNative.selected==rx,
       "keying trusts our last visit, so a front-panel TX change goes unseen and unwritten");
   rig.setSplit(false,rx);
   count=HamlibNative.switches;
   rig.controller().transmit(rig.controller().prepare(7074000,700,Policy.FAKE_IT),
       () -> check(HamlibNative.dial[rx]==7073000 && HamlibNative.dial[tx]==7075001,"Fake It active dial"));
   check(HamlibNative.switches==count && HamlibNative.dial[rx]==7074000,"Fake It zero switches");
  }
  HamlibNative.dial[1]=HamlibNative.dial[2]=7074000;
  // The G90 reads and writes the other VFO directly: nothing switches VFOs, and keying reads the real TX dial.
  HamlibNative.directOther=true;
  HamlibRig direct=new HamlibRig(1,"/dev/fake",-1);
  direct.selectVfo(1);
  direct.setSplit(true,2);
  int before=HamlibNative.switches;
  var directPlan=direct.controller().prepare(7074000,700,Policy.CENTER_TONE);
  check(HamlibNative.dial[2]==7073000 && HamlibNative.dial[1]==7074000,"direct write of the TX dial");
  HamlibNative.dial[2]++;
  try {direct.controller().begin(directPlan);throw new AssertionError("keyed over a front-panel TX change");}
  catch(IOException expected){check(HamlibNative.dial[2]==7073001,"preserve a front-panel TX change");}
  HamlibNative.dial[2]--;
  direct.controller().begin(direct.controller().prepare(7074000,700,Policy.CENTER_TONE)).close();
  check(HamlibNative.switches==before && HamlibNative.selected==1 && HamlibNative.split,"no VFO switches with direct access");
  // Settings changed on the radio come back: TX VFO mode, then an A/B press that also dropped split.
  direct.takeAdjusted();
  HamlibNative.txMode="LSB";
  direct.matchTxMode();
  check(HamlibNative.mode.equals(HamlibNative.otherMode(1)) && direct.takeAdjusted(),"TX VFO mode matched to RX");
  direct.matchTxMode();
  check(!direct.takeAdjusted(),"a matching TX mode is not written again");
  HamlibNative.selected=2;
  HamlibNative.split=false;
  direct.forgetSelectedVfo();
  direct.configureRoute(1,2);
  check(HamlibNative.selected==1 && HamlibNative.split && direct.takeAdjusted(),"saved route reapplied after an A/B press");
  HamlibNative.txMode=null;
  HamlibNative.directOther=false;
  HamlibNative.dial[1]=HamlibNative.dial[2]=7074000;
  HamlibNative.keepSplit=true;
  HamlibNative.split=false;
  HamlibNative.selected=2;
  HamlibRig connected=new HamlibRig(1,"/dev/fake",-1);
  int writes=HamlibNative.splitWrites;
  connected.configureRoute(1,2);
  check(HamlibNative.selected==1 && HamlibNative.split,"apply saved split on reconnect");
  connected.configureRoute(1,2);
  connected.read(false);
  var centered=connected.controller().prepare(7074000,700,Policy.CENTER_TONE);
  connected.controller().transmit(centered, () -> check(HamlibNative.split,"split retained"));
  check(HamlibNative.splitWrites==writes+1,"no split writes during validation or keying");
  HamlibNative.split=false;
  try {connected.controller().prepare(7074000,700,Policy.CENTER_TONE);throw new AssertionError("silent fallback to simplex");}
  catch(IOException expected){check(!HamlibNative.split,"no automatic split change in prepare");}
  connected.configureRoute(2,1);
  check(HamlibNative.selected==2 && HamlibNative.split,"reverse pair confirmed");
  connected.configureRoute(2,0);
  check(!HamlibNative.split,"explicit simplex");
  System.out.println("HamlibRig fake tests passed");
 }
}"""

with tempfile.TemporaryDirectory(prefix="ft8yl-split-") as temp:
    temp = Path(temp)
    (temp / "radio/yl3ask/ft8yl/hamlib").mkdir(parents=True)
    (temp / "radio/yl3ask/ft8yl/hamlib/HamlibNative.java").write_text(FAKE_NATIVE)
    (temp / "SplitUnknownTest.java").write_text(TEST)
    (temp / "radio/yl3ask/ft8yl/hamlib/PrivateSerialBridge.java").write_text(
        "package radio.yl3ask.ft8yl.hamlib; public final class PrivateSerialBridge {"
        " public interface SerialWriter { void write(byte[] data) throws java.io.IOException; } }")
    sources = [temp / "radio/yl3ask/ft8yl/hamlib/HamlibNative.java", temp / "SplitUnknownTest.java",
               ROOT / "ft8yl/radio-core/src/main/java/radio/yl3ask/ft8yl/radio/RadioController.java"]
    sources += [temp / "radio/yl3ask/ft8yl/hamlib/PrivateSerialBridge.java",
                HAMLIB / "HamlibRig.java", HAMLIB / "DirectCatPtt.java"]
    subprocess.run(["javac", "-d", str(temp / "classes"), *map(str, sources)], check=True)
    subprocess.run(["java", "-cp", str(temp / "classes"), "radio.yl3ask.ft8yl.hamlib.SplitUnknownTest"], check=True)
