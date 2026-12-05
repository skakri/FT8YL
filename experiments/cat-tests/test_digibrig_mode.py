#!/usr/bin/env python3
"""Check that radio-mode setup gates Digibrig transmit readiness."""

from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
STUBS = {
    "android/util/Log.java": "package android.util; public class Log { public static int e(String t,String m,Throwable e){return 0;} public static int w(String t,String m,Throwable e){return 0;} }",
    "radio/yl3ask/ft8yl/GeneralVariables.java": "package radio.yl3ask.ft8yl; public class GeneralVariables { public static final Signal ft8TransmitSignal=new Signal(); public static float getBaseFrequency(){return 1500;} public static class Signal { public volatile boolean active=true; public void setActivated(boolean b){active=b;} public void prestageDigibrig(){} public boolean isTransmitAudioActive(){return false;} } }",
    "radio/yl3ask/ft8yl/rigs/OnRigStateChanged.java": "package radio.yl3ask.ft8yl.rigs; public interface OnRigStateChanged { void onRunError(String message); }",
    "radio/yl3ask/ft8yl/rigs/BaseRig.java": 'package radio.yl3ask.ft8yl.rigs; import radio.yl3ask.ft8yl.digibrig.DigibrigConnector; public class BaseRig { private radio.yl3ask.ft8yl.connector.BaseRigConnector c; private long hz; public final java.util.List<Long> frequencyHistory=java.util.Collections.synchronizedList(new java.util.ArrayList<>()); private OnRigStateChanged o; public void setCivAddress(int x){} public radio.yl3ask.ft8yl.connector.BaseRigConnector getConnector(){return c;} public void setConnector(DigibrigConnector x){c=x;} public OnRigStateChanged getOnRigStateChanged(){return o;} public void setOnRigStateChanged(OnRigStateChanged x){o=x;} public long getFreq(){return hz;} public void setFreq(long h){hz=h;frequencyHistory.add(h);} public boolean isPttOn(){return false;} public boolean isConnected(){return false;} public void setUsbModeToRig(){} public void setFreqToRig(){} public void onReceiveData(byte[] b){} public void readFreqFromRig(){} public String getName(){return "";} public void onDisconnecting(){} }',
    "radio/yl3ask/ft8yl/hamlib/HamlibRig.java": """package radio.yl3ask.ft8yl.hamlib;
import java.io.*; import java.util.concurrent.*; import java.util.concurrent.atomic.*;
public class HamlibRig {
 public volatile boolean fail, digital, blockFirst, blockSecond, failFirst, failSecond, blockFrequency, split, failFrequency, shiftFrequencyOnce;
 public volatile long frequency=7074000;
 public final CountDownLatch frequencyEntered=new CountDownLatch(1), frequencyRelease=new CountDownLatch(1);
 public final AtomicInteger calls=new AtomicInteger();
 public final CountDownLatch firstEntered=new CountDownLatch(1), firstRelease=new CountDownLatch(1), secondEntered=new CountDownLatch(1), secondRelease=new CountDownLatch(1);
 private void waitUninterruptibly(CountDownLatch latch) { boolean interrupted=false; for(;;) { try { latch.await(); break; } catch(InterruptedException e) { interrupted=true; } } if(interrupted) Thread.currentThread().interrupt(); }
 public void setUsbMode(boolean d)throws IOException { digital=d; int n=calls.incrementAndGet();
  if(n==1){firstEntered.countDown(); if(blockFirst)waitUninterruptibly(firstRelease);}
  if(n==2){secondEntered.countDown(); if(blockSecond)waitUninterruptibly(secondRelease);}
  if(fail || (n==1 && failFirst) || (n==2 && failSecond))throw new IOException("mode failed");
  if(shiftFrequencyOnce){frequency++;shiftFrequencyOnce=false;} }
 public long getFrequency()throws IOException{return frequency;} public boolean getSplit()throws IOException{return split;}
 public void selectA()throws IOException{split=false;} public void setFrequency(long h)throws IOException{frequencyEntered.countDown(); if(blockFrequency){blockFrequency=false;waitUninterruptibly(frequencyRelease);} if(failFrequency)throw new IOException("frequency failed"); frequency=h;} public void enableSplit()throws IOException{split=true;}
} """,
    "radio/yl3ask/ft8yl/hamlib/SplitController.java": "package radio.yl3ask.ft8yl.hamlib; import java.io.*; public class SplitController { public SplitController(HamlibRig r){} public long prepare(long h,int a)throws IOException{return h;} }",
    "radio/yl3ask/ft8yl/connector/BaseRigConnector.java": "package radio.yl3ask.ft8yl.connector; public class BaseRigConnector { public boolean isConnected(){return true;} }",
    "radio/yl3ask/ft8yl/digibrig/DigibrigConnector.java": "package radio.yl3ask.ft8yl.digibrig; import java.io.*; import radio.yl3ask.ft8yl.hamlib.HamlibRig; public class DigibrigConnector extends radio.yl3ask.ft8yl.connector.BaseRigConnector { public final HamlibRig rig=new HamlibRig(); public final java.util.concurrent.atomic.AtomicInteger invalidations=new java.util.concurrent.atomic.AtomicInteger(); public boolean isConnected(){return true;} public void invalidatePreparedTransmit(){invalidations.incrementAndGet();} public void logModeFailureCatTrace(){} public HamlibRig hamlibRig()throws IOException{return rig;} }",
    "ModeTest.java": """import radio.yl3ask.ft8yl.GeneralVariables; import radio.yl3ask.ft8yl.digibrig.DigibrigConnector; import radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig;
import java.util.concurrent.TimeUnit; import java.util.concurrent.atomic.AtomicInteger;
public class ModeTest {
 static void waitFor(java.util.function.BooleanSupplier condition) throws Exception { for(int i=0;i<200&&!condition.getAsBoolean();i++)Thread.sleep(10); if(!condition.getAsBoolean())throw new AssertionError("timeout"); }
 static void await(java.util.concurrent.CountDownLatch latch)throws Exception{if(!latch.await(2,TimeUnit.SECONDS))throw new AssertionError("timeout");}
 static HamlibDigibrigRig make(DigibrigConnector c) { HamlibDigibrigRig r=new HamlibDigibrigRig(0x70,true,"G90");r.setConnector(c); return r; }
 public static void main(String[] args)throws Exception {
  DigibrigConnector c=new DigibrigConnector(); HamlibDigibrigRig r=make(c);
  if(r.isModeReady())throw new AssertionError("ready before mode");
  r.setUsbModeToRig(); waitFor(r::isModeReady); if(!c.rig.digital)throw new AssertionError("digital mode missing");
  c.rig.fail=true; r.setUsbModeToRig(); waitFor(()->!GeneralVariables.ft8TransmitSignal.active);
  if(r.isModeReady())throw new AssertionError("failed mode ready"); r.onDisconnecting();

  GeneralVariables.ft8TransmitSignal.active=true; DigibrigConnector c2=new DigibrigConnector(); c2.rig.blockFirst=true; c2.rig.blockSecond=true; c2.rig.failSecond=true;
  HamlibDigibrigRig r2=make(c2); AtomicInteger errors=new AtomicInteger(); r2.setOnRigStateChanged(m->errors.incrementAndGet());
  r2.setUsbModeToRig(); await(c2.rig.firstEntered); r2.setUsbModeToRig(); c2.rig.firstRelease.countDown(); await(c2.rig.secondEntered);
  if(r2.isModeReady())throw new AssertionError("stale success made newer request ready");
  c2.rig.secondRelease.countDown(); waitFor(()->errors.get()==1);
  if(r2.isModeReady()||GeneralVariables.ft8TransmitSignal.active)throw new AssertionError("latest failure did not block transmit"); r2.onDisconnecting();

  GeneralVariables.ft8TransmitSignal.active=true; DigibrigConnector c3=new DigibrigConnector(); c3.rig.blockFirst=true; c3.rig.failFirst=true;
  HamlibDigibrigRig r3=make(c3); AtomicInteger staleErrors=new AtomicInteger(); r3.setOnRigStateChanged(m->staleErrors.incrementAndGet());
  r3.setUsbModeToRig(); await(c3.rig.firstEntered); r3.setUsbModeToRig(); c3.rig.firstRelease.countDown(); waitFor(r3::isModeReady);
  if(staleErrors.get()!=0||!GeneralVariables.ft8TransmitSignal.active)throw new AssertionError("stale failure affected newer request"); r3.onDisconnecting();

  DigibrigConnector c4=new DigibrigConnector(); c4.rig.blockFirst=true; HamlibDigibrigRig r4=make(c4); r4.setUsbModeToRig(); await(c4.rig.firstEntered);
  r4.onDisconnecting(); c4.rig.firstRelease.countDown(); Thread.sleep(100); if(r4.isModeReady())throw new AssertionError("ready after disconnect");
  r4.setUsbModeToRig(); if(r4.isModeReady())throw new AssertionError("request after disconnect");
  GeneralVariables.ft8TransmitSignal.active=true; DigibrigConnector c5=new DigibrigConnector(); c5.rig.blockFirst=true;
  HamlibDigibrigRig r5=make(c5); r5.setUsbModeToRig(); await(c5.rig.firstEntered); r5.configureBand(7100000);
  c5.rig.firstRelease.countDown(); waitFor(r5::isModeReady);
  if(r5.getFreq()!=7100000||c5.rig.calls.get()!=2)throw new AssertionError("band configuration did not supersede mode"); r5.onDisconnecting();

  DigibrigConnector c6=new DigibrigConnector(); c6.rig.blockFrequency=true; HamlibDigibrigRig r6=make(c6);
  r6.configureBand(7100000); await(c6.rig.frequencyEntered); r6.configureBand(7200000); r6.configureBand(7200000);
  if(r6.isModeReady())throw new AssertionError("ready while band pending"); c6.rig.frequencyRelease.countDown(); waitFor(r6::isModeReady);
  if(r6.getFreq()!=7200000||r6.frequencyHistory.contains(7100000L)||c6.rig.calls.get()!=2)throw new AssertionError("obsolete band published or duplicate setup"); r6.onDisconnecting();

  GeneralVariables.ft8TransmitSignal.active=true; DigibrigConnector c7=new DigibrigConnector(); c7.rig.failFirst=true;
  HamlibDigibrigRig r7=make(c7); r7.configureBand(7100000); waitFor(()->!GeneralVariables.ft8TransmitSignal.active);
  if(r7.isModeReady()||r7.getFreq()!=0)throw new AssertionError("failed configuration published"); r7.onDisconnecting();

  DigibrigConnector c8=new DigibrigConnector(); c8.rig.blockFrequency=true; HamlibDigibrigRig r8=make(c8);
  r8.configureBand(7100000); await(c8.rig.frequencyEntered); r8.onDisconnecting(); c8.rig.frequencyRelease.countDown(); Thread.sleep(100);
  if(r8.isModeReady()||r8.getFreq()!=0)throw new AssertionError("band published after disconnect");
  GeneralVariables.ft8TransmitSignal.active=true; DigibrigConnector c9=new DigibrigConnector(); c9.rig.split=true; c9.rig.failFrequency=true;
  HamlibDigibrigRig r9=make(c9); r9.configureBand(7100000); waitFor(()->!GeneralVariables.ft8TransmitSignal.active);
  if(!c9.rig.split||r9.isModeReady())throw new AssertionError("split was not restored after failure"); r9.onDisconnecting();
  DigibrigConnector c10=new DigibrigConnector(); c10.rig.split=true; c10.rig.shiftFrequencyOnce=true;
  HamlibDigibrigRig r10=make(c10); r10.configureBand(7100000); waitFor(r10::isModeReady);
  if(!c10.rig.split||r10.getFreq()!=7100000||c10.rig.calls.get()!=2)throw new AssertionError("frequency/mode retry failed"); r10.onDisconnecting();
  DigibrigConnector c11=new DigibrigConnector(); HamlibDigibrigRig r11=make(c11);
  try { r11.runIfModeReady(()->{}); throw new AssertionError("key allowed before ready"); } catch(java.io.IOException expected) { }
  r11.setUsbModeToRig(); waitFor(r11::isModeReady);
  if(c11.invalidations.get()<3)throw new AssertionError("mode completion did not invalidate preparation");
  java.util.concurrent.CountDownLatch keyed=new java.util.concurrent.CountDownLatch(1), releaseKey=new java.util.concurrent.CountDownLatch(1), configured=new java.util.concurrent.CountDownLatch(1);
  Thread key=new Thread(()->{try {r11.runIfModeReady(()->{keyed.countDown(); try {releaseKey.await();}catch(InterruptedException e){throw new java.io.IOException(e);}});}catch(java.io.IOException e){throw new AssertionError(e);}});
  key.start(); await(keyed);
  Thread change=new Thread(()->{r11.configureBand(7100000);configured.countDown();}); change.start();
  if(configured.await(100,TimeUnit.MILLISECONDS))throw new AssertionError("configuration crossed active key permit");
  releaseKey.countDown(); key.join(2000); await(configured); change.join(2000); waitFor(r11::isModeReady);
  if(c11.invalidations.get()<6||r11.getFreq()!=7100000)throw new AssertionError("band completion did not invalidate preparation");
  r11.onDisconnecting();
  try { r11.runIfModeReady(()->{}); throw new AssertionError("key allowed after disconnect"); } catch(java.io.IOException expected) { }
  System.out.println("Mode and band generations passed");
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
    files.append(
        str(
            ROOT
            / "ft8yl/app/src/main/java/radio/yl3ask/ft8yl/rigs/HamlibDigibrigRig.java"
        )
    )
    subprocess.run(
        ["javac", "-Xlint:all", "-Werror", "-d", str(temp / "classes"), *files],
        check=True,
    )
    subprocess.run(["java", "-cp", str(temp / "classes"), "ModeTest"], check=True)
