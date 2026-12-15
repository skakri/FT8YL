package radio.yl3ask.ft8yl.wave;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;

import android.util.Log;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.ui.ToastMessage;

/**
 * Captures audio from the microphone or a preferred USB input.
 *
 * @author BGY70Z
 */
public class MicRecorder {
    private static final int READ_INTERVAL_MS = 20;
    private static final String TAG = "MicRecorder";
    private int bufferSize = 0;//minimum buffer size
    //private static final int sampleRateInHz = 12000;//sample rate
	private static int sampleRateInHz = 12000;//sample rate
	
	
    private static final int channelConfig = AudioFormat.CHANNEL_IN_MONO; //mono
    //private static final int audioFormat = AudioFormat.ENCODING_PCM_16BIT; //sample format
    //private static final int audioFormat = AudioFormat.ENCODING_PCM_FLOAT; //sample format
	private static int audioFormat = AudioFormat.ENCODING_PCM_FLOAT; //sample format
	
	
	//private static final int audioFormat = AudioFormat.ENCODING_PCM_16BIT; //sample format

    private AudioRecord audioRecord = null;//AudioRecord object
    private volatile boolean isRunning = false;//whether recording is in progress.
    private OnDataListener onDataListener;
	
	
    public interface OnDataListener{
        void onDataReceived(float[] data,int len);
    }

    @SuppressLint("MissingPermission")
    public MicRecorder(){
		
		//Nokia rate=48000, source=1, channel=16, format=2, bufferSize=3840
		//sampleRateInHz=48000;
		//audioFormat=AudioFormat.ENCODING_PCM_16BIT;
		//sampleRateInHz=48000;
		//audioFormat=AudioFormat.ENCODING_PCM_FLOAT;
		
		
        //compute the minimum buffer size
        bufferSize = AudioRecord.getMinBufferSize(sampleRateInHz, channelConfig, audioFormat);
		
		//audioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC, sampleRateInHz
		//, channelConfig, audioFormat, bufferSize);//create the AudioRecord object
		
		
        //audioRecord = new AudioRecord(MediaRecorder.AudioSource.DEFAULT, sampleRateInHz
        //        , AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize);//create the AudioRecord object
		
		
			
		// Nokia T20 48000, SRC=0 MediaRecorder.AudioSource.DEFAULT ,Ch=16 AudioFormat.CHANNEL_IN_MONO,fmt=2 AudioFormat.ENCODING_PCM_16BIT		
		// normal recording
		audioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC, sampleRateInHz
		, channelConfig, audioFormat, bufferSize);//create the AudioRecord object

		// try to route audio input to a USB device (if connected)
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			try {
				AudioManager audioManager =
					(AudioManager) radio.yl3ask.ft8yl.AppContext.getContext()
						.getSystemService(Context.AUDIO_SERVICE);
				if (audioManager != null) {
					AudioDeviceInfo[] devices =
						audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS);
					for (AudioDeviceInfo device : devices) {
						Log.d(TAG, "Audio input device: type=" + device.getType()
								+ " name=" + device.getProductName());
						if (device.getType() == AudioDeviceInfo.TYPE_USB_DEVICE
								|| device.getType() == AudioDeviceInfo.TYPE_USB_HEADSET
								|| device.getType() == AudioDeviceInfo.TYPE_USB_ACCESSORY) {
							boolean ok = audioRecord.setPreferredDevice(device);
							Log.d(TAG, "✅ USB input routing result = " + ok);
							break;
						}
					}
				}
			} catch (Exception e) {
				Log.e(TAG, "⚠️ Failed to set USB audio input device: " + e.getMessage());
			}
		}
    }

    public void start(){
        if (isRunning) return;

        // Keep the platform recording buffer and deliver smaller chunks to listeners.
        float[] buffer = new float[sampleRateInHz * READ_INTERVAL_MS / 1000];
        try {
            audioRecord.startRecording();//start recording
        }catch (Exception e){
            ToastMessage.show(String.format(GeneralVariables.getStringFromResource(
                    R.string.recorder_cannot_record),e.getMessage()));
            Log.d(TAG, "startRecord: "+e.getMessage() );
        }

        isRunning = true;

        new Thread(new Runnable() {
            @Override
            public void run() {
                while (isRunning) {
                    //check whether recording; state!=3 means not recording
                    if (audioRecord.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                        isRunning = false;
                        Log.d(TAG, String.format("Recording failed, state: %d", audioRecord.getRecordingState()));
                        break;
                    }

                    //read recorded data
                    int bufferReadResult = audioRecord.read(buffer, 0, buffer.length, AudioRecord.READ_BLOCKING);

                    if (onDataListener!=null){
                        onDataListener.onDataReceived(buffer,bufferReadResult);
                    }
                }
                try {
                    if (audioRecord.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                        audioRecord.stop();//stop recording
                    }
                }catch (Exception e){
                    ToastMessage.show(String.format(GeneralVariables.getStringFromResource(
                            R.string.recorder_stop_record_error),e.getMessage()));
                    Log.d(TAG, "startRecord: "+e.getMessage() );
                }
            }
        }).start();
    }

    /**
     * Stop recording. After recording stops, all listeners in the list are removed.
     */
    public void stopRecord() {
        isRunning = false;
    }

    public OnDataListener getOnDataListener() {
        return onDataListener;
    }

    public void setOnDataListener(OnDataListener onDataListener) {
        this.onDataListener = onDataListener;
    }
}
