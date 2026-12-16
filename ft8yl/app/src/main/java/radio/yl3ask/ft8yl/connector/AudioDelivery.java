package radio.yl3ask.ft8yl.connector;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** One network waveform. Count successful socket writes, including the last partial packet. */
public final class AudioDelivery {
    private final AtomicInteger remaining = new AtomicInteger(-1);

    private volatile BooleanSupplier current = () -> true;
    private volatile boolean cancelled;

    public void bind(BooleanSupplier connection) { current = connection; }
    public boolean active() { return !cancelled && current.getAsBoolean(); }
    public void cancel() { cancelled = true; }

    public void expect(int packets) {
        if (packets <= 0 || !remaining.compareAndSet(-1, packets))
            throw new IllegalArgumentException("Invalid audio packet count");
    }

    public void packetSent() {
        remaining.decrementAndGet();
    }

    public boolean complete() {
        return active() && remaining.get() == 0;
    }
}
