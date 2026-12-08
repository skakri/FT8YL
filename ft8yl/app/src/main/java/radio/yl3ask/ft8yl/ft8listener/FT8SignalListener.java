package radio.yl3ask.ft8yl.ft8listener;

import android.util.Log;
import radio.yl3ask.ft8yl.LogExt;

import androidx.lifecycle.MutableLiveData;

import radio.yl3ask.ft8yl.FT8Common;
import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.Js8Message;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.wave.OnGetVoiceDataDone;

import radio.yl3ask.ft8yl.Ft8DecodedMessage;
import radio.yl3ask.ft8yl.Js8DecodedMessage;


import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;


import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer; 

import radio.yl3ask.ft8yl.ft8signal.FT8Package;


import android.os.Trace;
import android.os.Handler;
import android.os.Looper;

import java.util.UUID;

// Test
import android.media.AudioTrack;
import android.media.AudioManager;
import android.media.AudioFormat;
// Test

/**
 * Captures audio for UTC-aligned decode slots and publishes decoded messages.
 *
 * @author BGY70Z
 */
public class FT8SignalListener {
    private static final String TAG = "FT8SignalListener";
    // FT8 capture begins 500 ms into the slot.
    private static final int FT8_EARLY_CAPTURE_MS = 11_300;
    private static final int FT8_FAST_DECODE = 0;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private final String instanceId = UUID.randomUUID().toString().substring(0, 6);
	
    private volatile boolean listening;
    private Runnable nextCapture;
    private final java.util.concurrent.atomic.AtomicLong timerGeneration = new java.util.concurrent.atomic.AtomicLong();
    private final SlotCaptureGate slotCaptureGate = new SlotCaptureGate();
    private final radio.yl3ask.ft8yl.dsp.DspWorker dspWorker = new radio.yl3ask.ft8yl.dsp.DspWorker();
    // These buffers are owned exclusively by the DSP worker.
    private ByteBuffer ft8Buffer;
    private ByteBuffer js8Buffer;
    //private HamRecorder hamRecorder;
    private final OnFt8Listen onFt8Listen;//当开始监听，解码结束后触发的事件
    //private long band;
    
	//public MutableLiveData<Long> decodeTimeSec = new MutableLiveData<>();//解码的时长
    //public long timeSec=0;//解码的时长
	private OnDecodeTimingListener timingListener; //解碼用

    private OnWaveDataListener onWaveDataListener;


    private DatabaseOpr db;

    private final A91List a91List = new A91List();//a91列表

	
	// JS8CALL
	private final Handler js8Handler = new Handler(Looper.getMainLooper());
	private volatile boolean js8DecodeRunning = false;
    private final java.util.concurrent.atomic.AtomicLong js8Generation = new java.util.concurrent.atomic.AtomicLong();
	private Runnable js8DecodeTask;
	// JS8CALL
	


    //static {
        //System.loadLibrary("ft8cn");
    //}

    public interface OnWaveDataListener {
        void captureSlot(int duration, int checkpointMs, OnGetVoiceDataDone onCheckpoint,
                         OnGetVoiceDataDone onDone);
    }

    public FT8SignalListener(DatabaseOpr db, OnFt8Listen onFt8Listen) {
        //this.hamRecorder = hamRecorder;
        this.onFt8Listen = onFt8Listen;
        this.db = db;
    }

    public synchronized void startListen() {
        if (listening || GeneralVariables.phoneMode) return;
        listening = true;
        restartTimer();
        if (GeneralVariables.js8call) startJs8SlidingDecode();
    }

    /** Discard work captured for an obsolete radio session or frequency. */
    public void invalidateDsp() {
        dspWorker.invalidate();
        if (onFt8Listen != null) onFt8Listen.onEarlyDecode(new ArrayList<>());
    }

    public synchronized void stopListen() {
        listening = false;
        timerGeneration.incrementAndGet();
        cancelNextCapture();
        invalidateDsp();
        if (js8DecodeRunning) stopJs8SlidingDecode();
    }

