package radio.yl3ask.ft8yl.wave;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;

/** Bounded playback of the same network PCM the waterfall receives. */
public final class ReceiveMonitor {
    private static final int RATE = 12000;
    private static final int FRAME = RATE / 100;
    private final ArrayBlockingQueue<float[]> queue = new ArrayBlockingQueue<>(8);
    private final float[] frame = new float[FRAME];
    private int buffered;
    private volatile Thread worker;

    public synchronized void start(Runnable failure) {
        if (worker != null) return;
        queue.clear();
        buffered = 0;
        worker = new Thread(() -> play(failure), "radio-listen");
        worker.start();
    }

    public synchronized void stop() {
        Thread previous = worker;
        worker = null;
        if (previous != null) previous.interrupt();
        queue.clear();
    }

    public synchronized void offer(int count, float[] samples) {
        if (worker == null) return;
        for (int offset = 0; offset < Math.min(count, samples.length);) {
            int length = Math.min(FRAME - buffered, Math.min(count, samples.length) - offset);
            System.arraycopy(samples, offset, frame, buffered, length);
            buffered += length;
            offset += length;
            if (buffered == FRAME) {
                if (queue.remainingCapacity() == 0) queue.poll();
                queue.offer(Arrays.copyOf(frame, FRAME));
                buffered = 0;
            }
        }
    }

    private void play(Runnable failure) {
        Thread current = Thread.currentThread();
        AudioTrack track = null;
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(Math.max(FRAME * 4 * 4, AudioTrack.getMinBufferSize(
                            RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)))
                    .setTransferMode(AudioTrack.MODE_STREAM).build();
            track.play();
            while (worker == current) {
                float[] next = queue.take();
                if (worker != current) break;
                for (int offset = 0; worker == current && offset < next.length;) {
                    int written = track.write(next, offset, next.length - offset, AudioTrack.WRITE_BLOCKING);
                    if (written <= 0) throw new IllegalStateException("Receive playback failed");
                    offset += written;
                }
            }
        } catch (InterruptedException stopped) {
            current.interrupt();
        } catch (RuntimeException error) {
            synchronized (this) {
                if (worker == current) {
                    worker = null;
                    failure.run();
                }
            }
        } finally {
            if (track != null) track.release();
        }
    }
}
