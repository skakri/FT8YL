package radio.yl3ask.ft8yl.flex;

//Integer timestamp type
//The timestamp has two parts, fractional and integer. The integer part has 1-second resolution, 32 bits, mainly carrying UTC or GPS time.
//The fractional part has three kinds: sample-count (resolution of one sample period), real-time (in ps), and free-running (an arbitrarily chosen accumulating count). The first two can be combined directly with the integer part, covering a range of years; the third is not guaranteed to keep a constant relation to the integer part
//The fractional timestamp is 64 bits and can be used without the integer part.
//All timestamps refer to the time of one sample, the reference point
public enum VitaTSI {
    TSI_NONE,//No Integer-seconds Timestamp field included
    TSI_UTC,//Coordinated Universal Time(UTC)
    TSI_GPS,//GPS time
    TSI_OTHER//Other
}