    /** Permanently release the listener after its owner is destroyed. */
    public void close() {
        stopListen();
        dspWorker.close();
    }

    public boolean isListening() {
        return listening;
    }

    public int time_Offset() {
        return UtcTimer.delay;
    }

    private void captureSlot(long utc, long ticket, long slot, boolean scheduledFt4) {
        if (timerGeneration.get() != ticket || !slotCaptureGate.claim(ticket, utc, slot)) return;
        LogExt.d(TAG, "Receive capture " + UtcTimer.getTimeStr(utc));
        GeneralVariables.ft8TransmitSignal.mutableSequential.postValue(
                GeneralVariables.ft8TransmitSignal.sequential);

        // Reserve time after capture for decode and preparation for the next slot.
        int duration = (int) slot - (scheduledFt4 ? 1600 : 1200);
        final long recordedBand = GeneralVariables.band;
        if (onWaveDataListener == null) return;

        long captureGeneration = dspWorker.generation();
        BooleanSupplier slotIsCurrent = () -> timerGeneration.get() == ticket
                && dspWorker.isCurrent(captureGeneration)
                && GeneralVariables.isFT4 == scheduledFt4
                && GeneralVariables.band == recordedBand;
        if (scheduledFt4 || onFt8Listen == null || GeneralVariables.ft8TransmitSignal.isTransmitting()) {
            onWaveDataListener.captureSlot(duration, 0, null, data -> {
                if (slotIsCurrent.getAsBoolean()) decodeFt8(utc, data);
            });
            return;
        }

        AtomicBoolean finalCaptureReady = new AtomicBoolean();
        long earlyDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(duration - 500);
        BooleanSupplier canPreview = () -> slotIsCurrent.getAsBoolean()
                && !finalCaptureReady.get()
                && System.nanoTime() < earlyDeadline
                && !GeneralVariables.ft8TransmitSignal.isTransmitting();
        onWaveDataListener.captureSlot(duration, FT8_EARLY_CAPTURE_MS,
                snapshot -> decodeEarlyFt8(utc, recordedBand, snapshot, canPreview),
                data -> {
                    finalCaptureReady.set(true);
                    if (slotIsCurrent.getAsBoolean()) decodeFt8(utc, data);
                });
    }

    private void decodeEarlyFt8(long utc, long band, float[] snapshot, BooleanSupplier canPreview) {
        if (!canPreview.getAsBoolean()) return;
        dspWorker.submit(ticket -> {
            if (!canPreview.getAsBoolean()) return;
            ArrayList<Ft8Message> messages;
            Trace.beginSection("FT8YL FT8 early decode");
            try {
                messages = runDecode(snapshot, utc, false, false, band, FT8_FAST_DECODE);
            } finally {
                Trace.endSection();
            }
            if (!messages.isEmpty()) {
                mainHandler.post(() -> {
                    if (!canPreview.getAsBoolean()) return;
                    LogExt.d(TAG, "FT8 early rows: " + messages.size());
                    onFt8Listen.onEarlyDecode(messages);
                    mainHandler.postDelayed(() -> {
                        if (dspWorker.isCurrent(ticket)) onFt8Listen.onEarlyDecode(new ArrayList<>());
                    }, 3500);
                });
            }
        }, false);
    }

