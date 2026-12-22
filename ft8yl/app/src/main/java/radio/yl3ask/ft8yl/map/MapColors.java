package radio.yl3ask.ft8yl.map;

/** Dark-theme colours of the azimuthal map, shared with Propotrack. */
final class MapColors {
    static final int OUTSIDE = 0xff101416;
    static final int SEA = 0xff202a2d;
    static final int LAND = 0xff38454a;
    // Drawn over the forecast, night and grid squares, so they must read on all of them.
    static final int COAST = 0xc8fff7dd;
    static final int BORDER = 0xa0e8e8d4;
    static final int RIM = 0xff758081;
    static final int RING = 0x32f1f5ee;
    static final int LABEL = 0xffdedfdb;
    static final int QTH = 0xffffba69;

    private MapColors() { }
}
