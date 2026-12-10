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
	
    private final int periodMs; // period in ms
    private final OnUtcTimer onUtcTimer;


    public static int delay = 0;		//total clock offset (ms)
	public static int total_delay = 0;	//total time offset including minutes (ms)
    private volatile boolean running = false;

    private final Timer secTimer = new Timer();
	
	// thread pool for syncTime
	private static final ExecutorService ntpThreadPool = Executors.newCachedThreadPool();
	
    private final ExecutorService threadPool = new ThreadPoolExecutor(
        2, 2, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(100)
    );
	
	// SimpleDateFormat is not thread-safe; QSO dates are formatted from TX, decode and HTTP threads.
	private static String fmt(SimpleDateFormat format, Date date) {
		synchronized (format) { return format.format(date); }
	}
	private static final SimpleDateFormat sdf_yyyyMMdd = new SimpleDateFormat("yyyyMMdd");
	private static final SimpleDateFormat sdf_HHmmss_phone_timezone = new SimpleDateFormat("HHmmss");
	private static final SimpleDateFormat sdf_HH_mm_ss = new SimpleDateFormat("HH:mm:ss");
	private static final SimpleDateFormat sdf_yyyyMMdd_HHmmss = new SimpleDateFormat("yyyyMMdd-HHmmss");
	private static final SimpleDateFormat sdf_fullDatetime = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
	// timezone setup must live in a static block
	static {
		TimeZone UtcTimeZone =TimeZone.getTimeZone("GMT");
		TimeZone currentTimeZone = TimeZone.getDefault();
		
		sdf_yyyyMMdd.setTimeZone(UtcTimeZone);
		sdf_HHmmss_phone_timezone.setTimeZone(currentTimeZone);
		
		sdf_HH_mm_ss.setTimeZone(UtcTimeZone);
		sdf_yyyyMMdd_HHmmss.setTimeZone(UtcTimeZone);
		sdf_fullDatetime.setTimeZone(UtcTimeZone);
	}

    /**
     * Format a UTC time as a string.
     *
     * @param time time
     * @return String UTC time as a string
     */
    public static String getTimeStr(long time) {
        return "UTC : " + formatUtcTime(time);
    }

    @SuppressLint("DefaultLocale")
    public static String formatUtcTime(long time) {
        long curtime = time / 1000;
        long hour = ((curtime) / (60 * 60)) % 24;//hours
        long sec = (curtime) % 60;//seconds
        long min = ((curtime) % 3600) / 60;//minutes
        return String.format("%02d:%02d:%02d", hour, min, sec);
    }

    /**
     * Format UTC time as HHMMSS
     *
     * @param time
     * @return
     */
    @SuppressLint("DefaultLocale")
    public static String getTimeHHMMSS(long time) {
        long curtime = time / 1000;
        long hour = ((curtime) / (60 * 60)) % 24;//hours
        long sec = (curtime) % 60;//seconds
        long min = ((curtime) % 3600) / 60;//minutes
        return String.format("%02d%02d%02d", hour, min, sec);
    }

    public static String getYYYYMMDD(long time) {
        //@SuppressLint("SimpleDateFormat")
        return fmt(sdf_yyyyMMdd, new Date(time));
    }

    public static String getDatetimeStr(long time) {
        //@SuppressLint("SimpleDateFormat")
        return fmt(sdf_fullDatetime, new Date(time));
    }

    public static String getDatetimeYYYYMMDD_HHMMSS(long time) {
        //@SuppressLint("SimpleDateFormat")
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
     * Compute the time slot from UTC time
     *
     * @param utc UTC time
     * @return slot: 0 or 1
     */
    public static int sequential(long utc) {
		
		int slotDurationMs = GeneralVariables.isFT4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND; // FT4: 7.5 s may be rounded to 7
		long adjustedUtc = utc + 50;
		
		/*
		LogExt.d("UtcTimer", String.format(
			"Mode=%s slot=%d seq=%d offset=%d",
			GeneralVariables.isFT4 ? "FT4" : "FT8",
			slotDurationMs,
			(int)((utc / slotDurationMs) % 2),
			utc % slotDurationMs
		));*/

		return (int) ((adjustedUtc / slotDurationMs) % 2);

    }

    public static int getNowSequential() {
        return sequential(getSystemTime());
    }

    public static long getSystemTime() {
		
        return total_delay + System.currentTimeMillis();
    }

    /**
     * Sync time against Microsoft's time server
     */
   public static void syncTime(AfterSyncTime afterSyncTime) {
		ntpThreadPool.execute(new Runnable() {
			@Override
			public void run() {
				NTPUDPClient timeClient = new NTPUDPClient();
				timeClient.setDefaultTimeout(5000);  // 5 s timeout so NTP can't hang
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
			UtcTimer.delay = trueDelay ;//clock offset
		}

    public interface AfterSyncTime {
        void doAfterSyncTimer(int secTime);

        void syncFailed(IOException e);
    }
	
	public static void setTotalDelay(int delay) {
			total_delay=delay;
	}	
	
	public static String getGPSTimeStr() {
        // current time + offset (ms)
        long nowWithDelay = System.currentTimeMillis() + total_delay ; //multiplying by 1000L was wrong; total_delay (not delay) so minute offsets are included
		// to Date
        Date delayedDate = new Date(nowWithDelay);
		
		// format as HHmmss
		android.util.Log.d(TAG, "---------A:" + fmt(sdf_HHmmss_phone_timezone, delayedDate));
		
		
        return fmt(sdf_HHmmss_phone_timezone, delayedDate);
		
    }
	
}