    public void decodeFt8(long utc, float[] voiceData) {
        if (GeneralVariables.phoneMode) return;

        //此处是测试用代码-------------------------
//        String fileName = getCacheFileName("test_01.wav");
//        Log.e(TAG, "onClick: fileName:" + fileName);
//        WaveFileReader reader = new WaveFileReader(fileName);
//        int data[][] = reader.getData();
        //----------------------------------------------------------
		
	    
		
		LogExt.d(TAG , instanceId+" decodeFt8" + UtcTimer.getTimeStr(UtcTimer.getSystemTime()) );
        final boolean ft4 = GeneralVariables.isFT4;
        final long band = GeneralVariables.band;
        final int decodeMode = GeneralVariables.deepDecodeMode;
        final long captureTimerGeneration = timerGeneration.get();
        dspWorker.submit(ticket -> {
            if (!dspWorker.isCurrent(ticket) || timerGeneration.get() != captureTimerGeneration
                    || GeneralVariables.isFT4 != ft4 || GeneralVariables.band != band) return;
                long time = System.currentTimeMillis();
                if (onFt8Listen != null) {
                    onFt8Listen.beforeListen(utc);
                }

//                float[] tempData = ints2floats(data);


                ///读入音频数据，并做预处理
                //其实这种方式要注意一个问题，在一个周期之内，必须解码完毕，否则新的解码又要开始了
				/*
                long ft8Decoder = InitDecoder(utc, FT8Common.SAMPLE_RATE
                        , voiceData.length, true);
//                        , tempData.length, true);
                DecoderMonitorPressFloat(voiceData, ft8Decoder);//读入音频数据
//                DecoderMonitorPressFloat(tempData, ft8Decoder);//读入音频数据

				
                ArrayList<Ft8Message> allMsg = new ArrayList<>();
//                ArrayList<Ft8Message> msgs = runDecode(utc, voiceData,false);
                ArrayList<Ft8Message> msgs = runDecode(ft8Decoder, utc, false);
				*/
				
				
				//playVoiceData(voiceData);  // 非同步播放可放到 thread 裡
				
				ArrayList<Ft8Message> allMsg = new ArrayList<>();
				ArrayList<Ft8Message> msgs;
                Trace.beginSection(ft4 ? "FT8YL FT4 decode" : "FT8YL FT8 decode");
                try {
                    msgs = runDecode(voiceData, utc, false, ft4, band, decodeMode);
                } finally {
                    Trace.endSection();
                }
				//runDecode(voiceData, utc, false);
				
				
                if (!dspWorker.isCurrent(ticket) || timerGeneration.get() != captureTimerGeneration
                        || GeneralVariables.isFT4 != ft4 || GeneralVariables.band != band) return;
                addMsgToList(allMsg, msgs);
                if (msgs.isEmpty()) {
                    double energy = 0;
                    for (float sample : voiceData) energy += sample * sample;
                    double rms = Math.sqrt(energy / Math.max(1, voiceData.length));
                    LogExt.d(TAG, "No decode for " + UtcTimer.getTimeStr(utc)
                            + ", samples=" + voiceData.length + ", RMS=" + rms);
                }
                long timeSec = System.currentTimeMillis() - time;
                //decodeTimeSec.postValue(timeSec);//解碼耗時
				//decodeDurationMs.postValue(timeSec);
				if (timingListener != null) {
					timingListener.onDecodeFinished(timeSec);
				}
				
                if (onFt8Listen != null) {
                    onFt8Listen.afterDecode(utc, averageOffset(allMsg), UtcTimer.sequential(utc), msgs, false);
                }


				//不需要深度解碼了
				/*
                if (GeneralVariables.deepDecodeMode && false) {//进入深度解码模式
                    //float[] newSignal=tempData;
                    msgs = runDecode(voiceData, utc, true);
                    addMsgToList(allMsg, msgs);
                    timeSec = System.currentTimeMillis() - time;
                    decodeTimeSec.postValue(timeSec);//解码耗时
                    if (onFt8Listen != null) {
                        onFt8Listen.afterDecode(utc, averageOffset(allMsg), UtcTimer.sequential(utc), msgs, true);
                    }

                    do {
                        if (timeSec > FT8Common.DEEP_DECODE_TIMEOUT) break;//此处做超时检测，超过一定时间(7秒)，就不做减码操作了
                        //减去解码的信号

                        //再做一次解码
                        msgs = runDecode(voiceData, utc, true);
                        addMsgToList(allMsg, msgs);
                        timeSec = System.currentTimeMillis() - time;
                        decodeTimeSec.postValue(timeSec);//解码耗时
                        if (onFt8Listen != null) {
                            onFt8Listen.afterDecode(utc, averageOffset(allMsg), UtcTimer.sequential(utc), msgs, true);
                        }

                    } while (msgs.size() > 0 );

                }
				*/
                //移到finalize() 方法中调用了
                // remark by bv6lc DeleteDecoder(ft8Decoder);

                Log.d(TAG, String.format("解码耗时:%d毫秒", System.currentTimeMillis() - time));

        }, true);
    }


