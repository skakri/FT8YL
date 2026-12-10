package radio.yl3ask.ft8yl.flex;

//Fractional timestamp type
//The fractional part has three kinds:
// sample-count, with one sample period as the resolution,
// real-time, in units of ps,
// free-running, accumulated from an arbitrarily chosen time.
// The first two can be combined directly with the integer part,
// the third is not guaranteed to keep a constant relation to the integer part; the first two combined with the integer part can cover a range of years
// The fractional timestamp is 64 bits and can be used without the integer part.
//  All timestamps refer to the time of one sample, the reference point.
public enum VitaTSF {
    TSF_NONE,//No Fractional-seconds Timestamp field included.
    TSF_SAMPLE_COUNT,//Sample Count Timestamp.
    TSF_REALTIME,//Real Time(Picoseconds) Timestamp.
    TSF_FREERUN,//Free Running Count Timestamp.
}
