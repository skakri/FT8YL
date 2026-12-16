package radio.yl3ask.ft8yl.rigs;

import android.util.Log;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import radio.yl3ask.ft8yl.connector.BaseRigConnector;

/** CI-V over the native network transport. One poll belongs to each attached connection. */
abstract class NetworkCivRig extends CivRig {
    private final ScheduledExecutorService commands;
    private final boolean pollFrequency;
    private final long delayMs, periodMs;
    private final Object pollLock = new Object();
    private ScheduledFuture<?> poll;
    private long generation;

    NetworkCivRig(int address, ScheduledExecutorService commands, boolean pollFrequency,
                  long delayMs, long periodMs) {
        setCivAddress(address);
        this.commands = commands;
        this.pollFrequency = pollFrequency;
        this.delayMs = delayMs;
        this.periodMs = periodMs;
    }

    @Override public final boolean isConnected() {
        BaseRigConnector link = getConnector();
        return link != null && link.isConnected();
    }

    @Override protected final int networkAudioSampleRate() { return 12000; }

    @Override public final boolean tuneNetworkReceive(long hz) {
        if (!isConnected()) return false;
        getConnector().sendData(IcomRigConstant.setOperationFrequency(ctrAddress, getCivAddress(), hz));
        readFreqFromRig();
        return true;
    }

    @Override public void readFreqFromRig() {
        BaseRigConnector link = getConnector();
        if (link != null) link.sendData(IcomRigConstant.setReadFreq(ctrAddress, getCivAddress()));
    }

    @Override public final void setUsbModeToRig() {
        BaseRigConnector link = getConnector();
        if (link != null) link.sendData(IcomRigConstant.setOperationDataMode(
                ctrAddress, getCivAddress(), IcomRigConstant.USB));
    }

    @Override public final void setConnector(BaseRigConnector link) {
        synchronized (pollLock) {
            stopPoll();
            super.setConnector(link);
            if (!link.isConnected()) return;
            long ticket = generation;
            poll = commands.scheduleWithFixedDelay(() -> tick(link, ticket), delayMs, periodMs, TimeUnit.MILLISECONDS);
        }
    }

    private void tick(BaseRigConnector link, long ticket) {
        synchronized (pollLock) {
            try {
                if (!current(link, ticket)) return;
                if (!isPttOn()) {
                    // Icom reports dial changes itself. WFSERVER needs an explicit read.
                    if (pollFrequency) readFreqFromRig();
                    return;
                }
                requestMeter(link, true);
                if (current(link, ticket) && isPttOn()) requestMeter(link, false);
            } catch (RuntimeException error) {
                Log.w("NetworkCivRig", "Radio poll failed", error);
            }
        }
    }

    void requestMeter(BaseRigConnector link, boolean swr) {
        link.sendData(swr ? IcomRigConstant.getSWRState(ctrAddress, getCivAddress())
                : IcomRigConstant.getALCState(ctrAddress, getCivAddress()));
    }

    private boolean current(BaseRigConnector link, long ticket) {
        if (ticket != generation) return false;
        if (link.isConnected()) return true;
        stopPoll();
        return false;
    }

    private void stopPoll() {
        generation++;
        if (poll != null) poll.cancel(false);
        poll = null;
    }

    @Override public final void onDisconnecting() {
        synchronized (pollLock) { stopPoll(); }
        super.onDisconnecting();
    }
}