	// 原來的解碼程式
	/*
    private ArrayList<Ft8Message> runDecode_OLD(long ft8Decoder, long utc, boolean isDeep) {
        ArrayList<Ft8Message> ft8Messages = new ArrayList<>();
        Ft8Message ft8Message = new Ft8Message(FT8Common.FT8_MODE);

		LogExt.d(TAG , "runDecode");
		
        ft8Message.utcTime = utc;
        ft8Message.band = GeneralVariables.band;
        a91List.clear();
        setDecodeMode(ft8Decoder, isDeep);//设置迭代次数,isDeep==true，迭代次数增加

        int num_candidates = DecoderFt8FindSync(ft8Decoder);//最多120个
        //long startTime = System.currentTimeMillis();
        for (int idx = 0; idx < num_candidates; ++idx) {
			
            //todo 应当做一下超时计算
            try {//做一下解码失败保护
                if (DecoderFt8Analysis(idx, ft8Decoder, ft8Message)) {
					LogExt.d(TAG , "idx="+idx+"/"+num_candidates);
                    if (ft8Message.isValid) {
						
                        Ft8Message msg = new Ft8Message(ft8Message);//此处使用msg，是因为有的哈希呼号会把<...>替换掉
                        byte[] a91 = DecoderGetA91(ft8Decoder);
                        a91List.add(a91, ft8Message.freq_hz, ft8Message.time_sec);

                        if (checkMessageSame(ft8Messages, msg)) {
                            continue;
                        }

                        msg.isWeakSignal = isDeep;//是不是弱信号
						
						msg.printAllFields();
						
                        ft8Messages.add(msg);

                    }
					else
					{
						LogExt.d(TAG , "Not Valid!!");
					}
                }
            } catch (Exception e) {
                Log.e(TAG, "run: " + e.getMessage());
            }

        }


        return ft8Messages;
    }
	*/
	
