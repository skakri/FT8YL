package radio.yl3ask.ft8yl.ft8transmit;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import radio.yl3ask.ft8yl.AppContext;
import radio.yl3ask.ft8yl.FT8Common;
import radio.yl3ask.ft8yl.Ft8DecodedMessage;
import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.connector.AudioDelivery;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.digibrig.DigibrigConnector;
import radio.yl3ask.ft8yl.radio.RadioController;
import radio.yl3ask.ft8yl.settings.Settings;
import radio.yl3ask.ft8yl.spectrum.TxSpectrogram;
import radio.yl3ask.ft8yl.timer.UtcTimer;

/** Runs one prepared transmission on the slot worker. Only the sequencer advances the QSO. */
final class TransmitLink {
    private static final String TAG = "TransmitLink";
    private static final long WAVEFORM_WAIT_MS = 500;
    private final OnDoTransmitted radio;
    private final PreparedWaveforms preparedWaveforms = new PreparedWaveforms();
    private volatile AudioTrack audioTrack;
    private volatile float volume = 0.8f;

    TransmitLink(OnDoTransmitted radio) {
        this.radio = radio;
    }

    static final class Job {
        final Ft8Message message;
        final Settings settings;
        final int order;

        Job(Ft8Message message, Settings settings, int order) {
            this.message = message;
            this.settings = settings;
            this.order = order;
        }
    }

    interface Events {
        boolean current();
        boolean started();
        void progress(int percent);
    }

    enum Outcome { SENT, MISSED, CANCELLED, FAILED }

    static final class Result {
        static final Result MISSED = new Result(Outcome.MISSED, null, null);
        static final Result CANCELLED = new Result(Outcome.CANCELLED, null, null);
        final Outcome outcome;
        final Long rfHz;
        final String stopReason;
        /** The network link failed and the dial is as it was: trying again is safe if nothing was keyed. */
        final boolean retry;

        private Result(Outcome outcome, Long rfHz, String stopReason) { this(outcome, rfHz, stopReason, false); }

        private Result(Outcome outcome, Long rfHz, String stopReason, boolean retry) {
            this.retry = retry;
            this.outcome = outcome;
            this.rfHz = rfHz;
            this.stopReason = stopReason;
        }

        static Result sent(Long rfHz) { return new Result(Outcome.SENT, rfHz, null); }
        static Result failed(String stopReason) { return new Result(Outcome.FAILED, null, stopReason); }
    }

    void setVolume(float level) {
        volume = level;
        AudioTrack track = audioTrack;
        if (track != null) track.setVolume(level);
    }

    boolean validatesTransmitRf() {
        return radio != null && radio.validatesTransmitRf();
    }

    static int latestStartMs(Settings settings, boolean ft4) {
        return settings.connectMode == ConnectMode.DIGIBRIG ? 1500 : ft4 ? 1900 : 2500;
    }

    boolean needsPrestage(Settings settings) {
        return radio != null && settings.connectMode == ConnectMode.DIGIBRIG;
    }

    void prestage(Ft8Message message) {
        int audioHz = Math.round(message.freq_hz);
        if (audioHz < 200 || audioHz > 3000) return;
        prepareWaveform(message);
        if (message.transmitState.isCurrent()) radio.onPrestageDigibrig(message.band, audioHz);
    }

    /** Does nothing when this audio is ready or being encoded. */
    private void prepareWaveform(Ft8Message message) {
        float tone = message.freq_hz;
        boolean ft4 = message.transmitState.isFT4;
        preparedWaveforms.prepare(waveformKey(message, tone, ft4), tone, ft4,
                (frequency, mode) -> Ft8DecodedMessage.generateFt8(message, frequency, 48000, mode));
    }

    private static Object waveformKey(Ft8Message m, float tone, boolean ft4) {
        return java.util.Arrays.asList(m.i3, m.n3, m.callsignFrom, m.callsignTo,
                m.modifier, m.extraInfo, m.maidenGrid, m.rtty_state, m.r_flag, m.rtty_tu,
                m.eu_serial, m.arrl_rac, m.arrl_class, m.dx_call_to2, m.report,
                m.callFromHash10, m.callFromHash12, m.callFromHash22,
                m.callToHash10, m.callToHash12, m.callToHash22, tone, ft4, m.transmitState);
    }

