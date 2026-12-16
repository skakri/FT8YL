package radio.yl3ask.ft8yl.connector;

import static radio.yl3ask.ft8yl.AppContext.preferences;
/**
 * USB serial port handling. USB serial drivers live in the serialport package, mainly CDC, CH34x, CP21xx, FTDI, etc.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.util.Log;

import radio.yl3ask.ft8yl.BuildConfig;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.serialport.CdcAcmSerialDriver;
import radio.yl3ask.ft8yl.serialport.UsbSerialDriver;
import radio.yl3ask.ft8yl.serialport.UsbSerialPort;
import radio.yl3ask.ft8yl.serialport.UsbSerialProber;
import radio.yl3ask.ft8yl.serialport.util.SerialInputOutputManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;


public class CableSerialPort {
    private static final String TAG = "CableSerialPort";
    private OnConnectorStateChanged onStateChanged;
    public static final int SEND_TIMEOUT = 2000;

    private static final String INTENT_ACTION_GRANT_USB = BuildConfig.APPLICATION_ID;

    public enum UsbPermission {Unknown, Requested, Granted, Denied}

    private UsbPermission usbPermission = UsbPermission.Unknown;

    private BroadcastReceiver broadcastReceiver;
    private final Context context;

    private int vendorId = 0x0c26;//Device ID
    private int portNum = 0;//Port number
    private int baudRate = 19200;//Baud rate

    private UsbSerialPort usbSerialPort;
    private SerialInputOutputManager usbIoManager;
    public SerialInputOutputManager.Listener ioListener = null;

    private UsbManager usbManager;
    private UsbDeviceConnection usbConnection;
    private UsbSerialDriver driver;


    private volatile boolean connected = false;//Whether connected

    public CableSerialPort(Context mContext, SerialPort serialPort, int baud, OnConnectorStateChanged connectorStateChanged) {
        vendorId = serialPort.vendorId;
        portNum = serialPort.portNum;
        baudRate = baud;
        context = mContext;
        this.onStateChanged=connectorStateChanged;
        doBroadcast();
    }

    public CableSerialPort(Context mContext) {
        context = mContext;
        doBroadcast();
    }

    private void doBroadcast() {
        broadcastReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (INTENT_ACTION_GRANT_USB.equals(intent.getAction())) {
                    usbPermission = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                            ? UsbPermission.Granted : UsbPermission.Denied;
                    connect();
                }
            }
        };
    }

    private boolean prepare() {
		disconnect();  // Fully clean up the old connection on every prepare
		Log.d(TAG, "prepare: finished disconnect, start prepare new connection");
		
        UsbDevice device = null;
        usbManager = (UsbManager) context.getSystemService(Context.USB_SERVICE);

        //Set connection to null here, so later a null check tells whether we have permission.
        usbConnection = null;
        //Should a permission check be done here?
        if (usbManager == null) {
            return false;
        }


        for (UsbDevice v : usbManager.getDeviceList().values()) {
            if (v.getVendorId() == vendorId) {
                device = v;
            }
        }
        if (device == null) {
            Log.e(TAG, String.format("Failed to open serial device: device 0x%04x not found", vendorId));
            return false;
        }
        driver = UsbSerialProber.getDefaultProber().probeDevice(device);
        if (driver == null) {
            //Try attaching unknown devices to the CDC driver
            driver = new CdcAcmSerialDriver(device);
        }
        if (driver.getPorts().size() < portNum) {
            Log.e(TAG, "Serial port does not exist, cannot open.");
            return false;
        }
        Log.d(TAG, "connect: port size:" + String.valueOf(driver.getPorts().size()));
        usbSerialPort = driver.getPorts().get(portNum);
        usbConnection = usbManager.openDevice(driver.getDevice());

        return true;

    }

    //@RequiresApi(api = Build.VERSION_CODES.S)
    public boolean connect() {
        connected = false;
        if (!prepare()) {
			
		if (onStateChanged != null) {
			onStateChanged.onRunError("Prepare failed: unable to find USB device or driver");
		}
			
            return false;
        }
		/*
        if (driver == null) {
            if (onStateChanged!=null){
                onStateChanged.onRunError(GeneralVariables.getStringFromResource(R.string.serial_no_driver));
            }
            return false;
        }
		*/
		
		
        if (usbConnection == null && usbPermission == UsbPermission.Unknown
                && !usbManager.hasPermission(driver.getDevice())) {
            usbPermission = UsbPermission.Requested;

            PendingIntent usbPermissionIntent;

            //Android 12 added the PendingIntent.FLAG_MUTABLE protection, so check the version
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                usbPermissionIntent = PendingIntent.getBroadcast(context, 0
                        , new Intent(INTENT_ACTION_GRANT_USB), PendingIntent.FLAG_MUTABLE);
            } else {
                usbPermissionIntent = PendingIntent.getBroadcast(context, 0
                        , new Intent(INTENT_ACTION_GRANT_USB),
						//0);
						PendingIntent.FLAG_IMMUTABLE  );
            }


            //PendingIntent usbPermissionIntent = PendingIntent.getBroadcast(context, 0
            //        , new Intent(INTENT_ACTION_GRANT_USB), PendingIntent.FLAG_MUTABLE);
            // , new Intent(INTENT_ACTION_GRANT_USB), 0);


            usbManager.requestPermission(driver.getDevice(), usbPermissionIntent);
            //prepare();
			return false;
        }
        if (usbConnection == null) {
            if (onStateChanged!=null){
                onStateChanged.onRunError(GeneralVariables.getStringFromResource(R.string.serial_connect_no_access));
            }

            return false;
        }
        try {
            usbSerialPort.open(usbConnection);
            //Baud rate, stop bits
            //usbSerialPort.setParameters(baudRate, 8, 1, UsbSerialPort.PARITY_NONE);
            final var snapshot = preferences();
            Log.d(TAG,String.format("serial:baud rate:%d,data bits:%d,stop bits:%d,parity bit:%d"
                    ,baudRate,snapshot.serialDataBits
                    ,snapshot.serialStopBits
                    ,snapshot.serialParity));
            usbSerialPort.setParameters(baudRate, snapshot.serialDataBits
                    , snapshot.serialStopBits, snapshot.serialParity);
            usbIoManager = new SerialInputOutputManager(usbSerialPort, new SerialInputOutputManager.Listener() {
                @Override
                public void onNewData(byte[] data) {
                    if (ioListener != null) {
                        ioListener.onNewData(data);
                    }
                }

                @Override
                public void onRunError(Exception e) {
                    if (ioListener != null) {
                        ioListener.onRunError(e);
                    }
                    disconnect();
                }
            });
            usbIoManager.start();
            Log.d(TAG, "Serial port opened");
            connected = true;
			usbPermission = UsbPermission.Granted;

            if (onStateChanged!=null){
                onStateChanged.onConnected();
            }


        } catch (Exception e) {
            Log.e(TAG, "Failed to open serial port: " + e.getMessage());
            if (onStateChanged!=null){
                onStateChanged.onRunError(GeneralVariables.getStringFromResource(R.string.serial_connect_failed)
                        + e.getMessage());
            }
            disconnect();
            return false;
        }
        return true;
    }

    public boolean sendData(final byte[] src) {
		
        if (usbSerialPort != null) {
            try {
                usbSerialPort.write(src, SEND_TIMEOUT);
            } catch (IOException e) {
                e.printStackTrace();
                Log.e(TAG, "Send error: " + e.getMessage());
                return false;
            }
            return true;
        } else {
            Log.e(TAG, "Cannot send, serial port not open.");
            return false;
        }

    }

    public void disconnect() {
		connected = false;

		if (onStateChanged != null) {
			try {
				onStateChanged.onDisconnected();
			} catch (Exception e) {
				Log.e("CableSerialPort", "Error in onDisconnected: " + e.getMessage());
			}
		}

		if (usbIoManager != null) {
			try {
				usbIoManager.setListener(null);
				usbIoManager.stop();
			} catch (Exception e) {
				Log.e("CableSerialPort", "Error stopping usbIoManager: " + e.getMessage());
			} finally {
				usbIoManager = null;
			}
		}

		if (usbSerialPort != null) {
			try {
				usbSerialPort.close();
			} catch (Exception e) {
				Log.e("CableSerialPort", "Error closing usbSerialPort: " + e.getMessage());
			} finally {
				usbSerialPort = null;
			}
		}
		
		if (usbConnection != null) {
			try {
				usbConnection.close();
			} catch (Exception e) {
				Log.e("CableSerialPort", "Error closing usbConnection: " + e.getMessage());
			} finally {
				usbConnection = null;
			}
		}
		
		driver = null;
		
		
		
		
		
    }

    /**
     * Set RTS on/off
     *
     * @param rts_on true: on, false: off
     */
    /** Set RTS/DTR with error reporting for an owned hardware PTT line. */
    public void writePttLine(int controlMode, boolean asserted) throws IOException {
        UsbSerialPort port = usbSerialPort;
        if (!connected || port == null) throw new IOException("USB PTT device disconnected");
        UsbSerialPort.ControlLine line;
        if (controlMode == radio.yl3ask.ft8yl.database.ControlMode.RTS)
            line = UsbSerialPort.ControlLine.RTS;
        else if (controlMode == radio.yl3ask.ft8yl.database.ControlMode.DTR)
            line = UsbSerialPort.ControlLine.DTR;
        else throw new IOException("USB PTT requires RTS or DTR");
        try {
            if (!port.getSupportedControlLines().contains(line))
                throw new IOException("USB serial port does not support " + line);
            if (line == UsbSerialPort.ControlLine.RTS) port.setRTS(asserted);
            else port.setDTR(asserted);
        } catch (NullPointerException | SecurityException error) {
            throw new IOException("USB PTT device became unavailable", error);
        }
    }

    public void setRTS_On(boolean rts_on) {
        try {
            EnumSet<UsbSerialPort.ControlLine> controlLines = usbSerialPort.getSupportedControlLines();
            if (controlLines.contains(UsbSerialPort.ControlLine.RTS)) {
                usbSerialPort.setRTS(rts_on);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void setDTR_On(boolean dtr_on) {
        try {
            EnumSet<UsbSerialPort.ControlLine> controlLines = usbSerialPort.getSupportedControlLines();
            if (controlLines.contains(UsbSerialPort.ControlLine.DTR)) {
                usbSerialPort.setDTR(dtr_on);
            }
        } catch (IOException e) {
            e.printStackTrace();
            Log.d(TAG, "setDTR_On: " + e.getMessage());
        }
    }

    public OnConnectorStateChanged getOnStateChanged() {
        return onStateChanged;
    }

    public void setOnStateChanged(OnConnectorStateChanged onStateChanged) {
        this.onStateChanged = onStateChanged;
    }

    public int getVendorId() {
        return vendorId;
    }

    public void setVendorId(int deviceId) {
        this.vendorId = deviceId;
    }

    public int getPortNum() {
        return portNum;
    }

    public void setPortNum(int portNum) {
        this.portNum = portNum;
    }

    public int getBaudRate() {
        return baudRate;
    }

    public void setBaudRate(int baudRate) {
        this.baudRate = baudRate;
    }

    /**
     * Get the list of serial devices available on this device
     *
     * @param context context
     * @return serial device list
     */
    public static ArrayList<SerialPort> listSerialPorts(Context context) {
        ArrayList<SerialPort> serialPorts = new ArrayList<>();
        UsbManager usbManager = (UsbManager) context.getSystemService(Context.USB_SERVICE);

        for (UsbDevice device : usbManager.getDeviceList().values()) {
            UsbSerialDriver driver = UsbSerialProber.getDefaultProber().probeDevice(device);
            if (driver == null) {
                continue;
                //Try attaching unknown devices to the CDC driver
                //driver = new CdcAcmSerialDriver(device);
            }
            for (int i = 0; i < driver.getPorts().size(); i++) {
                //serialPorts.add(new SerialPort(device.getDeviceId(), device.getVendorId()
                //        , device.getProductId(), i));
				serialPorts.add(new SerialPort(device.getDeviceId(), device.getVendorId(),
					device.getProductId(), i, device));
				
				
            }
        }
        return serialPorts;
    }

    public boolean isConnected() {
        return connected;
    }


    public static class SerialPort {
        public int deviceId = 0;
        public int vendorId = 0x0c26;//Vendor ID
        public int productId = 0;//Product ID
        public int portNum = 0;//Port number
		
		public UsbDevice usbDevice = null; // <--- BV6LC added: keep full UsbDevice info
		

        public SerialPort(int deviceId, int vendorId, int productId, int portNum, UsbDevice usbDevice) {
            this.deviceId = deviceId;
            this.vendorId = vendorId;
            this.productId = productId;
            this.portNum = portNum;
			this.usbDevice = usbDevice;
        }

        @SuppressLint("DefaultLocale")
        @Override
        public String toString() {
            return String.format("SerialPort:deviceId=0x%04X, vendorId=0x%04X, portNum=%d"
                    , deviceId, vendorId, portNum);
        }

        @SuppressLint("DefaultLocale")
        public String information() {
			 if (usbDevice != null) {
				String manufacturer = "X";
				try {
					manufacturer = safeString(usbDevice.getManufacturerName());
				} catch (Exception e) {
					manufacturer = "X";
				}

				String product = "X";
				try {
					product = safeString(usbDevice.getProductName());
				} catch (Exception e) {
					product = "X";
				}

				String serial = "X";
				try {
					serial = safeString(usbDevice.getSerialNumber());
				} catch (Exception e) {
					serial = "X";
				}

				return String.format("%s %s (VID: %04X, PID: %04X, SN: %s)",
						manufacturer, product, vendorId, productId, serial);
				//return String.format("%s %s (PID: %04X, SN: %s)",
				//		manufacturer, product, productId, serial);				
						
			} else {
				return String.format("\\0x%04X\\0x%04X\\0x%04X\\0x%d", deviceId, vendorId, productId, portNum);
			}
        }
		
		private String safeString(String str) {
			return (str == null || str.isEmpty()) ? "?" : str;
		}
		
		
    }
	

	
	
	
}
