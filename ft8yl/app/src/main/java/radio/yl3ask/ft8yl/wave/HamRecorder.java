package radio.yl3ask.ft8yl.wave;

import android.annotation.SuppressLint;
import android.util.Log;



import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.concurrent.CopyOnWriteArrayList;

import radio.yl3ask.ft8yl.LogExt;

import radio.yl3ask.ft8yl.GeneralVariables;

/**
 * Recorder class, implemented with an AudioRecord object.
 * Recorded data is delivered through the GetVoiceData listener class. A HamRecorder instance keeps a listener list, onGetVoiceList.
 * When recorded data arrives, HamRecorder calls OnReceiveData on every listener in the list.
 * Purpose: avoid FT8 cycles creating overlapping recorders, or recordings shorter than one cycle (15 s), due to recorder start-up timing
 * <p>
 * @author BG7YOZ
 * @date 2022-05-31
 */

public class HamRecorder {
    private static final String TAG = "HamRecorder";
    //private int bufferSize = 0;//minimum buffer size
    private static final int sampleRateInHz = 12000;// sample rate

    //private AudioRecord audioRecord = null;//AudioRecord object
    private volatile boolean isRunning = false;//whether recording is in progress.

    private final CopyOnWriteArrayList<VoiceDataMonitor> voiceDataMonitorList = new CopyOnWriteArrayList<>();//listener callbacks; data is obtained in them.
    private OnVoiceMonitorChanged onVoiceMonitorChanged=null;

    private volatile boolean isMicRecord=true;
    private final AudioHistory history = new AudioHistory(sampleRateInHz, 6);
    private MicRecorder micRecorder=new MicRecorder();
	
	


    public HamRecorder(OnVoiceMonitorChanged onVoiceMonitorChanged){
        this.onVoiceMonitorChanged=onVoiceMonitorChanged;
    }


    public synchronized void setDataFromMic(){
        isMicRecord=true;
        startRecord();
    }
    public synchronized void setDataFromLan(){
        isMicRecord=false;
        micRecorder.stopRecord();
    }

    /**
     * Handle received audio data
     * @param bufferLen data length
     * @param buffer data buffer
     */
    public synchronized void doOnWaveDataReceived(int bufferLen,float[] buffer){
        if (!isRunning) return;
        history.append(buffer, bufferLen, System.nanoTime() / 1_000_000L);
        // A monitor may remove itself when its buffer fills.
        for (VoiceDataMonitor monitor : voiceDataMonitorList) {
            if (monitor != null) monitor.onHamRecord.OnReceiveData(buffer, bufferLen);
        }

        //doDataMonitorChanged();
    }

	
	


    /**
     * Whether recording is in progress
     *
     * @return boolean, whether recording is in progress
     */
    public boolean isRunning() {
        return isRunning;
    }

    /**
     * Start recording. The device keeps recording; data is obtained through the GetVoiceData listener class.
     * After each audioRecord.read, OnReceiveData is called once on every listener in the list.
     * The recording state is in isRecording.
     */
    @SuppressLint("MissingPermission")
    public void startRecord() {
        if (isMicRecord){//if capturing audio from the MIC
            micRecorder.start();
            micRecorder.setOnDataListener(new MicRecorder.OnDataListener() {
                @Override
                public void onDataReceived(float[] data, int len) {
                    synchronized (HamRecorder.this) {
                        if (isMicRecord && len > 0) doOnWaveDataReceived(len, data);
                    }
                }
            });
        }
            isRunning=true;

    }

    private void doDataMonitorChanged(){
        if (onVoiceMonitorChanged!=null){
            onVoiceMonitorChanged.onMonitorChanged(voiceDataMonitorList.size());
        }
    }
    /**
     * Remove a data listener
     * @param monitor data listener
     */
    public synchronized void deleteVoiceDataMonitor(VoiceDataMonitor monitor) {
        voiceDataMonitorList.remove(monitor);
        doDataMonitorChanged();
    }

    /**
     * Get the number of listeners
     * @return the count
     */
    public int getVoiceMonitorCount(){
        return voiceDataMonitorList.size();
    }

    /**
     * Stop recording. After recording stops, all listeners in the list are removed.
     */
    public void stopRecord() {
        micRecorder.stopRecord();
        isRunning = false;
    }

