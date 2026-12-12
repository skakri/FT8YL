#!/usr/bin/env python3
"""HamlibRig against a fake Hamlib: unreadable split TX VFO, and input flush after a router write."""

from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[3]
HAMLIB = ROOT / "hamlib-android/java/radio/yl3ask/ft8yl/hamlib"
FAKE_NATIVE = """package radio.yl3ask.ft8yl.hamlib; import java.io.*;
final class HamlibNative {
 static long hz=7074000; static boolean split=true, dropSplitOnWrite; static String mode="USB";
 static String[] listModels(){return new String[0];} static byte[] capturePttOff(long h)throws IOException{return new byte[0];}
 static void setDirectPtt(long h,boolean on)throws IOException{} static void pttReleasedExternally(long h){} static long openRig(int m,String e,int c,PrivateSerialBridge.SerialWriter w)throws IOException{return 1;}
 static void close(long h)throws IOException{} static void setUsbMode(long h,boolean d)throws IOException{}
 static long getFrequency(long h)throws IOException{return hz;} static void setFrequency(long h,long f)throws IOException{hz=f; if(dropSplitOnWrite)split=false;}
 static long getSplitInfo(long h,boolean r)throws IOException{return split?1:0;} // TX VFO field is 0: unreadable
 static String getMode(long h,boolean s)throws IOException{return mode;} static String[] receiveModes(long h)throws IOException{return new String[]{"USB","PKTUSB","LSB"};}
 static void setReceiveMode(long h,String m)throws IOException{mode=m; if(dropSplitOnWrite)split=false;}
 static String[] agcOptions(long h)throws IOException{return new String[0];} static double receiveLevel(long h,boolean g)throws IOException{return 0;}
 static boolean canSetReceiveLevel(long h,boolean g)throws IOException{return false;} static void setReceiveLevel(long h,boolean g,double v)throws IOException{}
 static long getVfo(long h)throws IOException{return 1;} static long[] listVfos(long h)throws IOException{return new long[]{1,2};} static String vfoName(long v){return "VFO";}
 static void selectVfo(long h,long v)throws IOException{} static int splitCapabilities(long h)throws IOException{return 1;}
 static void setSplit(long h,boolean e,long v)throws IOException{} static void enableSplit(long h,long v)throws IOException{split=true;}
 static int flushes; static void flushInput(long h){flushes++;}
 static long getSplitFrequency(long h)throws IOException{throw new IOException("unreadable");} static void setSplitFrequency(long h,long f)throws IOException{}
}"""
TEST = """import radio.yl3ask.ft8yl.hamlib.*; import java.io.IOException;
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
    subprocess.run(["java", "-cp", str(temp / "classes"), "SplitUnknownTest"], check=True)
