package com.bg7yoz.ft8cn;

import java.nio.ByteBuffer;

/** ABI bridge for the bundled JS8 decoder's fixed JNI class lookup. */
public final class Js8DecodedMessage extends radio.yl3ask.ft8yl.Js8DecodedMessage {
    public Js8DecodedMessage() { super(); }
    public static native Js8DecodedMessage decodeFromVoice(ByteBuffer voice);
}
