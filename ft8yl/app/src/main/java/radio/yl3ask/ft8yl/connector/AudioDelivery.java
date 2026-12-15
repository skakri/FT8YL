package radio.yl3ask.ft8yl.connector;

import java.util.concurrent.atomic.AtomicInteger;

/** One network waveform. Count successful socket writes, including the last partial packet. */
public final class AudioDelivery {
    private final AtomicInteger remaining = new AtomicInteger(-1);

    public void expect(int packets) {
        if (packets <= 0 || !remaining.compareAndSet(-1, packets))
            throw new IllegalArgumentException("Invalid audio packet count");
    }

    public void packetSent() {
        remaining.decrementAndGet();
    }

    public boolean complete() {
        return remaining.get() == 0;
    }
}
