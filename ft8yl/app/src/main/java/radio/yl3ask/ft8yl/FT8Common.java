package radio.yl3ask.ft8yl;

/**
 * FT8-related constants.
 * @author BGY70Z
 * @date 2023-03-20
 */
public final class FT8Common {
    public static final int FT8_MODE=0;
    public static final int FT4_MODE=1;
    public static final int SAMPLE_RATE=12000;
    public static final int FT8_SLOT_TIME=15;
    public static final int FT8_SLOT_TIME_MILLISECOND=15000;//slot length in ms
    public static final int FT4_SLOT_TIME_MILLISECOND=7500;
    public static final int FT8_5_SYMBOLS_MILLISECOND=800;//duration of 5 symbols


    public static final float FT4_SLOT_TIME=7.5f;
    public static final int FT8_SLOT_TIME_M=150;//15 s
    public static final int FT8_5_SYMBOLS_TIME_M =8;//5 symbols take 0.8 s
    public static final int FT4_SLOT_TIME_M=75;//7.5 s
    public static final int FT8_TRANSMIT_DELAY=500;//default transmit delay, ms
    public static final long DEEP_DECODE_TIMEOUT=7*1000;//max deep-decode time
    public static final int DECODE_MAX_ITERATIONS=1;//iteration count

    /** Bandwidth above the base tone: 8 tones 6.25 Hz apart (FT8) or 4 tones 20.83 Hz apart (FT4). */
    public static float signalWidthHz(boolean ft4) {
        return ft4 ? 4 * 12000f / 576 : 8 * 6.25f;
    }
}
