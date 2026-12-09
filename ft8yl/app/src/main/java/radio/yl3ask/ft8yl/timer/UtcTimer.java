package radio.yl3ask.ft8yl.timer;
/**
 * UTC slot timing for FT8/FT4: an instance fires its callback at the start of each period
 * (15 s, 7.5 s, or 1 s for the clock display), and static helpers format and sync UTC time.
 *
 * @author BG7YOZ
 */

import android.annotation.SuppressLint;

import org.apache.commons.net.ntp.NTPUDPClient;
import org.apache.commons.net.ntp.TimeInfo;

import java.io.IOException;
import java.net.InetAddress;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;


import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.FT8Common;

import radio.yl3ask.ft8yl.LogExt;
import java.util.UUID;

public class UtcTimer {
	private static final String TAG = "UtcTimer";
	private final String instanceId = UUID.randomUUID().toString().substring(0, 6);
	
    private final int periodMs; // 週期（毫秒為單位）
    private final OnUtcTimer onUtcTimer;


    public static int delay = 0;		//时钟总的延时，（毫秒）
	public static int total_delay = 0;	//總體時間延遲(包含分鐘)，（毫秒）
    private volatile boolean running = false;

    private final Timer secTimer = new Timer();
	
	// 新增這行：給 syncTime 用的 thread pool
	private static final ExecutorService ntpThreadPool = Executors.newCachedThreadPool();
	
    private final ExecutorService threadPool = new ThreadPoolExecutor(
        2, 2, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(100)
    );
	
	// SimpleDateFormat is not thread-safe; QSO dates are formatted from TX, decode and HTTP threads.
	private static String fmt(SimpleDateFormat format, Date date) {
		synchronized (format) { return format.format(date); }
	}
	private static final SimpleDateFormat sdf_yyyyMMdd = new SimpleDateFormat("yyyyMMdd");
	private static final SimpleDateFormat sdf_HHmmss = new SimpleDateFormat("HHmmss");
	private static final SimpleDateFormat sdf_HHmmss_phone_timezone = new SimpleDateFormat("HHmmss");
	private static final SimpleDateFormat sdf_HH_mm_ss = new SimpleDateFormat("HH:mm:ss");
	private static final SimpleDateFormat sdf_yyyyMMdd_HHmmss = new SimpleDateFormat("yyyyMMdd-HHmmss");
	private static final SimpleDateFormat sdf_fullDatetime = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
	// 正確放在 static 區塊內，這樣才合法
	static {
		TimeZone UtcTimeZone =TimeZone.getTimeZone("GMT");
		TimeZone currentTimeZone = TimeZone.getDefault();
		
		sdf_yyyyMMdd.setTimeZone(UtcTimeZone);
		sdf_HHmmss.setTimeZone(UtcTimeZone);
		sdf_HHmmss_phone_timezone.setTimeZone(currentTimeZone);
		
		sdf_HH_mm_ss.setTimeZone(UtcTimeZone);
		sdf_yyyyMMdd_HHmmss.setTimeZone(UtcTimeZone);
		sdf_fullDatetime.setTimeZone(UtcTimeZone);
	}
	
	
	
	

    /**
     * 类方法。获得UTC时间的字符串表示结果。
     *
     * @param time 时间。
     * @return String 以字符串方式显示UTC时间。
     */
    public static String getTimeStr(long time) {
        return "UTC : " + formatUtcTime(time);
    }

    @SuppressLint("DefaultLocale")
    public static String formatUtcTime(long time) {
        long curtime = time / 1000;
        long hour = ((curtime) / (60 * 60)) % 24;//小时
        long sec = (curtime) % 60;//秒
        long min = ((curtime) % 3600) / 60;//分
        return String.format("%02d:%02d:%02d", hour, min, sec);
    }

    /**
     * 以HHMMSS格式显示UTC时间
     *
     * @param time
     * @return
     */
    @SuppressLint("DefaultLocale")
    public static String getTimeHHMMSS(long time) {
        long curtime = time / 1000;
        long hour = ((curtime) / (60 * 60)) % 24;//小时
        long sec = (curtime) % 60;//秒
        long min = ((curtime) % 3600) / 60;//分
        return String.format("%02d%02d%02d", hour, min, sec);
    }

    public static String getYYYYMMDD(long time) {
        //@SuppressLint("SimpleDateFormat")
        //SimpleDateFormat simpleDateFormat = new SimpleDateFormat("yyyyMMdd");
        //sdf_yyyyMMdd.setTimeZone(TimeZone.getTimeZone("GMT"));
        return fmt(sdf_yyyyMMdd, new Date(time));
    }

    public static String getDatetimeStr(long time) {
        //@SuppressLint("SimpleDateFormat")
        //SimpleDateFormat simpleDateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        //sdf_fullDatetime.setTimeZone(TimeZone.getTimeZone("GMT"));
        return fmt(sdf_fullDatetime, new Date(time));
    }

    public static String getDatetimeYYYYMMDD_HHMMSS(long time) {
        //@SuppressLint("SimpleDateFormat")
        //SimpleDateFormat simpleDateFormat = new SimpleDateFormat("yyyyMMdd-HHmmss");
        //sdf_yyyyMMdd_HHmmss.setTimeZone(TimeZone.getTimeZone("GMT"));
        return fmt(sdf_yyyyMMdd_HHmmss, new Date(time));
    }