	// 新的解碼程式
    //private ArrayList<Ft8Message> runDecode(long ft8Decoder, long utc, boolean isDeep) {
	private ArrayList<Ft8Message> runDecode(float[] voiceData, long utc, boolean isDeep, boolean ft4, long band, int decodeMode) {	
        ArrayList<Ft8Message> ft8Messages = new ArrayList<>();
        Ft8Message ft8Message = new Ft8Message(FT8Common.FT8_MODE);

		LogExt.d(TAG , "runDecode New---------------------");
		
		
		//long time = System.currentTimeMillis();
		
		String[] output = new String[50]; // 假設最多解出 50 筆
		
		//LogExt.d(TAG , "decodeFromVoice="+decodeFromVoice(voiceData,output,50));
		//Ft8DecodedMessage[] messages = decodeFromVoice(voiceData,output,50);// 104
		//Ft8DecodedMessage[] messages = decodeFromVoice(voiceData,output,150);// 113
		
		int bufBytes = voiceData.length * 4;
        if (ft8Buffer == null || ft8Buffer.capacity() != bufBytes)
            ft8Buffer = ByteBuffer.allocateDirect(bufBytes).order(ByteOrder.nativeOrder());
        ByteBuffer buf = ft8Buffer;
        buf.clear();
        buf.asFloatBuffer().put(voiceData);
		
		
		//Ft8DecodedMessage[] messages = Ft8DecodedMessage.decodeFromVoice(voiceData,output,150);// 113
		//Ft8DecodedMessage[] messages = Ft8DecodedMessage.decodeFromVoice(buf,256,GeneralVariables.deepDecodeMode);// 113->150, decodeFromVoice
		
		
		LogExt.i(TAG, "Ft8DecodedMessage[] messages = decodeFromVoice(voiceData,output,50);"+GeneralVariables.deepDecodeMode);
		
		Ft8DecodedMessage[] messages;
        Trace.beginSection("FT8YL native decode");
        try {
            messages = Ft8DecodedMessage.decodeFromVoice(buf, 256, decodeMode, ft4);
        } finally {
            Trace.endSection();
        }
		
		
		
		/*
		LogExt.d(TAG, String.format("AAAAA Hash 10 ,%d %d", FT8Package.getHash10("AAAAA"),Ft8DecodedMessage.computeHashes("AAAAA")[2]  ));
		LogExt.d(TAG, String.format("AAAAA Hash 12 ,%d %d", FT8Package.getHash12("AAAAA"),Ft8DecodedMessage.computeHashes("AAAAA")[1]  ));
		LogExt.d(TAG, String.format("AAAAA Hash 22 ,%d %d", FT8Package.getHash22("AAAAA"),Ft8DecodedMessage.computeHashes("AAAAA")[0]  ));
		LogExt.d(TAG, String.format("BBBBB Hash 10 ,%d %d", FT8Package.getHash10("BBBBB"),Ft8DecodedMessage.computeHashes("BBBBB")[2]  ));
		LogExt.d(TAG, String.format("BBBBB Hash 12 ,%d %d", FT8Package.getHash12("BBBBB"),Ft8DecodedMessage.computeHashes("BBBBB")[1]  ));
		LogExt.d(TAG, String.format("BBBBB Hash 22 ,%d %d", FT8Package.getHash22("BBBBB"),Ft8DecodedMessage.computeHashes("BBBBB")[0]  ));
		LogExt.d(TAG, String.format("CCCCC Hash 10 ,%d %d", FT8Package.getHash10("CCCCC"),Ft8DecodedMessage.computeHashes("CCCCC")[2]  ));
		LogExt.d(TAG, String.format("CCCCC Hash 12 ,%d %d", FT8Package.getHash12("CCCCC"),Ft8DecodedMessage.computeHashes("CCCCC")[1]  ));
		LogExt.d(TAG, String.format("CCCCC Hash 22 ,%d %d", FT8Package.getHash22("CCCCC"),Ft8DecodedMessage.computeHashes("CCCCC")[0]  ));
		LogExt.d(TAG, String.format("ABCDE Hash 10 ,%d %d", FT8Package.getHash10("ABCDE"),Ft8DecodedMessage.computeHashes("ABCDE")[2]  ));
		LogExt.d(TAG, String.format("ABCDE Hash 12 ,%d %d", FT8Package.getHash12("ABCDE"),Ft8DecodedMessage.computeHashes("ABCDE")[1]  ));
		LogExt.d(TAG, String.format("ABCDE Hash 22 ,%d %d", FT8Package.getHash22("ABCDE") ,Ft8DecodedMessage.computeHashes("ABCDE")[0] ));
		*/

		

        ft8Message.utcTime = utc;
        ft8Message.band = band;
		ft8Message.isValid=true;
		ft8Message.callsignFrom="";
		ft8Message.callsignTo="";
		
		
		
        a91List.clear();
		
		
		for (Ft8DecodedMessage msg : messages) {
			
			Ft8Message newmsg = new Ft8Message(ft8Message);//此处使用msg，是因为有的哈希呼号会把<...>替换掉
			LogExt.i(TAG,  " ➡️ " +msg.callsignTo + " "+ msg.callsignFrom + " "+msg.maidenGrid+" SNR:" + msg.snr + " I3:"+ msg.i3 + " N3:"+msg.n3 +" Time:"+msg.time_sec+ " "+GeneralVariables.myCallsign);
			//Ft8Message newmsg = new Ft8Message(2,0,msg.callTo,msg.callFrom,msg.grid);
			
			newmsg.callsignFrom=msg.callsignFrom;
			
			if( msg.callsignFrom != null && msg.callsignFrom.equalsIgnoreCase(GeneralVariables.myCallsign) ) // 我自己的呼叫不列入
				continue;
			
			newmsg.callsignTo=msg.callsignTo;
			newmsg.maidenGrid=msg.maidenGrid;
			newmsg.extraInfo=msg.maidenGrid;
			newmsg.signalFormat=ft4 ? FT8Common.FT4_MODE : FT8Common.FT8_MODE ;
			
			
			newmsg.snr=msg.snr;
			newmsg.i3=msg.i3;
			newmsg.n3=msg.n3;
			//newmsg.utcTime=utc;
			//newmsg.isValid=true;
			
			newmsg.time_sec=msg.time_sec;
			newmsg.freq_hz=msg.freq_hz;
			
			newmsg.isValid=true;
			
			//newmsg.printAllFields();
			
			ft8Messages.add(newmsg);
		}
		
		
		//Ft8Message msg = new Ft8Message(2,0,"CQ","BV6LC","PL05");
		//public Ft8Message(String callTo, String callFrom, String extraInfo) {
		
		//ft8Messages.add(msg);
		if(1+1==2)
			return ft8Messages;
		
		
        
		// 先暫時不設定 setDecodeMode(ft8Decoder, isDeep);//设置迭代次数,isDeep==true，迭代次数增加

		/*
        int num_candidates = DecoderFt8FindSync(voiceData);//最多120个
        long startTime = System.currentTimeMillis();
        for (int idx = 0; idx < num_candidates; ++idx) {
			
            //todo 应当做一下超时计算
            try {//做一下解码失败保护
				
                if (DecoderFt8Analysis(idx, voiceData, ft8Message)) {
					LogExt.d(TAG , "idx="+idx+"/"+num_candidates);
                    if (ft8Message.isValid) {
						
                        //Ft8Message msg = new Ft8Message(ft8Message);//此处使用msg，是因为有的哈希呼号会把<...>替换掉
                        //byte[] a91 = DecoderGetA91(ft8Decoder);
                        a91List.add(a91, ft8Message.freq_hz, ft8Message.time_sec);

                        if (checkMessageSame(ft8Messages, msg)) {
                            continue;
                        }

                        msg.isWeakSignal = isDeep;//是不是弱信号
						
						msg.printAllFields();
						
                        ft8Messages.add(msg);

                    }
					else
					{
						LogExt.d(TAG , "Not Valid!!");
					}
                }
            } catch (Exception e) {
                Log.e(TAG, "run: " + e.getMessage());
            }

        }
		

        return ft8Messages;
		*/
		return ft8Messages;
    }
	
	
	//private ArrayList<Ft8Message> runDecodejs8(float[] voiceData, long utc, boolean isDeep) {	
	private Js8DecodedMessage runDecodejs8(float[] voiceData, long utc, boolean isDeep) {	
        

		
		LogExt.d(TAG+"_JS8" , "runDecode JS8---------------------");
		
		
		String[] output = new String[50]; // 假設最多解出 50 筆
		
		int bufBytes = voiceData.length * 4;
        if (js8Buffer == null || js8Buffer.capacity() != bufBytes)
            js8Buffer = ByteBuffer.allocateDirect(bufBytes).order(ByteOrder.nativeOrder());
        ByteBuffer buf = js8Buffer;
        buf.clear();
        buf.asFloatBuffer().put(voiceData);

		LogExt.i(TAG+"_JS8" , "JS8 DecodedMessage[] messages = decodeFromVoice(voiceData,output,50);"+GeneralVariables.deepDecodeMode);
		
		
		//Ft8DecodedMessage[] messages=null;
		//Ft8DecodedMessage[] messages = Js8DecodedMessage.decodeFromVoice(buf,256,GeneralVariables.deepDecodeMode,GeneralVariables.isFT4);// 113->150, decodeFromVoice
		Js8DecodedMessage messages;
        Trace.beginSection("FT8YL JS8 native decode");
        try {
            messages = Js8DecodedMessage.decodeFromVoice(buf);
        } finally {
            Trace.endSection();
        }
		LogExt.d(TAG+"_JS8" , "runDecode JS8----------------- ok----");
		
		return messages;
		

        
    }
	
	
	

