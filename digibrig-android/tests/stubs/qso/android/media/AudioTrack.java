package android.media;

/** Simulate progress, completion and late markers. */
public class AudioTrack {
    public static final int MODE_STATIC = 0, STATE_UNINITIALIZED = 0, STATE_INITIALIZED = 1,
            WRITE_NON_BLOCKING = 1, ERROR = -1, ERROR_BAD_VALUE = -2,
            ERROR_INVALID_OPERATION = -3, ERROR_DEAD_OBJECT = -6;
    public interface OnPlaybackPositionUpdateListener {
        void onMarkerReached(AudioTrack track);
        void onPeriodicNotification(AudioTrack track);
    }
    public static Runnable onPlay;
    public static boolean shortWrite;
    public static AudioTrack latest;
    private int samples;
    private OnPlaybackPositionUpdateListener listener;
    public void finish() { listener.onMarkerReached(this); }
    public AudioTrack(AudioAttributes a, AudioFormat f, int size, int mode, int session) { }
    public int write(float[] d, int off, int len, int mode) { samples = len; return shortWrite ? len - 1 : len; }
    public int write(short[] d, int off, int len, int mode) { samples = len; return shortWrite ? len - 1 : len; }
    public int setPositionNotificationPeriod(int p) { return 0; }
    public int setNotificationMarkerPosition(int p) {
        if (p != samples) throw new AssertionError("marker does not match queued audio");
        return 0;
    }
    public void setPlaybackPositionUpdateListener(OnPlaybackPositionUpdateListener l) {
        listener = l;
        if (l != null) latest = this; // only now can a test finish it
    }
    public boolean setPreferredDevice(AudioDeviceInfo d) { return false; }
    public int getState() { return STATE_INITIALIZED; }
    public int getPlaybackHeadPosition() { return samples / 2; }
    public void play() {
        listener.onPeriodicNotification(this);
        if (onPlay != null) onPlay.run();
        else finish();
    }
    public void pause() { }
    public int releases;
    public static Runnable onRelease;
    public void release() { releases++; if (onRelease != null) onRelease.run(); }
    public int setVolume(float v) { return 0; }
}
