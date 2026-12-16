#!/usr/bin/env python3
"""Compile the actual Android connectors with fake platform/device classes."""

from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[3]
src = root / "ft8yl/app/src/main/java"
stubs = {
    "android/content/Context.java": """package android.content; public class Context { public static final int BIND_AUTO_CREATE=1; public int bindings; public Context getApplicationContext(){return this;} public void unbindService(ServiceConnection c){bindings--;} public boolean bindService(Intent i, ServiceConnection c,int f){bindings++; return true;} }""",
    "android/content/Intent.java": """package android.content; public class Intent { public Intent(Context c,Class<?> cls) {} }""",
    "android/content/ComponentName.java": """package android.content; public class ComponentName {}""",
    "android/content/ServiceConnection.java": """package android.content; import android.os.IBinder; public interface ServiceConnection { void onServiceConnected(ComponentName n,IBinder b); void onServiceDisconnected(ComponentName n); }""",
    "android/os/IBinder.java": """package android.os; public interface IBinder {}""",
    "android/util/Log.java": """package android.util; public class Log { public static int d(String t,String s){return 0;} public static int e(String t,String s){return 0;} public static int i(String t,String s){return 0;} }""",
    "android/bluetooth/BluetoothDevice.java": """package android.bluetooth; public class BluetoothDevice {}""",
    "android/bluetooth/BluetoothAdapter.java": """package android.bluetooth; public class BluetoothAdapter { public static BluetoothAdapter getDefaultAdapter(){return new BluetoothAdapter();} public BluetoothDevice getRemoteDevice(String a){return new BluetoothDevice();} }""",
    "radio/yl3ask/ft8yl/bluetooth/BluetoothAccess.java": """package radio.yl3ask.ft8yl.bluetooth; public class BluetoothAccess { public static android.bluetooth.BluetoothAdapter requireAdapter(android.content.Context context){return android.bluetooth.BluetoothAdapter.getDefaultAdapter();} }""",
    "radio/yl3ask/ft8yl/GeneralVariables.java": """package radio.yl3ask.ft8yl; public class GeneralVariables { public static String getStringFromResource(int id){return "%s";} }""",
    "radio/yl3ask/ft8yl/R.java": """package radio.yl3ask.ft8yl; public class R { public static class string { public static final int connect_bluetooth_spp=1; } }""",
    "radio/yl3ask/ft8yl/ui/ToastMessage.java": """package radio.yl3ask.ft8yl.ui; public class ToastMessage { public static void show(String s){} }""",
    "radio/yl3ask/ft8yl/rigs/BaseRig.java": """package radio.yl3ask.ft8yl.rigs; public class BaseRig { public static void SendtoSSE(String s){} public static String bytesToHex(byte[] b){return "";} public void onDisconnecting(){} }""",
    "radio/yl3ask/ft8yl/database/ControlMode.java": """package radio.yl3ask.ft8yl.database; public class ControlMode { public static final int DTR=1,RTS=2; }""",
    "radio/yl3ask/ft8yl/serialport/util/SerialInputOutputManager.java": """package radio.yl3ask.ft8yl.serialport.util; public class SerialInputOutputManager { public interface Listener { void onNewData(byte[] data); void onRunError(Exception e); } }""",
    "radio/yl3ask/ft8yl/connector/CableSerialPort.java": """package radio.yl3ask.ft8yl.connector; import android.content.Context; import java.io.IOException; import java.util.ArrayList; import java.util.List; import radio.yl3ask.ft8yl.serialport.util.SerialInputOutputManager; public class CableSerialPort { public static final List<String> events=new ArrayList<>(); public static boolean canWrite, tornDown, failLine; public static CableSerialPort current; public static byte[] last; public static class SerialPort {} public SerialInputOutputManager.Listener ioListener; public CableSerialPort(Context c,SerialPort s,int b,OnConnectorStateChanged e){current=this;} public boolean sendData(byte[] b){last=b; if(tornDown)throw new NullPointerException(); return canWrite;} public void setDTR_On(boolean b){} public void setRTS_On(boolean b){} public void writePttLine(int mode,boolean on) throws IOException {events.add(mode+":"+on); if(failLine)throw new IOException("line error");} public void connect(){} public void disconnect(){events.add("disconnect");} }""",
    "radio/yl3ask/ft8yl/bluetooth/BluetoothSerialListener.java": """package radio.yl3ask.ft8yl.bluetooth; public interface BluetoothSerialListener { void onSerialConnect(); void onSerialConnectError(Exception e); void onSerialRead(byte[] data); void onSerialIoError(Exception e); }""",
    "radio/yl3ask/ft8yl/bluetooth/BluetoothSerialSocket.java": """package radio.yl3ask.ft8yl.bluetooth; import android.content.Context; import android.bluetooth.BluetoothDevice; public class BluetoothSerialSocket { public BluetoothSerialSocket(Context c,BluetoothDevice d){} }""",
    "radio/yl3ask/ft8yl/bluetooth/BluetoothSerialService.java": """package radio.yl3ask.ft8yl.bluetooth; import android.os.IBinder; import java.io.IOException; public class BluetoothSerialService { public static boolean canWrite, tornDown; public static byte[] last; public class SerialBinder implements IBinder { public BluetoothSerialService getService(){return BluetoothSerialService.this;} } public int opens; public void connect(BluetoothSerialSocket s,BluetoothSerialListener l) throws IOException {opens++;} public void disconnect(){} public void write(byte[] b) throws IOException {last=b; if(tornDown)throw new IOException("closed"); if(!canWrite)throw new IOException("failed");} }""",
    "radio/yl3ask/ft8yl/hamlib/HamlibRig.java": """package radio.yl3ask.ft8yl.hamlib; import java.io.*; public class HamlibRig implements Closeable { public HamlibRig(int model,String endpoint,int address) throws IOException {} public void close(){} }""",
    "radio/yl3ask/ft8yl/hamlib/PrivateSerialBridge.java": """package radio.yl3ask.ft8yl.hamlib; import java.io.*; public class PrivateSerialBridge implements Closeable { public interface Writer { void write(byte[] b) throws IOException; } public interface Failure { void failed(IOException e); } public PrivateSerialBridge(Writer w,Failure f) throws IOException {} public String endpoint(){return "fd:42";} public void start(){} public void deliver(byte[] b) throws IOException {} public void releaseHamlibEnd() throws IOException {} public void close() throws IOException {} }""",
    "CatTransportTest.java": """import android.content.Context; import java.io.IOException; import java.util.Arrays; import radio.yl3ask.ft8yl.connector.*; import radio.yl3ask.ft8yl.bluetooth.BluetoothSerialService; import radio.yl3ask.ft8yl.rigs.BaseRig;
public class CatTransportTest {
 interface Checked {void run() throws IOException;}
 static void fails(Checked c) throws Exception {try {c.run();throw new AssertionError("write succeeded");} catch(IOException expected) {}}
 public static void main(String[] args) throws Exception {
  byte[] data={1,2,3}; fails(()->new BaseRigConnector(0).writeCat(data));
  CableConnector cable=new CableConnector(new Context(),new CableSerialPort.SerialPort(),19200,0,new BaseRig());
  CableSerialPort.canWrite=false; fails(()->cable.writeCat(data)); CableSerialPort.canWrite=true; cable.writeCat(data);
  if(!Arrays.equals(data,CableSerialPort.last)) throw new AssertionError("USB data"); CableSerialPort.tornDown=true; fails(()->cable.writeCat(data));
  cable.setControlMode(2); CableSerialPort.events.clear();
  HardwarePttLine ptt=cable.acquireHardwarePtt(); fails(()->cable.acquireHardwarePtt()); ptt.setKeyed(true);
  cable.disconnect(); if(!CableSerialPort.events.equals(Arrays.asList("2:false","2:true","2:false","disconnect"))) throw new AssertionError(CableSerialPort.events);
  cable.setControlMode(0); fails(()->cable.acquireHardwarePtt()); cable.setControlMode(1);
  CableSerialPort.events.clear(); HardwarePttLine next=cable.acquireHardwarePtt(); next.setKeyed(true); CableSerialPort.current.ioListener.onRunError(new IOException("device gone"));
  if(!CableSerialPort.events.equals(Arrays.asList("1:false","1:true","1:false"))) throw new AssertionError(CableSerialPort.events);
  Context app=new Context(); BluetoothRigConnector bt=new BluetoothRigConnector(app,"address",0); bt.connect(); fails(()->bt.writeCat(data));
  BluetoothSerialService service=new BluetoothSerialService(); bt.onServiceConnected(null,service.new SerialBinder()); bt.onSerialConnect();
  BluetoothSerialService.canWrite=false; fails(()->bt.writeCat(data)); BluetoothSerialService.canWrite=true; bt.writeCat(data);
  if(!Arrays.equals(data,BluetoothSerialService.last)) throw new AssertionError("Bluetooth data"); BluetoothSerialService.tornDown=true; fails(()->bt.writeCat(data)); bt.disconnect(); fails(()->bt.writeCat(data));
  bt.onServiceConnected(null,service.new SerialBinder()); bt.onSerialConnect(); bt.disconnect();
  if(app.bindings!=0 || service.opens!=1 || bt.isConnected()) throw new AssertionError("retired Bluetooth binding reopened");
  BluetoothRigConnector pending=new BluetoothRigConnector(app,"address",0);
  pending.connect(); pending.disconnect(); pending.onServiceConnected(null,service.new SerialBinder());
  if(app.bindings!=0 || service.opens!=1) throw new AssertionError("late service connected after cancellation");
 }
}""",
}
with tempfile.TemporaryDirectory(prefix="ft8yl-cat-transport-") as tmp:
    tmp = Path(tmp)
    files = []
    for name, content in stubs.items():
        path = tmp / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
        files.append(str(path))
    for name in [
        "connector/BaseRigConnector.java",
        "connector/AudioDelivery.java",
        "connector/OnConnectorStateChanged.java",
        "connector/CableConnector.java",
        "connector/HardwarePttLine.java",
        "connector/BluetoothRigConnector.java",
        "rigs/OnRigStateChanged.java",
        "rigs/OnConnectReceiveData.java",
    ]:
        files.append(str(src / "radio/yl3ask/ft8yl" / name))
    files.append(
        str(root / "hamlib-android/java/radio/yl3ask/ft8yl/hamlib/ExclusiveCatSession.java")
    )
    files.append(
        str(
            root / "hamlib-android/java/radio/yl3ask/ft8yl/hamlib/ConnectorHamlibSession.java"
        )
    )
    files.append(
        str(root / "hamlib-android/tests/transport/ExclusiveCatSessionTest.java")
    )
    files.append(str(root / "hamlib-android/tests/transport/HardwarePttLineTest.java"))
    subprocess.run(
        [
            "javac",
            "-Xlint:all,-this-escape",
            "-Werror",
            "-d",
            str(tmp / "classes"),
            *files,
        ],
        check=True,
    )
    subprocess.run(
        ["java", "-cp", str(tmp / "classes"), "CatTransportTest"], check=True
    )
    subprocess.run(
        ["java", "-cp", str(tmp / "classes"), "ExclusiveCatSessionTest"], check=True
    )
    subprocess.run(
        ["java", "-cp", str(tmp / "classes"), "HardwarePttLineTest"], check=True
    )