    /**
     * Get recorded data by attaching a data listener (VoiceDataMonitor).
     * The data is delivered in the OnGetVoiceDataDone callback once the recording reaches the given duration (ms).
     * A listener is attached to the recorder; its OnReceiveData callback collects data, and when the expected amount is reached
     * OnGetVoiceDataDone fires. The callback runs on another thread; take care with UI work.
     * Two listener modes: one-shot and looping.
     * One-shot: after getting the data, the listener is removed automatically and no longer fires.
     * Looping: the listener stays; after getting the data it resets and listens again. It is removed only when recording stops.
     * duration in milliseconds
     *
     * @param duration         recording duration (ms)
     * @param afterDoneRemove  whether to remove the listener after getting the data; false: keep recording in a loop.
     * @param getVoiceDataDone fired when the recording reaches the given duration
     */
    public synchronized VoiceDataMonitor getVoiceData(int duration, boolean afterDoneRemove, OnGetVoiceDataDone getVoiceDataDone) {
		Log.d(TAG, "---------------------getVoiceData() called, afterDoneRemove=" + afterDoneRemove);
        return getVoiceData(duration, afterDoneRemove, 0, null, getVoiceDataDone);
    }

    /** Capture once, optionally emitting a zero-padded snapshot at a checkpoint. */
    public synchronized VoiceDataMonitor getVoiceData(int duration, boolean afterDoneRemove,
            int checkpointMs, OnGetVoiceDataDone onCheckpoint, OnGetVoiceDataDone onDone) {
        return getVoiceData(duration, afterDoneRemove, checkpointMs, onCheckpoint, onDone, -1);
    }

    /**
     * Like the above, but the capture begins with the audio received at {@code startMonoMs}
     * ({@code System.nanoTime()} in ms; -1 for now): a capture started late reads the audio it
     * missed from the recent history, one started early skips audio until then.
     */
    public synchronized VoiceDataMonitor getVoiceData(int duration, boolean afterDoneRemove,
            int checkpointMs, OnGetVoiceDataDone onCheckpoint, OnGetVoiceDataDone onDone,
            long startMonoMs) {
        if (isRunning) {
            VoiceDataMonitor dataMonitor = new VoiceDataMonitor(duration, this,
                    afterDoneRemove, checkpointMs, onCheckpoint, onDone);
            dataMonitor.voiceDataMonitor = dataMonitor;//lets the listener remove itself.
            if (startMonoMs >= 0) {
                long start = history.indexAt(startMonoMs);
                if (start > history.total()) {
                    dataMonitor.skip = start - history.total();
                } else {
                    float[] missed = history.since(start);
                    if (missed.length > 0) dataMonitor.onHamRecord.OnReceiveData(missed, missed.length);
                    if (dataMonitor.done) return dataMonitor;
                }
            }
            voiceDataMonitorList.add(dataMonitor);
            doDataMonitorChanged();
            return dataMonitor;
        } else {
            return null;
        }
    }

    /**
     * Listener class for obtaining recorded data.
     * Set a recording duration (ms); when it is reached, an OnGetVoiceDataDone callback fires with
     * the data for that duration. The listener can be one-shot (afterDoneRemove=true) or looping (afterDoneRemove=false).
     * One-shot: stop listening once the duration is reached; the recorder removes the listener.
     * Looping: reset after the duration is reached and listen again. Handy for building waterfall data.
     */
    public static class VoiceDataMonitor {
        private final String TAG = "GetVoiceData";
        private final float[] voiceData;//recorded data; size depends on duration, sample rate and sample width.
        private int dataCount;//counter: amount of data collected so far
        long skip; // samples to drop before the capture starts
        boolean done;

        //onHamRecord fires when the recorder has data; it fills voiceData, and when the buffer is full OnGetVoiceDataDone fires.
        public OnHamRecord onHamRecord;
        //getVoiceData is this listener's reference, used to remove it from the recorder's listener list.
        // Note!!! It must be assigned after GetVoiceData is constructed, otherwise this listener cannot be removed.
        public VoiceDataMonitor voiceDataMonitor = null;