    /**
     * Fires {@code onUtcTimer} at the start of every UTC period of {@code periodMs} once started.
     * Polls every 10 ms; callbacks run on a small pool so a slow one cannot delay the next.
     */
    public UtcTimer(int periodMs, OnUtcTimer onUtcTimer) {
        this.periodMs = periodMs;
        this.onUtcTimer = onUtcTimer;
        secTimer.schedule(secTask(), 0, 10);
    }

    private TimerTask secTask() {
        return new TimerTask() {
            // Slot seen on the previous poll. Polls are 10 ms apart plus scheduling lag, so fire on
            // the first poll of a new slot instead of requiring one to land in the first 10 ms.
            private long lastSlot = Long.MIN_VALUE;
            @Override
            public void run() {
                long now = getSystemTime();
                long slot = now / periodMs;
                boolean newSlot = lastSlot != Long.MIN_VALUE && slot != lastSlot;
                lastSlot = slot;
                // A slot that began before start(), or long before a delayed poll, is not fired late.
                if (!running || !newSlot || now % periodMs >= Math.min(1000, periodMs / 2)) return;
                threadPool.execute(() -> {
                    if (periodMs != 1000)
                        LogExt.d(TAG, " Timer :" + instanceId + " " + periodMs + " fired");
                    onUtcTimer.doOnSecTimer(now);
                });
            }
        };
    }

    public void start() {
        running = true;
    }

    /** Stops the timer for good; build a new one to restart. */
    public void stop() {
        running = false;
        secTimer.cancel();
        threadPool.shutdownNow();
    }

    /**
     * 根据UTC时间计算时序
     *
     * @param utc UTC时间
     * @return 时序:0,1
     */
    public static int sequential(long utc) {
        //return (int) ((((utc) / 1000) / 15) % 2);
		
		int slotDurationMs = GeneralVariables.isFT4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND; // FT4: 7.5s 可近似取整為 7
		long adjustedUtc = utc + 50;
		
		/*
		LogExt.d("UtcTimer", String.format(
			"Mode=%s slot=%d seq=%d offset=%d",
			GeneralVariables.isFT4 ? "FT4" : "FT8",
			slotDurationMs,
			(int)((utc / slotDurationMs) % 2),
			utc % slotDurationMs
		));*/
		
		
		
		//return (int) ((utc / slotDurationMs) % 2);
		return (int) ((adjustedUtc / slotDurationMs) % 2);

    }

    public static int getNowSequential() {
        return sequential(getSystemTime());
    }

    public static long getSystemTime() {
		
        return total_delay + System.currentTimeMillis();
    }

    /**
     * 使用微软的时间服务器同步时间
     */
   public static void syncTime(AfterSyncTime afterSyncTime) {
		ntpThreadPool.execute(new Runnable() {
			@Override
			public void run() {
				NTPUDPClient timeClient = new NTPUDPClient();
				timeClient.setDefaultTimeout(5000);  // 設定timeout 5秒，避免NTP卡住
				InetAddress inetAddress;
				TimeInfo timeInfo;
				try {
					inetAddress = InetAddress.getByName("time.windows.com");
					timeInfo = timeClient.getTime(inetAddress);
					long serverTime = timeInfo.getMessage().getTransmitTimeStamp().getTime();
					int trueDelay = (int) ((serverTime - System.currentTimeMillis()));

					UtcTimer.total_delay = trueDelay;
					
					int slotDurationMs = GeneralVariables.isFT4
					? FT8Common.FT4_SLOT_TIME_MILLISECOND
					: FT8Common.FT8_SLOT_TIME_MILLISECOND;
					
					UtcTimer.delay = trueDelay % slotDurationMs;

					long localTime = System.currentTimeMillis();
					String serverTimeStr = fmt(sdf_HH_mm_ss, new Date(serverTime));
					String localTimeStr = fmt(sdf_HH_mm_ss, new Date(localTime));

					android.util.Log.d(TAG, "NTP Server Time (UTC): " + serverTimeStr);
					android.util.Log.d(TAG, "Local Device Time (UTC): " + localTimeStr);
					android.util.Log.d(TAG, "Time Difference (ms): " + (serverTime - localTime));

					if (afterSyncTime != null) {
						afterSyncTime.doAfterSyncTimer(trueDelay);
					}
				} catch (IOException e) {
					if (afterSyncTime != null) {
						afterSyncTime.syncFailed(e);
					}
				}
			}
		});
	}



	public static void ChgsyncTime(int trueDelay)  // Modify BV6LC
		{
			UtcTimer.delay = trueDelay ;//延迟的周期
		}

    public interface AfterSyncTime {
        void doAfterSyncTimer(int secTime);

        void syncFailed(IOException e);
    }
	
	public static void setTotalDelay(int delay) {
			total_delay=delay;
	}	
	
	public static String getGPSTimeStr() {
        // 取得目前時間 + 延後秒數（單位為毫秒）
        long nowWithDelay = System.currentTimeMillis() + total_delay ; //本來乘1000L好像錯了 (由delay改成total_delay，避免分鐘差太多)
		// 轉成 Date
        Date delayedDate = new Date(nowWithDelay);
		
		// 格式化成 HHmmss
        //SimpleDateFormat formatter = new SimpleDateFormat("HHmmss");
		android.util.Log.d(TAG, "---------A:" + fmt(sdf_HHmmss_phone_timezone, delayedDate));
		
		
        return fmt(sdf_HHmmss_phone_timezone, delayedDate);
		
    }
	
}