    /**
     * 计算平均时间偏移值
     *
     * @param messages 消息列表
     * @return 偏移值
     */
    private float averageOffset(ArrayList<Ft8Message> messages) {
        if (messages.size() == 0) return 0f;
        float dt = 0;
        //int dtAverage = 0;
        for (Ft8Message msg : messages) {
            dt += msg.time_sec;
        }
        return dt / messages.size();
    }

    /**
     * 把消息添加到列表中
     *
     * @param allMsg 消息列表
     * @param newMsg 新的消息
     */
    private void addMsgToList(ArrayList<Ft8Message> allMsg, ArrayList<Ft8Message> newMsg) {
		LogExt.d(TAG  , "addMsgToList");
        // Native deep decoding may return the same message at successive search
        // offsets. Keep the first result: later duplicates have progressively
        // shifted timestamps and otherwise bias the displayed time delta.
        for (int i = 0; i < newMsg.size(); i++) {
			
			Ft8Message msg=newMsg.get(i);
			//LogExt.d(TAG , "To:String:"+msg.toString() );
			//LogExt.d(TAG , "getMessageText():"+msg.getMessageText() );
			//LogExt.d(TAG , "Modi:"+msg.getModifier() );
			
			
			
			
            if (checkMessageSame(allMsg, newMsg.get(i))) {
                newMsg.remove(i--);
            } else {
				
				
				
				
                allMsg.add(newMsg.get(i));
            }
        }
    }

