#!/usr/bin/env python3
"""Exercise local rig ownership and PTT without Android or a radio."""

from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[3]
STUBS = {
    "android/util/Log.java": """package android.util; public class Log { public static int e(String a,String b,Throwable c){return 0;} public static int w(String a,String b,Throwable c){return 0;} }""",
    "radio/yl3ask/ft8yl/database/ControlMode.java": """package radio.yl3ask.ft8yl.database; public class ControlMode { public static final int CAT=0,DTR=1,RTS=2; }""",
    "radio/yl3ask/ft8yl/connector/BaseRigConnector.java": """package radio.yl3ask.ft8yl.connector; import radio.yl3ask.ft8yl.rigs.OnRigStateChanged; public class BaseRigConnector { boolean connected; OnRigStateChanged cb; public void fail(String error){cb.onRunError(error);} public void setOnRigStateChanged(OnRigStateChanged c){cb=c;} public boolean isConnected(){return connected;} public void connect(){connected=true;cb.onConnected();} public void disconnect(){connected=false;cb.onDisconnected();} }""",
    "radio/yl3ask/ft8yl/connector/HardwarePttLine.java": """package radio.yl3ask.ft8yl.connector; import java.io.*; public class HardwarePttLine implements Closeable { public static volatile boolean keyed; public void setKeyed(boolean b)throws IOException{keyed=b;} public void close()throws IOException{keyed=false;} }""",
    "radio/yl3ask/ft8yl/connector/CableConnector.java": """package radio.yl3ask.ft8yl.connector; import java.io.*; public class CableConnector extends BaseRigConnector { public HardwarePttLine acquireHardwarePtt()throws IOException{return new HardwarePttLine();} }""",
    "radio/yl3ask/ft8yl/rigs/BaseRig.java": """package radio.yl3ask.ft8yl.rigs; import radio.yl3ask.ft8yl.connector.BaseRigConnector; public class BaseRig { public boolean usesHamlib(){return false;}
        public radio.yl3ask.ft8yl.hamlib.HamlibRig hamlib() throws java.io.IOException{return null;}
        public boolean catSettled(){return true;}
        public void invalidatePreparedTransmit(){}
        public radio.yl3ask.ft8yl.radio.RadioController.Policy txPolicy(){return null;}
        public void setTxPolicy(radio.yl3ask.ft8yl.radio.RadioController.Policy policy){}
        public radio.yl3ask.ft8yl.radio.RadioController.Plan prepareForTransmit(long hz,float audio) throws java.io.IOException{return null;}
        private BaseRigConnector c; private int mode; private long hz; private boolean ptt; public void setCivAddress(int a){} public void setControlMode(int m){mode=m;} public int getControlMode(){return mode;} public void setOnRigStateChanged(OnRigStateChanged o){} public void attachExclusiveConnector(BaseRigConnector t){c=t;} public BaseRigConnector getConnector(){return c;} public void setFreq(long h){hz=h;} public long getFreq(){return hz;} public boolean isPttOn(){return ptt;} public void setPTT(boolean b){ptt=b;} public boolean isConnected(){return false;} public void setUsbModeToRig(){} public void setFreqToRig(){} public void onReceiveData(byte[] b){} public void readFreqFromRig(){} public String getName(){return "";} public void onDisconnecting(){} }""",
    "radio/yl3ask/ft8yl/rigs/BaseRigOperation.java": """package radio.yl3ask.ft8yl.rigs; public class BaseRigOperation { public static boolean checkIsWSPR2(long hz){return false;} }""",
    "radio/yl3ask/ft8yl/hamlib/HamlibRig.java": """package radio.yl3ask.ft8yl.hamlib; import java.io.*; import radio.yl3ask.ft8yl.radio.RadioController; public final class HamlibRig implements RadioController.Backend { public static volatile boolean keyed; public static long hz=7074000, tx=7075000; public static boolean split; public long getFrequency()throws IOException{return hz;} public void setFrequency(long h)throws IOException{hz=h;} public void setUsbMode(boolean d)throws IOException{} public static boolean failUnkey; public void setDirectPtt(boolean b)throws IOException{if(!b&&failUnkey)throw new IOException("no answer"); keyed=b;} private final RadioController controller=new RadioController(this); public RadioController controller(){return controller;} public RadioController.State read(boolean preparing){return new RadioController.State(1,2,hz,tx,split?RadioController.Split.ON:RadioController.Split.OFF);} public void writeTx(RadioController.State route,long h){tx=h;} public void restoreRoute(RadioController.State route){} }""",
    "radio/yl3ask/ft8yl/hamlib/ConnectorHamlibSession.java": """package radio.yl3ask.ft8yl.hamlib; import java.io.*; import java.util.concurrent.*; import radio.yl3ask.ft8yl.connector.BaseRigConnector; public class ConnectorHamlibSession implements Closeable { public interface Failure{void failed(IOException e);} public static volatile CountDownLatch gate; public static volatile int closes; public static volatile boolean failRig; private final HamlibRig r=new HamlibRig(); public static ConnectorHamlibSession open(BaseRigConnector c,int m,int a,Failure f)throws IOException{CountDownLatch g=gate;if(g!=null)try{g.await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}return new ConnectorHamlibSession();} public HamlibRig rig()throws IOException{if(failRig)throw new IOException("CAT gone");return r;} public void close()throws IOException{HamlibRig.keyed=false;closes++;} }""",
    "LocalRigTest.java": """import java.util.concurrent.*; import radio.yl3ask.ft8yl.connector.*; import radio.yl3ask.ft8yl.hamlib.*; import radio.yl3ask.ft8yl.rigs.*;
public class LocalRigTest {
 static class Observer implements OnRigStateChanged { volatile int connected,errors; public void onConnected(){connected++;} public void onDisconnected(){} public void onRunError(String s){errors++;} public void onPttChanged(boolean b){} public void onFreqChanged(long n){} }
 static void await(BooleanSupplier b)throws Exception {for(int i=0;i<100&&!b.get();i++)Thread.sleep(10);if(!b.get())throw new AssertionError("timeout");} interface BooleanSupplier {boolean get();}
 public static void main(String[] args)throws Exception {
  BaseRigConnector c=new BaseRigConnector(); Observer o=new Observer(); HamlibLocalRig r=new HamlibLocalRig(1,-1,"test",0,o,x->{},x->{}); r.attachTransport(c); c.connect(); await(r::isConnected);
  if(!r.usesHamlib() || r.hamlib()==null)throw new AssertionError("missing local backend");
  r.readFreqFromRig(); await(()->r.getFreq()==7074000);
  r.prepareForTransmit(7074000,1500); r.invalidatePreparedTransmit();
  try {r.setPTT(true);throw new AssertionError("invalidated plan keyed");} catch(IllegalStateException expected) {}
  r.prepareForTransmit(7074000,1500); HamlibRig.hz=14074000; try {r.setPTT(true);throw new AssertionError("keyed stale frequency");} catch(IllegalStateException expected) {} HamlibRig.hz=7074000; r.prepareForTransmit(7074000,1500); r.setPTT(true); if(!HamlibRig.keyed)throw new AssertionError("not keyed"); r.setPTT(false); HamlibRig.split=true; r.setTxPolicy(radio.yl3ask.ft8yl.radio.RadioController.Policy.CENTER_TONE); if(r.prepareForTransmit(7074000,500).txDialHz!=7073000)throw new AssertionError("wrong split dial"); r.setPTT(true); if(!HamlibRig.keyed||HamlibRig.tx!=7073000)throw new AssertionError("wrong split TX"); r.onDisconnecting(); if(HamlibRig.keyed||ConnectorHamlibSession.closes==0)throw new AssertionError("not released"); if(HamlibRig.tx!=7073000)throw new AssertionError("split TX dial rewritten after disconnect: "+HamlibRig.tx);
  BaseRigConnector c2=new BaseRigConnector(); Observer o2=new Observer(); ConnectorHamlibSession.gate=new CountDownLatch(1); HamlibLocalRig r2=new HamlibLocalRig(1,-1,"test",0,o2,x->{},x->{}); r2.attachTransport(c2); c2.connect(); Thread.sleep(30); c2.disconnect(); ConnectorHamlibSession.gate.countDown(); Thread.sleep(100); if(r2.isConnected()||o2.connected!=0)throw new AssertionError("stale open published"); r2.onDisconnecting();
  // A serial failure can be followed by the service disconnecting the same socket.
  BaseRigConnector serial=new BaseRigConnector(); Observer notices=new Observer();
  HamlibLocalRig local=new HamlibLocalRig(1,-1,"test",0,notices,x->{},x->{});
  local.attachTransport(serial);
  serial.fail("connection refused"); serial.disconnect();
  if(notices.errors!=1)throw new AssertionError("duplicate connect failure");
  serial.connect(); await(local::isConnected);
  serial.fail("reader failed"); serial.disconnect();
  if(notices.errors!=2)throw new AssertionError("duplicate loss or reconnect suppressed");
  local.onDisconnecting();
  // RTS unkey must not wait for, or depend on, the CAT session.
  BaseRigConnector c4=new BaseRigConnector(); Observer o4=new Observer(); HamlibLocalRig r4=new HamlibLocalRig(1,-1,"test",0,o4,x->{},x->{}); r4.attachTransport(c4); c4.connect(); await(r4::isConnected); HamlibRig.split=false; HamlibRig.hz=7074000; r4.setTxPolicy(radio.yl3ask.ft8yl.radio.RadioController.Policy.FIXED_DIAL);
  r4.prepareForTransmit(7074000,1500); r4.setPTT(true); HamlibRig.failUnkey=true; try{r4.setPTT(false);throw new AssertionError("failed release reported as done");}catch(IllegalStateException expected){} r4.prepareForTransmit(7074000,1500); try{r4.setPTT(true);throw new AssertionError("keyed again with the release unconfirmed");}catch(IllegalStateException expected){}
  HamlibRig.failUnkey=false; r4.setPTT(false); if(HamlibRig.keyed)throw new AssertionError("not released"); r4.prepareForTransmit(7074000,1500); r4.setPTT(true); if(!HamlibRig.keyed)throw new AssertionError("not keyed after a confirmed release"); r4.setPTT(false); r4.onDisconnecting();
  CableConnector c3=new CableConnector(); Observer o3=new Observer(); HamlibLocalRig r3=new HamlibLocalRig(1,-1,"test",radio.yl3ask.ft8yl.database.ControlMode.RTS,o3,x->{},x->{}); r3.attachTransport(c3); c3.connect(); await(r3::isConnected); HamlibRig.split=false; HamlibRig.hz=7074000; r3.setTxPolicy(radio.yl3ask.ft8yl.radio.RadioController.Policy.FIXED_DIAL);
  r3.prepareForTransmit(7074000,1500); r3.setPTT(true); if(!HardwarePttLine.keyed)throw new AssertionError("RTS not keyed");
  HamlibRig busy=r3.hamlib(); CountDownLatch held=new CountDownLatch(1), release=new CountDownLatch(1);
  Thread holder=new Thread(()->{synchronized(busy){held.countDown();try{release.await();}catch(InterruptedException e){}}}); holder.start(); held.await();
  Thread unkey=new Thread(()->{try{r3.setPTT(false);}catch(IllegalStateException ignored){}}); unkey.start(); await(()->!HardwarePttLine.keyed); release.countDown(); unkey.join(1000); holder.join(1000);
  r3.prepareForTransmit(7074000,1500); r3.setPTT(true); if(!HardwarePttLine.keyed)throw new AssertionError("RTS not re-keyed");
  ConnectorHamlibSession.failRig=true; try{r3.setPTT(false);}catch(IllegalStateException ignored){} if(HardwarePttLine.keyed||r3.isPttOn())throw new AssertionError("RTS stayed keyed without CAT"); ConnectorHamlibSession.failRig=false; r3.onDisconnecting();
 }
} """,
}

with tempfile.TemporaryDirectory(prefix="ft8yl-local-rig-") as temp:
    temp = Path(temp)
    files = []
    for name, content in STUBS.items():
        path = temp / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
        files.append(str(path))
    root = ROOT / "ft8yl/app/src/main/java/radio/yl3ask/ft8yl/rigs"
    files += [
        str(root / "HamlibRadio.java"),
        str(root / "HamlibLocalRig.java"),
        str(root / "OnRigStateChanged.java"),
        str(
            ROOT / "ft8yl/radio-core/src/main/java/radio/yl3ask/ft8yl/radio/RadioController.java"
        ),
    ]
    subprocess.run(
        ["javac", "-Xlint:all", "-Werror", "-d", str(temp / "classes"), *files],
        check=True,
    )
    subprocess.run(["java", "-cp", str(temp / "classes"), "LocalRigTest"], check=True)