    Result send(Job job, Events events) {
        if (!events.current()) return Result.CANCELLED;
        long started = UtcTimer.getSystemTime();
        try {
            Result result = job.settings.connectMode == ConnectMode.DIGIBRIG
                    ? digibrig(job, events) : keyed(job, events);
            // Before a late stop turns it into CANCELLED: this one did go out.
            if (result.outcome == Outcome.SENT) TxLog.sent(job.message, started, result.rfHz);
            return events.current() ? result : Result.CANCELLED;
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            return Result.CANCELLED;
        } catch (IOException | RuntimeException error) {
            if (!events.current() && error.getSuppressed().length == 0) return Result.CANCELLED;
            if (error.getSuppressed().length == 0 && (error instanceof FT8TransmitSignal.KeySkipped
                    || error instanceof DigibrigConnector.OffsetChangedException
                    || error instanceof DigibrigConnector.SlotMissedException)) {
                Log.i(TAG, "Skipped TX slot: " + error.getMessage());
                return Result.MISSED;
            }
            Log.e(TAG, "Transmission failed", error);
            return new Result(Outcome.FAILED, null, "TX failed: " + error.getMessage(),
                    job.settings.connectMode == ConnectMode.DIGIBRIG && error instanceof IOException
                            && !(error instanceof RadioController.DialUncertainException));
        } finally {
            TxSpectrogram.clear();
        }
    }

    private Result keyed(Job job, Events events) throws IOException, InterruptedException {
        Ft8Message msg = job.message;
        try {
            RadioController.Plan plan = radio == null ? null : radio.onPrepareLocalTransmit(msg.band, msg.freq_hz);
            if (!events.current()) return Result.CANCELLED;
            if (radio != null) radio.onBeforeTransmit(msg, job.order);
            if (!events.started()) return Result.CANCELLED;
            Thread.sleep(Math.max(500, job.settings.transmitDelay + job.settings.pttDelay));
            if (!events.current()) return Result.CANCELLED;
            return job.settings.connectMode == ConnectMode.NETWORK
                    ? network(msg, events) : local(job, plan, events);
        } finally {
            if (radio != null) radio.onAfterTransmit(msg, job.order);
        }
    }

    private Result network(Ft8Message msg, Events events) throws InterruptedException {
        AudioDelivery delivery = new AudioDelivery();
        try {
            radio.onTransmitByWifi(msg, delivery);
            long start = SystemClock.elapsedRealtime();
            int duration = msg.transmitState.isFT4 ? 5500 : 13100;
            while (events.current() && SystemClock.elapsedRealtime() - start < duration) Thread.sleep(1);
            if (!events.current()) return Result.CANCELLED;
            if (delivery.complete()) return Result.sent(null);
            GeneralVariables.log(TAG, "Review unconfirmed network transmission: " + msg.getMessageText());
            return Result.failed(null);
        } finally {
            delivery.cancel();
        }
    }

    // Digibrig owns its own PTT guard and reports progress after the first audio send.
    private Result digibrig(Job job, Events events) throws IOException, InterruptedException {
        if (radio == null) throw new IOException("Digibrig connection unavailable");
        if (!events.started()) return Result.CANCELLED;
        Ft8Message msg = job.message;
        Settings slotSettings = job.settings;
        boolean isFT4 = msg.transmitState.isFT4;
        long receiveDial = msg.band;
        float audioOffset = msg.freq_hz;
        RadioController.Plan plan =
                radio.onPrepareDigibrigTransmit(receiveDial, Math.round(audioOffset));
        long txDial = plan.txDialHz;
        float txTone = plan.audioHz + (audioOffset - Math.round(audioOffset));
        if (txTone < 200 || txTone > 3000)
            throw new IOException("Split offset puts the FT8 tone outside 200–3000 Hz");
        // The message may have been chosen just now, or its audio still be encoding. Keying rechecks the slot.
        prepareWaveform(msg);
        float[] samples = preparedWaveforms.await(waveformKey(msg, audioOffset, isFT4), txTone, WAVEFORM_WAIT_MS);
        if (samples == null) {
            Log.i(TAG, "Skipped Digibrig TX slot while preparing the current waveform");
            return Result.MISSED;
        }
        if (!events.current()) return Result.CANCELLED;
        // The audio goes on air at the transmit delay into the slot this TX is for; it can
        // start up to 50 ms before that slot's boundary, or a little after it.
        long slotMs = isFT4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
        long utc = UtcTimer.getSystemTime();
        long onAir = SystemClock.elapsedRealtime()
                + Math.round((double) utc / slotMs) * slotMs + slotSettings.transmitDelay - utc;
        // Progress starts after acknowledged PTT and the first successful audio send.
        radio.onTransmitDigibrig(samples, slotSettings, plan,
                new java.util.function.IntConsumer() {
                    private boolean published;
                    @Override public void accept(int percent) {
                        if (!events.current()) return;
                        events.progress(percent);
                        if (published) return;
                        published = true;
                        TxSpectrogram.publish(samples, 48000, txTone, isFT4,
                                txDial - plan.state.rxHz, usesSplit(plan), onAir);
                    }
                });
        return Result.sent(Math.round(txDial + (double) txTone));
    }

