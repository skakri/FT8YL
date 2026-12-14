#!/usr/bin/env python3
"""Check that the Digibrig rig only permits keying between initial state and disconnect."""

from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
STUBS = {
    "android/util/Log.java": "package android.util; public class Log { public static int w(String t,String m,Throwable e){return 0;} }",
    "radio/yl3ask/ft8yl/GeneralVariables.java": "package radio.yl3ask.ft8yl; public class GeneralVariables { public static final Signal ft8TransmitSignal=new Signal(); public static class Signal { public boolean isTransmitAudioActive(){return false;} } }",
    "radio/yl3ask/ft8yl/rigs/BaseRig.java": "package radio.yl3ask.ft8yl.rigs; public class BaseRig { private radio.yl3ask.ft8yl.connector.BaseRigConnector c; private volatile long hz; public void setCivAddress(int x){} public radio.yl3ask.ft8yl.connector.BaseRigConnector getConnector(){return c;} public void setConnector(radio.yl3ask.ft8yl.connector.BaseRigConnector x){c=x;} public long getFreq(){return hz;} public void setFreq(long h){hz=h;} public boolean isPttOn(){return false;} public boolean isConnected(){return false;} public void setUsbModeToRig(){} public void setFreqToRig(){} public void onReceiveData(byte[] b){} public void readFreqFromRig(){} public String getName(){return \"\";} public void onDisconnecting(){} }",
    "radio/yl3ask/ft8yl/hamlib/HamlibRig.java": "package radio.yl3ask.ft8yl.hamlib; public class HamlibRig { public long getFrequency(){return 7074000;} }",
    "radio/yl3ask/ft8yl/connector/BaseRigConnector.java": "package radio.yl3ask.ft8yl.connector; public class BaseRigConnector { public boolean isConnected(){return true;} }",
    "radio/yl3ask/ft8yl/digibrig/DigibrigConnector.java": "package radio.yl3ask.ft8yl.digibrig; import radio.yl3ask.ft8yl.hamlib.HamlibRig; public class DigibrigConnector extends radio.yl3ask.ft8yl.connector.BaseRigConnector { private final HamlibRig rig=new HamlibRig(); public volatile int checks; public volatile boolean settled=true; public boolean receiveCatSettled(){checks++;return settled;} public HamlibRig hamlibRig()throws java.io.IOException{return rig;} }",
    "ModeTest.java": """import radio.yl3ask.ft8yl.digibrig.DigibrigConnector; import radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig;
public class ModeTest {
 static void expectRefused(HamlibDigibrigRig r,String when){ try { r.runIfModeReady(()->{}); } catch(java.io.IOException expected){ return; } throw new AssertionError("key allowed "+when); }
 public static void main(String[] args)throws Exception {
  HamlibDigibrigRig r=new HamlibDigibrigRig(0x70,"G90"); DigibrigConnector link=new DigibrigConnector(); r.setConnector(link);
  if(r.isModeReady())throw new AssertionError("ready before initial state"); expectRefused(r,"before initial state");
  r.readInitialState(); if(!r.isModeReady())throw new AssertionError("not ready after initial state");
  boolean[] ran={false}; r.runIfModeReady(()->ran[0]=true); if(!ran[0])throw new AssertionError("ready key did not run");
  for(int i=0;i<200&&r.getFreq()!=7074000;i++)Thread.sleep(10); if(r.getFreq()!=7074000)throw new AssertionError("initial poll missing");
  int checks;
  synchronized(link.hamlibRig()){
   r.setFreq(1); int before=link.checks; r.readFreqFromRig();
   for(int i=0;i<100&&link.checks==before;i++)Thread.sleep(5);
   if(link.checks==before)throw new AssertionError("poll did not reach lock");
   link.settled=false; checks=link.checks;
  }
  for(int i=0;i<100&&link.checks==checks;i++)Thread.sleep(5);
  if(link.checks==checks || r.getFreq()!=1)throw new AssertionError("poll ignored settling after waiting for rig");
  r.onDisconnecting(); if(r.isModeReady())throw new AssertionError("ready after disconnect"); expectRefused(r,"after disconnect");
  r.readInitialState(); if(r.isModeReady())throw new AssertionError("initial state revived a disconnected rig");
  System.out.println("Mode readiness gate passed");
 }
} """,
}
with tempfile.TemporaryDirectory(prefix="ft8yl-mode-test-") as temp:
    temp = Path(temp)
    files = []
    for name, content in STUBS.items():
        path = temp / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
        files.append(str(path))
    files.append(str(ROOT / "ft8yl/app/src/main/java/radio/yl3ask/ft8yl/rigs/HamlibDigibrigRig.java"))
    subprocess.run(["javac", "-Xlint:all", "-Werror", "-d", str(temp / "classes"), *files], check=True)
    subprocess.run(["java", "-cp", str(temp / "classes"), "ModeTest"], check=True, timeout=20)
