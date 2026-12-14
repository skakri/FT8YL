package radio.yl3ask.ft8yl.rigs;


import android.util.Log;

public class IcomCommand {
    private static final String TAG = "RigCommand";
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
    public static IcomCommand getCommand(int ctrAddr, int rigAddr, byte[] buffer) {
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
                    && (buffer[i + 2] == (byte) ctrAddr || (buffer[i + 2] == (byte) 0x00))//Controller address, default E0 or 00
                    && buffer[i + 3] == (byte) rigAddr) {//Radio address, 705 default is A4, Xiegu is 70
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

        IcomCommand icomCommand = new IcomCommand();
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
        if (data == null || data.length < 5) {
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