    private Result local(Job job, RadioController.Plan plan, Events events) throws InterruptedException {
        Ft8Message msg = job.message;
        float tone = plan == null ? msg.freq_hz : plan.audioHz;
        boolean ft4 = msg.transmitState.isFT4;
        int rate = job.settings.audioSampleRate;
        float[] buffer = Ft8DecodedMessage.generateFt8(msg, tone, rate, ft4);
        if (buffer == null || buffer.length == 0) return Result.failed("TX failed: no audio generated");
        boolean floats = job.settings.audioOutput32Bit;
        boolean bt = GeneralVariables.btListen;
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(bt ? AudioAttributes.USAGE_VOICE_COMMUNICATION : AudioAttributes.USAGE_MEDIA)
                .setContentType(bt ? AudioAttributes.CONTENT_TYPE_SPEECH : AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        AudioFormat format = new AudioFormat.Builder().setSampleRate(rate)
                .setEncoding(floats ? AudioFormat.ENCODING_PCM_FLOAT : AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
        AudioTrack track = new AudioTrack(attributes, format, rate * 15 * (floats ? 4 : 2),
                AudioTrack.MODE_STATIC, 0);
        audioTrack = track;
        try {
            routeUsb(track);
            short[] pcm = floats ? null : float2Short(buffer);
            // The 16-bit compatibility tail is part of the write and the playback marker.
            int samples = floats ? buffer.length : pcm.length;
            int written = floats ? track.write(buffer, 0, samples, AudioTrack.WRITE_NON_BLOCKING)
                    : track.write(pcm, 0, samples, AudioTrack.WRITE_NON_BLOCKING);
            if (written != samples || track.getState() != AudioTrack.STATE_INITIALIZED)
                return Result.failed("TX failed: incomplete audio write");

            // Only this worker releases the track and PTT. Late or duplicate markers are harmless.
            CountDownLatch end = new CountDownLatch(1);
            track.setPositionNotificationPeriod(Math.max(1, rate / 4));
            track.setNotificationMarkerPosition(written);
            track.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
                @Override public void onMarkerReached(AudioTrack source) { end.countDown(); }
                @Override public void onPeriodicNotification(AudioTrack source) {
                    if (audioTrack == source && events.current())
                        events.progress((int) Math.min(100L, 100L * source.getPlaybackHeadPosition() / written));
                }
            });
            track.setVolume(volume);
            if (!events.current()) return Result.CANCELLED;
            track.play();
            TxSpectrogram.publish(buffer, rate, tone, ft4, plan == null ? 0 : plan.txDialHz - plan.state.rxHz,
                    usesSplit(plan), SystemClock.elapsedRealtime());
            if (!events.current()) return Result.CANCELLED;
            if (!end.await(1000L * written / rate + 2000, TimeUnit.MILLISECONDS))
                return Result.failed("TX failed: playback end was not reported");
            return Result.sent(plan == null ? null : Math.round(plan.rfHz));
        } finally {
            audioTrack = null;
            track.release();
        }
    }

    private static void routeUsb(AudioTrack track) {
        // try to route audio output to a USB device (including the USB_ACCESSORY type common on tablets)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                AudioManager audioManager =
                    (AudioManager) AppContext.getContext()
                        .getSystemService(Context.AUDIO_SERVICE);
                if (audioManager != null) {
                    StringBuilder deviceLog = new StringBuilder("Audio out:");
                    boolean routed = false;
                    for (AudioDeviceInfo device :
                            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                        deviceLog.append(" [t=").append(device.getType())
                                .append(" ").append(device.getProductName()).append("]");
                        if (!routed && (device.getType() == AudioDeviceInfo.TYPE_USB_DEVICE
                                || device.getType() == AudioDeviceInfo.TYPE_USB_HEADSET
                                || device.getType() == AudioDeviceInfo.TYPE_USB_ACCESSORY)) {
                            boolean ok = track.setPreferredDevice(device);
                            deviceLog.append("→USB route=").append(ok);
                            routed = true;
                        }
                    }
                    GeneralVariables.log(TAG, deviceLog.toString());
                }
            } catch (Exception e) {
                Log.e(TAG, "⚠️ Failed to set USB audio output device: " + e.getMessage());
            }
        }
    }

    /** Sent through the radio's split or Fake It's moved dial, rather than plain simplex. */
    private static boolean usesSplit(RadioController.Plan plan) {
        return plan != null && (plan.policy == RadioController.Policy.FAKE_IT
                || plan.state.split == RadioController.Split.ON);
    }

    /**
     * For maximum compatibility, convert 32-bit float to 16-bit int; some sound cards don't support 32-bit float.
     *
     * @param buffer 32-bit float audio
     * @return 16-bit int
     */
    private static short[] float2Short(float[] buffer) {
        short[] temp = new short[buffer.length + 8];//8 extra zero samples, for compatibility with the QP-7C RP2040 audio detection
        for (int i = 0; i < buffer.length; i++) {
            float x = buffer[i];
            if (x > 1.0)
                x = 1.0f;
            else if (x < -1.0)
                x = -1.0f;
            temp[i] = (short) (x * 32767.0);
        }
        return temp;
    }
}
