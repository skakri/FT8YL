package android.media;

/** Compile-only stub; the sequencer tests never play audio. */
public class AudioTrack {
    public static final int MODE_STATIC = 0, STATE_UNINITIALIZED = 0, STATE_INITIALIZED = 1,
            WRITE_NON_BLOCKING = 1, ERROR = -1, ERROR_BAD_VALUE = -2,
            ERROR_INVALID_OPERATION = -3, ERROR_DEAD_OBJECT = -6;
    public interface OnPlaybackPositionUpdateListener {
        void onMarkerReached(AudioTrack track);
        void onPeriodicNotification(AudioTrack track);
    }
    public AudioTrack(AudioAttributes a, AudioFormat f, int size, int mode, int session) {
        throw new UnsupportedOperationException();
    }
    public int write(float[] d, int off, int len, int mode) { return 0; }
    public int write(short[] d, int off, int len, int mode) { return 0; }
    public int setPositionNotificationPeriod(int p) { return 0; }
    public int setNotificationMarkerPosition(int p) { return 0; }
    public void setPlaybackPositionUpdateListener(OnPlaybackPositionUpdateListener l) { }
    public boolean setPreferredDevice(AudioDeviceInfo d) { return false; }
    public int getState() { return STATE_UNINITIALIZED; }
    public int getPlaybackHeadPosition() { return 0; }
    public void play() { }
    public void pause() { }
    public void release() { }
    public int setVolume(float v) { return 0; }
}
