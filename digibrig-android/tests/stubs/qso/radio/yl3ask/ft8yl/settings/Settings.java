package radio.yl3ask.ft8yl.settings;

/** Mutable fixture for the plain Java harness, which has no Kotlin runtime. */
public class Settings {
    public boolean g90Acc;
    public String digitalModulation = "PKTUSB", phoneModulation = "USB";
    public void setModulation(boolean phone, String mode) {
        if (phone) phoneModulation = mode;
        else digitalModulation = mode;
    }
    public String myCallsign = "", myMaidenheadGrid = "", toModifier = "";
    public int autoFollowCQOrder, noReplyLimit, connectMode, civAddress, qsoFilterOpt;
    public int launchSupervision = 180000, transmitDelay = 500, pttDelay = 100, audioSampleRate = 12000;
    public boolean synFrequency, useMiles, autoFollowCQ, contestMode, huntCallsCq, stopAfterContact, callFirst = true, audioOutput32Bit = true;
    public String grid4() { return myMaidenheadGrid.substring(0, Math.min(4, myMaidenheadGrid.length())); }
    public String displayGrid() { return myMaidenheadGrid; }
}