    /**
     * 检查消息列表里同样的内容是否存在
     *
     * @param ft8Messages 消息列表
     * @param ft8Message  消息
     * @return boolean
     */
    private boolean checkMessageSame(ArrayList<Ft8Message> ft8Messages, Ft8Message ft8Message) {
        for (Ft8Message msg : ft8Messages) {
            if (msg.getMessageText().equals(ft8Message.getMessageText())) {
                if (msg.snr < ft8Message.snr) {
                    msg.snr = ft8Message.snr;
                }
                return true;
            }
        }
        return false;
    }

    public OnWaveDataListener getOnWaveDataListener() {
        return onWaveDataListener;
    }

    public void setOnWaveDataListener(OnWaveDataListener onWaveDataListener) {
        this.onWaveDataListener = onWaveDataListener;
    }


    public String getCacheFileName(String fileName) {
        return GeneralVariables.getMainContext().getCacheDir() + "/" + fileName;
    }

    public float[] ints2floats(int data[][]) {
        float temp[] = new float[data[0].length];
        for (int i = 0; i < data[0].length; i++) {
            temp[i] = data[0][i] / 32768.0f;
        }
        return temp;
    }

    public int[] floats2ints(float data[]) {
        int temp[] = new int[data.length];
        for (int i = 0; i < data.length; i++) {
            temp[i] = (int) (data[i] * 32767.0f);
        }
        return temp;
    }

    public synchronized void restartTimer() {
        if (GeneralVariables.phoneMode) return;
        long ticket = timerGeneration.incrementAndGet();
        cancelNextCapture();
        invalidateDsp();
        slotCaptureGate.reset(ticket);
        if (!listening) return;

        boolean ft4 = GeneralVariables.isFT4;
        long slotLength = ft4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND
                : FT8Common.FT8_SLOT_TIME_MILLISECOND;
        int captureOffset = ft4 ? 0 : 500;
        long maxLateness = ft4 ? 100 : 200;
        long now = UtcTimer.getSystemTime();
        long slotUtc = now - Math.floorMod(now, slotLength);
        if (now - (slotUtc + captureOffset) > maxLateness) slotUtc += slotLength;
        scheduleCapture(ticket, ft4, slotLength, captureOffset, maxLateness, slotUtc);
    }

    private void cancelNextCapture() {
        if (nextCapture != null) {
            mainHandler.removeCallbacks(nextCapture);
            nextCapture = null;
        }
    }

