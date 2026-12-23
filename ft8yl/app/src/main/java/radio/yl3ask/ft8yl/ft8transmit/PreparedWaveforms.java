package radio.yl3ask.ft8yl.ft8transmit;

import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Prepares the selected message away from the transmit deadline. */
final class PreparedWaveforms {
    interface Generator { float[] generate(float tone, boolean ft4); }
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.DiscardOldestPolicy());
    private Object key;
    private long generation;
    private float[] normal;
    private float[] split;
    private RuntimeException preparationFailure;
    private float normalTone;
    private float splitTone;

    synchronized void prepare(Object newKey, float audioTone, boolean ft4, Generator generator) {
        if (Objects.equals(key, newKey)) return;
        key = newKey;
        normal = null;
        split = null;
        preparationFailure = null;
        normalTone = audioTone;
        splitTone = audioTone - ((Math.round(audioTone) / 500) * 500 - 1500);
        final long request = ++generation;
        final float splitFrequency = splitTone;
        worker.execute(() -> {
            synchronized (this) { if (request != generation) return; }
            try {
                float[] first = requireAudio(generator.generate(audioTone, ft4));
                synchronized (this) {
                    if (request != generation) return;
                    normal = first;
                    notifyAll();
                }
                float[] second = splitFrequency == audioTone ? first
                        : requireAudio(generator.generate(splitFrequency, ft4));
                synchronized (this) {
                    if (request == generation) split = second;
                    notifyAll();
                }
            } catch (RuntimeException error) {
                synchronized (this) {
                    if (request == generation) preparationFailure = error;
                    notifyAll();
                }
            }
        });
    }

    /** Like get, but gives audio still being encoded (or about to be) up to {@code millis} to appear. */
    synchronized float[] await(Object expectedKey, float actualTone, long millis) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        while (true) {
            float[] audio = get(expectedKey, actualTone);
            long left = deadline - System.nanoTime();
            if (audio != null || left <= 0) return audio;
            TimeUnit.NANOSECONDS.timedWait(this, left);
        }
    }

    synchronized float[] get(Object expectedKey, float actualTone) {
        if (!Objects.equals(key, expectedKey)) return null;
        float[] audio;
        if (Float.compare(actualTone, normalTone) == 0) audio = normal;
        else if (Float.compare(actualTone, splitTone) == 0) audio = split;
        else return null;
        if (audio == null && preparationFailure != null)
            throw new IllegalStateException("Could not prepare transmit audio", preparationFailure);
        return audio;
    }

    private static float[] requireAudio(float[] audio) {
        if (audio == null || audio.length == 0)
            throw new IllegalStateException("The FT8/FT4 encoder returned no audio");
        return audio;
    }
}
