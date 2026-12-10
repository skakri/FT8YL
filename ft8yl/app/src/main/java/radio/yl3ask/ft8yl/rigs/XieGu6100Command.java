package radio.yl3ask.ft8yl.rigs;


import android.util.Log;


/**
 * Commands added in X6100_V1.1.6
 *
 *
 * 1. New CI-V command:
 *    1A 01 (C1) (C2)
 *    C1: band number, See IC-705 CI-V Command Table
 *    C2: register code (unused), See IC-705 CI-V Command Table
 *    X6100 reply data        Description
 *    FE FE                   # 2 byte, CI-V header
 *    E0 XX 1A 01 01 01       # 6 bytes, The command payload, XX is the rig's address
 *    00 00 80 01 00          # 5 bytes, Operating frequency setting
 *    03 02                   # 2 bytes, Operating mode setting
 *    00                      # 1 byte, Data mode setting
 *    00                      # 1 byte, Duplex and Tone settings
 *    00                      # 1 byte, Digital squelch setting
 *    00 08 85                # 3 bytes, Repeater tone frequency setting
 *    00 08 85                # 3 bytes, Repeater tone frequency setting
 *    00 00 23                # 3 bytes, DTCS code setting
 *    00                      # 1 byte, DV Digital code squelch setting
 *    00 50 00                # 3 bytes, Duplex offset frequency setting
 *    58 36 31 30 30 20 20 20 # 8 bytes, UR (Destination) call sign setting
 *    20 20 20 20 20 20 20 20 # 8 bytes, R1 (Access repeater) call sign setting
 *    20 20 20 20 20 20 20 20 # 8 bytes, R2 (Gateway/Link repeater) call sign setting
 *    FD                      # 1 byte, CI-V tail
 * 2. New CI-V command:
 *    1A 06
 *    See IC-705 CI-V Command Table
 * 3. New CI-V command:
 *    21 00
 *    21 01
 *    21 02
 *    See IC-705 CI-V Command Table
 * 4. New CI-V command:
 *    26 (C1) (C2) (C3) (C4)
 *    C1: VFO index
 *        0:     Foreground VFO
 *        other: Background VFO
 *    C2: Operating mode
 *        See IC-705 CI-V Command Table
 *    C3: Data mode
 *        0:     OFF
 *        other: ON
 *    C4: Filter setting
 *        1:     FILTER1
 *        2:     FILTER2
 *        3:     FILTER3
 *        other: Invalid
 *    *Note: [LSB/USB mode]         with Data mode ON -> L-DIG/U-DIG
 *           [Other operating mode] with Data mode ON -> No effect
 * 5. Added Bluetooth SPP, so PC software such as FLRIG and Omni-Rig can control the X6100 wirelessly
 *    After pairing with the computer, press Win+R, enter bthprops.cpl and press Enter, then click "More Bluetooth settings",
 *    in the "Bluetooth Settings" window open the "COM Ports" tab; the port named "X6100 Bluetooth 'Serial Port'" is the Bluetooth CI-V interface,
 *    Example:
 *    Port  Direction  Name
 *    COM3  Outgoing   X6100 Bluetooth 'Serial Port'
 */
public class XieGu6100Command {
    private static final String TAG = "6100RigCommand";
    private byte[] rawData;

    /**
     * Get the main command
     *
     * @return main command value
     */
    public int getCommandID() {//Get the main command
        if (rawData.length < 5) {
            return -1;
        }
        return rawData[4];
    }

    /**
     * Get the sub-command. Note that some commands have no sub-command.
     *
     * @return sub-command
     */
    public int getSubCommand() {//Get the sub-command
        if (rawData.length < 7) {
            return -1;
        }
        return rawData[5];
    }

    /**
     * Get a 2-byte sub-command. Note that some commands have none, and some only 1 byte.
     * @return sub-command
     */
    public int getSubCommand2() {//Get the sub-command
        if (rawData.length < 8) {
            return -1;
        }
        return readShortData(rawData,6);
    }
    /**
     * Get a 3-byte sub-command. Note that some commands have none, and some only 1 byte.
     * @return sub-command
     */
    public int getSubCommand3() {//Get the sub-command
        if (rawData.length < 9) {
            return -1;
        }
        return  ((int) rawData[7] & 0xff)
                | ((int) rawData[6] & 0xff) << 8
                | ((int) rawData[5] & 0xff) << 16;


    }

