#!/usr/bin/env python3
"""Check that the Digibrig rig only permits keying between initial state and disconnect."""

from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
STUBS = {
    "android/util/Log.java": "package android.util; public class Log { public static int w(String t,String m,Throwable e){return 0;} }",
    "radio/yl3ask/ft8yl/ft8transmit/FT8TransmitSignal.java": "package radio.yl3ask.ft8yl.ft8transmit; public class FT8TransmitSignal { public boolean isTransmitAudioActive(){return false;} }",
    "radio/yl3ask/ft8yl/rigs/BaseRig.java": """package radio.yl3ask.ft8yl.rigs; public class BaseRig { public boolean usesHamlib(){return false;}
        public radio.yl3ask.ft8yl.hamlib.HamlibRig hamlib() throws java.io.IOException{return null;}
        public boolean catSettled(){return true;}
        public void invalidatePreparedTransmit(){}
        public radio.yl3ask.ft8yl.radio.RadioController.Policy txPolicy(){return null;}
        public void setTxPolicy(radio.yl3ask.ft8yl.radio.RadioController.Policy policy){}
        public radio.yl3ask.ft8yl.radio.RadioController.Plan prepareForTransmit(long hz,float audio) throws java.io.IOException{return null;}
        public DigibrigLink digibrig(){return null;} public void logCatTrace(){} private radio.yl3ask.ft8yl.connector.BaseRigConnector c; private volatile long hz; public void setCivAddress(int x){} public radio.yl3ask.ft8yl.connector.BaseRigConnector getConnector(){return c;} public void setConnector(radio.yl3ask.ft8yl.connector.BaseRigConnector x){c=x;} public long getFreq(){return hz;} public void setFreq(long h){hz=h;} public boolean isPttOn(){return false;} public boolean isConnected(){return false;} public void setUsbModeToRig(){} public void onReceiveData(byte[] b){} public void readFreqFromRig(){} public String getName(){return \"\";} public void onDisconnecting(){} }""",
    "radio/yl3ask/ft8yl/hamlib/HamlibRig.java": "package radio.yl3ask.ft8yl.hamlib; public class HamlibRig { public long getFrequency(){return 7074000;} }",
    "radio/yl3ask/ft8yl/connector/BaseRigConnector.java": "package radio.yl3ask.ft8yl.connector; public class BaseRigConnector { public boolean isConnected(){return true;} }",
    "radio/yl3ask/ft8yl/digibrig/DigibrigConnector.java": """package radio.yl3ask.ft8yl.digibrig; import radio.yl3ask.ft8yl.hamlib.HamlibRig; public class DigibrigConnector extends radio.yl3ask.ft8yl.connector.BaseRigConnector { private volatile HamlibRig rig=new HamlibRig();
        public void replace(){rig=new HamlibRig();}
        public void invalidatePreparedTransmit(){}
        public void logModeFailureCatTrace(){}
        public radio.yl3ask.ft8yl.radio.RadioController.Policy txPolicy(){return null;}
        public void setTxPolicy(radio.yl3ask.ft8yl.radio.RadioController.Policy policy){}
        public radio.yl3ask.ft8yl.radio.RadioController.Plan prepareHamlibTransmit(long hz,int audio){throw new AssertionError("prepared before ready");} public volatile int checks, lookups; public volatile boolean settled=true; public boolean receiveCatSettled(){checks++;return settled;} public HamlibRig hamlibRig()throws java.io.IOException{HamlibRig current=rig; lookups++; return current;} }""",
    "ModeTest.java": """import radio.yl3ask.ft8yl.digibrig.DigibrigConnector; import radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig;
public class ModeTest {
 static void expectRefused(HamlibDigibrigRig r,String when){ try { r.runIfModeReady(()->{}); } catch(java.io.IOException expected){ return; } throw new AssertionError("key allowed "+when); }
 public static void main(String[] args)throws Exception {
  HamlibDigibrigRig r=new HamlibDigibrigRig(0x70,"G90",radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal::new); DigibrigConnector link=new DigibrigConnector(); r.setConnector(link);
  if(!r.usesHamlib() || r.hamlib()!=link.hamlibRig())throw new AssertionError("wrong router backend");
  try { r.prepareForTransmit(7074000,1500); throw new AssertionError("unready plan"); } catch(java.io.IOException expected) {}
  if(r.isModeReady())throw new AssertionError("ready before initial state"); expectRefused(r,"before initial state");
  r.readInitialState(); if(!r.isModeReady())throw new AssertionError("not ready after initial state");
  boolean[] ran={false}; r.runIfModeReady(()->ran[0]=true); if(!ran[0])throw new AssertionError("ready key did not run");
  for(int i=0;i<200&&r.getFreq()!=7074000;i++)Thread.sleep(10); if(r.getFreq()!=7074000)throw new AssertionError("initial poll missing");
  int checks;
  synchronized(link.hamlibRig()){
   r.setFreq(1); int before=link.lookups; r.readFreqFromRig();
   for(int i=0;i<100&&link.lookups==before;i++)Thread.sleep(5);
   if(link.lookups==before)throw new AssertionError("poll did not reach lock");
   link.settled=false; checks=link.checks;
  }
  for(int i=0;i<100&&link.checks==checks;i++)Thread.sleep(5);
  if(link.checks==checks || r.getFreq()!=1)throw new AssertionError("poll ignored settling after waiting for rig");
  link.settled=true;
  synchronized(link.hamlibRig()){
   int before=link.lookups; r.readFreqFromRig();
   for(int i=0;i<100&&link.lookups==before;i++)Thread.sleep(5);
   if(link.lookups==before)throw new AssertionError("replacement poll did not reach lock");
   link.replace(); checks=link.checks;
  }
  for(int i=0;i<100&&link.checks==checks;i++)Thread.sleep(5);
  if(link.checks==checks || r.getFreq()!=1)throw new AssertionError("poll followed replacement");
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
    rigs = ROOT / "ft8yl/app/src/main/java/radio/yl3ask/ft8yl/rigs"
    files.extend(str(rigs / name) for name in ("HamlibRadio.java", "DigibrigLink.java", "HamlibDigibrigRig.java"))
    files.append(str(ROOT / "ft8yl/radio-core/src/main/java/radio/yl3ask/ft8yl/radio/RadioController.java"))
    subprocess.run(["javac", "-Xlint:all", "-Werror", "-d", str(temp / "classes"), *files], check=True)
    subprocess.run(["java", "-cp", str(temp / "classes"), "ModeTest"], check=True, timeout=20)
