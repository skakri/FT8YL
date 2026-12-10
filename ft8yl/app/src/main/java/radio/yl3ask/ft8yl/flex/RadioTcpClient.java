package radio.yl3ask.ft8yl.flex;
/**
 * Thin TCP wrapper for Flex command operations
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class RadioTcpClient {
    private static final String TAG = "RadioTcpClient";
    private static RadioTcpClient radioTcpClient = null;
    private String ip;
    private int port;
    public static final int MAX_BUFFER_SIZE=1024 * 32;

    // One writer thread: commands go out whole and in order (PTT off must not be lost or reordered).
    private final ExecutorService sendByteThreadPool = Executors.newSingleThreadExecutor();

    public static RadioTcpClient getInstance() {
        if (radioTcpClient == null) {
            synchronized (RadioTcpClient.class) {
                radioTcpClient = new RadioTcpClient();
            }
        }
        return radioTcpClient;
    }

    private Socket mSocket;
    private OutputStream mOutputStream;
    private InputStream mInputStream;

    private SocketThread mSocketThread;
    private boolean isStop = false;//thread flag

    private OnDataReceiveListener onDataReceiveListener = null;

    public boolean isConnect() {
        boolean flag = false;
        if (mSocket != null) {
            flag = mSocket.isConnected();
        }
        return flag;
    }

    public void connect(String ip, int port) {
        this.ip = ip;
        this.port = port;
        //mSocketThread = new SocketThread(ip, port);
        mSocketThread = new SocketThread();
        mSocketThread.start();
    }

    public void disconnect() {
        isStop = true;
        // Let queued commands, such as a PTT off sent just before disconnecting, reach the radio.
        try { sendByteThreadPool.submit(() -> { }).get(500, java.util.concurrent.TimeUnit.MILLISECONDS); }
        catch (Exception ignored) { }
        try {
            if (mOutputStream != null) {
                mOutputStream.close();
            }

            if (mInputStream != null) {
                mInputStream.close();
            }

            if (mSocket != null) {
                mSocket.close();
                mSocket = null;
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        if (mSocketThread != null) {
            mSocketThread.interrupt();//not intime destory thread,so need a flag
        }
    }


    private class SocketThread extends Thread {
        @Override
        public void run() {
            Log.d(TAG, "TcpSocketThread start...");
            super.run();
            try {
                if (mSocket != null) {
                    mSocket.close();
                    mSocket = null;
                }
                InetAddress ipAddress = InetAddress.getByName(ip);
                mSocket = new Socket(ipAddress, port);
                //Disable send delay (TCP_NODELAY)
                //mSocket.setTcpNoDelay(true);
                //Set input/output buffer sizes
                //mSocket.setSendBufferSize(8*1024);
                //mSocket.setReceiveBufferSize(8*1024);
                if (isConnect()) {
                    mOutputStream = mSocket.getOutputStream();
                    mInputStream = mSocket.getInputStream();


                    isStop = false;
                    connectSuccess();
                }
                /* This is of little use: real disconnection is detected via heartbeats; better to wait for a server reply and treat no reply within a while as not connected */
                else {
                    connectFail();
                    return;
                }

            }catch (SocketException e){
                Log.e(TAG,"TCP Connection exception:"+e.getMessage());
            }
            catch (IOException e) {
                connectFail();
                Log.e(TAG, "SocketThread connect io exception = " + e.getMessage());
                e.printStackTrace();
                return;
            }
            int errorCount=0;
            //read ...
            while (isConnect() && !isStop && !isInterrupted()) {
                int size;
                try {
                    byte[] buffer = new byte[MAX_BUFFER_SIZE];
                    if (mInputStream == null) return;
                    size = mInputStream.read(buffer);//null data -1 ,
                    if (size > 0) {
                        if (onDataReceiveListener != null) {
                            byte[] temp = Arrays.copyOf(buffer, size);
                            onDataReceiveListener.onDataReceive(temp);
                        }
                        errorCount =0;
                    }else {
                        errorCount ++;
                        if (errorCount > 10){
                            if (onDataReceiveListener!=null){
                                onDataReceiveListener.onConnectionClosed();
                            }
                        }
                    }

                } catch (SocketException e){
                    Log.e(TAG,"Tcp Connection exception:"+e.getMessage());
                } catch (IOException e) {
                    //uiHandler.sendEmptyMessage(-1);
                    Log.e(TAG, "SocketThread read io exception = " + e.getMessage());
                    e.printStackTrace();
                    return;
                }
            }
        }
    }

    private void connectFail() {
        if (onDataReceiveListener != null) {
            onDataReceiveListener.onConnectFail();
        }
    }

    private void connectSuccess() {
        if (onDataReceiveListener != null) {
            onDataReceiveListener.onConnectSuccess();
        }
    }

    /**
     * send byte[] cmd
     * Exception : android.os.NetworkOnMainThreadException
     */
    public void sendByte(final byte[] mBuffer) {
        if (mBuffer == null) return;
        sendByteThreadPool.execute(() -> {
            try {
                OutputStream out = mOutputStream;
                if (out != null) {
                    out.write(mBuffer);
                    out.flush();
                }
            } catch (IOException e) {
                Log.e(TAG, "send failed: " + e.getMessage());
            }
        });
//        new Thread(new Runnable() {
//            @Override
//            public void run() {
//                try {
//                    if (mOutputStream != null) {
//                        mOutputStream.write(mBuffer);
//                        mOutputStream.flush();
//                    }
//                } catch (IOException e) {
//                    e.printStackTrace();
//                }
//            }
//        }).start();
    }

    public interface OnDataReceiveListener {
        void onConnectSuccess();

        void onConnectFail();

        void onDataReceive(byte[] buffer);
        void onConnectionClosed();
    }

    public void setOnDataReceiveListener(
            OnDataReceiveListener dataReceiveListener) {
        onDataReceiveListener = dataReceiveListener;
    }

    public String getIp() {
        return ip;
    }

    public int getPort() {
        return port;
    }
}