    /**
     * Get the data area. Some commands have a sub-command and some do not, so distinguish them. The sub-command takes one byte
     *
     * @param hasSubCommand whether there is a sub-command
     * @return data area
     */
    public byte[] getData(boolean hasSubCommand) {
        int pos;

        if (hasSubCommand) {
            pos = 6;
        } else {
            pos = 5;
        }
        if (rawData.length < pos + 1) {//No data area
            return null;
        }

        byte[] data = new byte[rawData.length - pos];

        for (int i = 0; i < rawData.length - pos; i++) {
            data[i] = rawData[pos + i];
        }
        return data;
    }

    public byte[] getData2Sub() {
        if (rawData.length < 9) {//No data area
            return null;
        }

        byte[] data = new byte[rawData.length - 8];

        System.arraycopy(rawData, 8, data, 0, rawData.length - 8);
        return data;
    }
    //Parse received commands

    /**
     * Parse command data received from the serial port: FE FE E0 A4 Cn Sc data FD
     *
     * @param ctrAddr controller address, default E0 or 00
     * @param rigAddr radio address, 705 default is A4
     * @param buffer  data received from the serial port
     * @return radio command object, or null if the data does not match the command format.
     */
    public static XieGu6100Command getCommand(int ctrAddr, int rigAddr, byte[] buffer) {
        if (radio.yl3ask.ft8yl.BuildConfig.DEBUG) Log.d(TAG, "getCommand: " + BaseRig.byteToStr(buffer));
        if (buffer.length <= 5) {//A command cannot be 5 bytes or shorter
            return null;
        }
        int position = -1;//Command position
        for (int i = 0; i < buffer.length; i++) {
            if (i + 6 > buffer.length) {//Command not found
                return null;
            }
            if (buffer[i] == (byte) 0xfe
                    && buffer[i + 1] == (byte) 0xfe//Command header 0xfe 0xfe
                    && (buffer[i + 2] == (byte) ctrAddr || buffer[i + 2] == (byte) 0x00)//Controller address, default E0 or 00
                    //&& buffer[i + 3] == (byte) rigAddr
            ) {//Xiegu default CI-V address is 0x70, but testing firmware 1.1.7 showed frequency replies always use 0xA4, apparently a bug, so the CI-V address check is skipped for now
                position = i;
                break;
            }
        }
        //Not found
        if (position == -1) {
            return null;
        }

        int dataEnd = -1;
        //Search from after the command header, so i=position
        for (int i = position; i < buffer.length; i++) {
            if (buffer[i] == (byte) 0xfd) {//Reached the end?
                dataEnd = i;
                break;
            }
        }
        if (dataEnd == -1) {//End not found
            return null;
        }

        XieGu6100Command icomCommand = new XieGu6100Command();
        icomCommand.rawData = new byte[dataEnd - position];
        int pos = 0;
        for (int i = position; i < dataEnd; i++) {//Copy the command data into rawData
            //icomCommand.rawData[i] = buffer[i];
            icomCommand.rawData[pos] = buffer[i];//Position error
            pos++;
        }
        return icomCommand;
    }


    /**
     * Compute the frequency from the BCD data area
     *
     * @param hasSubCommand whether there is a sub-command
     * @return frequency
     */
    public long getFrequency(boolean hasSubCommand) {
        byte[] data = getData(hasSubCommand);
        if (data == null) return -1;
        if (data.length < 5) {
            return -1;
        }
        return (int) (data[0] & 0x0f)//ones digit 1hz
                + ((int) (data[0] >> 4) & 0xf) * 10//tens digit 10hz
                + (int) (data[1] & 0x0f) * 100//hundreds digit 100hz
                + ((int) (data[1] >> 4) & 0xf) * 1000//thousands digit  1khz
                + (int) (data[2] & 0x0f) * 10000//10 thousands digit 10khz
                + ((int) (data[2] >> 4) & 0xf) * 100000//100 thousands digit 100khz
                + (int) (data[3] & 0x0f) * 1000000//millions digit 1Mhz
                + ((int) (data[3] >> 4) & 0xf) * 10000000//10 millions digit 10Mhz
                + (int) (data[4] & 0x0f) * 100000000//100 millions digit 100Mhz
                + ((int) (data[4] >> 4) & 0xf) * 100000000;//billions digit 1Ghz
    }


    /**
     * Convert bytes to short, no little-endian conversion!!
     *
     * @param data byte data
     * @return short
     */
    public static short readShortData(byte[] data, int start) {
        if (data.length - start < 2) return 0;
        return (short) ((short) data[start + 1] & 0xff
                | ((short) data[start] & 0xff) << 8);
    }


}