    private synchronized void scheduleCapture(long ticket, boolean ft4, long slotLength,
            int captureOffset, long maxLateness, long slotUtc) {
        if (ticket != timerGeneration.get() || !listening || ft4 != GeneralVariables.isFT4) return;
        long captureUtc = slotUtc + captureOffset;
        nextCapture = () -> {
            if (ticket != timerGeneration.get() || !listening || ft4 != GeneralVariables.isFT4) return;
            long now = UtcTimer.getSystemTime();
            if (now < captureUtc) {
                // Correct for a clock adjustment after the callback was posted.
                scheduleCapture(ticket, ft4, slotLength, captureOffset, maxLateness, slotUtc);
                return;
            }

            long latestSlotUtc = now - Math.floorMod(now - captureOffset, slotLength) - captureOffset;
            long targetSlotUtc = Math.max(slotUtc, latestSlotUtc);
            if (now - (targetSlotUtc + captureOffset) <= maxLateness) {
                captureSlot(targetSlotUtc, ticket, slotLength, ft4);
            } else {
                LogExt.d(TAG, "Receive capture too late for " + UtcTimer.getTimeStr(targetSlotUtc));
            }
            scheduleCapture(ticket, ft4, slotLength, captureOffset, maxLateness, targetSlotUtc + slotLength);
        };
        mainHandler.postDelayed(nextCapture, Math.max(0, captureUtc - UtcTimer.getSystemTime()));
    }
	
	// 解碼JS8
	public void startJs8SlidingDecode() {
        if (GeneralVariables.phoneMode) return;
		if (js8DecodeRunning) return;
		js8DecodeRunning = true;
        final long js8Ticket = js8Generation.incrementAndGet();


		LogExt.d(TAG+"_JS8", "startJs8SlidingDecode");
		
		js8DecodeTask = new Runnable() {
			@Override
			public void run() {
				LogExt.d(TAG+"_JS8", "startJs8SlidingDecode-Run");
				if (!js8DecodeRunning) return;

				LogExt.d(TAG+"_JS8", "onWaveDataListener=" + onWaveDataListener==null ? "NULL" : "Not Null");
                if (onWaveDataListener != null) {
                    dspWorker.submit(ticket -> {
                        if (!js8DecodeRunning || js8Generation.get() != js8Ticket || !dspWorker.isCurrent(ticket) || GeneralVariables.hamRecorder == null) return;
                        float[] latest = GeneralVariables.hamRecorder.getLatestAudioSegment(13);
                        if (latest == null) return;
                        Js8DecodedMessage message = runDecodejs8(latest, System.currentTimeMillis(), false);
                        if (js8DecodeRunning && js8Generation.get() == js8Ticket && dspWorker.isCurrent(ticket) && message != null)
                            LogExt.d(TAG + "JS8", message.getMessageText());
                    }, false);
                }

				js8Handler.postDelayed(this, 1000); // 每秒解一次
			}
		};

		js8Handler.post(js8DecodeTask);
	}

	public void stopJs8SlidingDecode() {
		js8DecodeRunning = false;
        js8Generation.incrementAndGet();
		js8Handler.removeCallbacks(js8DecodeTask);
	}
	
	
	
	// Test
	private void playVoiceData(float[] data) {
		int sampleRate = 12000;
		int bufferSize = data.length * 2; // 16-bit PCM → 2 bytes/sample

		AudioTrack audioTrack = new AudioTrack(
			AudioManager.STREAM_MUSIC,
			sampleRate,
			AudioFormat.CHANNEL_OUT_MONO,
			AudioFormat.ENCODING_PCM_16BIT,
			bufferSize,
			AudioTrack.MODE_STREAM
		);

		short[] pcmData = new short[data.length];
		for (int i = 0; i < data.length; i++) {
			// 將 float -1.0 ~ 1.0 轉為 short
			pcmData[i] = (short) (Math.max(-1f, Math.min(1f, data[i])) * Short.MAX_VALUE);
		}

		audioTrack.play();
		audioTrack.write(pcmData, 0, pcmData.length);
	}
	// Test
	
	
	public interface OnDecodeTimingListener {
		void onDecodeFinished(long costMs);
	}
	public void setOnDecodeTimingListener(OnDecodeTimingListener l) {
		this.timingListener = l;
	}

	
}
