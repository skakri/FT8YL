package android.media;

/** Tests explicitly deliver the playback marker or simulate a short write. */
public class AudioTrack {
    public static final int MODE_STATIC = 0, STATE_UNINITIALIZED = 0, STATE_INITIALIZED = 1,
            WRITE_NON_BLOCKING = 1, ERROR = -1, ERROR_BAD_VALUE = -2,
            ERROR_INVALID_OPERATION = -3, ERROR_DEAD_OBJECT = -6;
    public interface OnPlaybackPositionUpdateListener {
        void onMarkerReached(AudioTrack track);
        void onPeriodicNotification(AudioTrack track);
    }
    public static boolean shortWrite;
    public static AudioTrack latest;
    private OnPlaybackPositionUpdateListener listener;
    public void finish() { listener.onMarkerReached(this); }
    public AudioTrack(AudioAttributes a, AudioFormat f, int size, int mode, int session) {
        latest = this;
    }
    public int write(float[] d, int off, int len, int mode) { return shortWrite ? len - 1 : len; }
    public int write(short[] d, int off, int len, int mode) { return shortWrite ? len - 1 : len; }
    public int setPositionNotificationPeriod(int p) { return 0; }
    public int setNotificationMarkerPosition(int p) { return 0; }
    public void setPlaybackPositionUpdateListener(OnPlaybackPositionUpdateListener l) { listener = l; }
    public boolean setPreferredDevice(AudioDeviceInfo d) { return false; }
    public int getState() { return STATE_INITIALIZED; }
    public int getPlaybackHeadPosition() { return 0; }
    public void play() { }
    public void pause() { }
    public void release() { }
    public int setVolume(float v) { return 0; }
}