        /**
         * Listener class for obtaining recorded data
         * Constructor of GetVoiceData. Added to HamRecorder's onGetVoiceList; called back when recorded data arrives.
         * Lets multiple objects take data from the recording without conflicts.
         *
         * @param duration           duration of data to collect (ms).
         * @param hamRecorder        recorder instance, e.g. for removing this listener.
         * @param afterDoneRemove    whether to remove this listener once the duration is reached; true: remove, false: keep, loop
         * @param onGetVoiceDataDone fired when the duration is reached. Runs on another thread to avoid holding up recording.
         */
        public VoiceDataMonitor(int duration, HamRecorder hamRecorder, boolean afterDoneRemove,
                int checkpointMs, OnGetVoiceDataDone onCheckpoint, OnGetVoiceDataDone onGetVoiceDataDone) {
            //duration, ms
            //host object, so this instance can remove itself from the listener list

            dataCount = 0;//amount of data collected so far
            //allocate a buffer of the expected size.
            //16-bit samples, so byte*2.
            //voiceData = new byte[duration * HamRecorder.sampleRateInHz * 2 / 1000];
            voiceData = new float[duration * HamRecorder.sampleRateInHz  / 1000];
            int checkpointSamples = checkpointMs * HamRecorder.sampleRateInHz / 1000;

            //callback fired when recorded data arrives.
            onHamRecord = new OnHamRecord() {
                @Override
                public void OnReceiveData(float[] data, int size) {
                    if (skip > 0) {
                        int dropped = (int) Math.min(skip, size);
                        skip -= dropped;
                        if (dropped == size) return;
                        data = java.util.Arrays.copyOfRange(data, dropped, size);
                        size -= dropped;
                    }
                    int previousCount = dataCount;
                    int remainingSize = size+dataCount-voiceData.length;//if > 0, this is the leftover amount,

                    for (int i = 0; (i < size) && (dataCount < voiceData.length); i++) {
                            voiceData[dataCount] = data[i];//copy data from the recorder buffer into this listener
                            dataCount++;
                    }

                    if (onCheckpoint != null && previousCount < checkpointSamples
                            && dataCount >= checkpointSamples && dataCount < voiceData.length) {
                        float[] snapshot = new float[voiceData.length];
                        System.arraycopy(voiceData, 0, snapshot, 0, checkpointSamples);
                        onCheckpoint.onGetDone(snapshot);
                    }

                    if (dataCount >= (voiceData.length)) {//enough data collected, fire the callback.
					
					    // prepare to save
						//LogExt.d(TAG, "Preparing to save...###");
						
                        onGetVoiceDataDone.onGetDone(voiceData, remainingSize);
                        if (afterDoneRemove) {//one-shot: remove this listener from the recorder's list.
                            done = true;
                            hamRecorder.deleteVoiceDataMonitor(voiceDataMonitor);
                        } else {
                            dataCount = 0;//looping: reset the counter.
                            if (remainingSize>0) {//carry leftover data over to the next round
                                float[] remainingData = new float[remainingSize];
                                System.arraycopy(data, size - remainingSize, remainingData, 0, remainingSize);
                                OnReceiveData(remainingData,remainingSize);
                            }
                        }
                    }
                }
            };

        }

    }

    /**
     * Convert raw audio data to a 16-bit array.
     * @param buffer raw audio data (8-bit)
     * @return 16-bit int array
     */
    public static int[] byteDataTo16BitData(byte[] buffer){
        int[] data=new int[buffer.length /2];
        for (int i = 0; i < buffer.length/2; i++) {
            int  res = (buffer[i*2] & 0x000000FF) | (((int) buffer[i*2+1]) << 8);
            data[i]=res;
        }
        return data;
    }

    /**
     * Convert raw audio data to a float array
     * @param bytes raw audio data (float)
     * @return float array
     */
    public static float[] getFloatFromBytes(byte[] bytes) {
        float[] floats = new float[bytes.length / 4];
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes));
        for (int i = 0; i < floats.length; i++) {
            try {
                floats[i] = dis.readFloat();
            } catch (IOException e) {
                e.printStackTrace();
                break;
            }
        }
        try {
            dis.close();
        } catch (IOException e) {
            e.printStackTrace();
        }
        return floats;
    }
}
