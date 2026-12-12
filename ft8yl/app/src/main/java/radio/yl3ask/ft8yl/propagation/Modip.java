package radio.yl3ask.ft8yl.propagation;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Modified dip latitude from the IGRF field, on a grid precomputed by tools/map/build_modip.py
 * (assets/modip.bin); it places the CCIR maps relative to the magnetic equator.
 */
public final class Modip {
    private float epoch;
    private int rows, cols;
    private float[] grid;

    private Modip() { }

    public static Modip read(InputStream input) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(input));
        byte[] magic = new byte[4];
        in.readFully(magic);
        if (!new String(magic, java.nio.charset.StandardCharsets.US_ASCII).equals("MDIP") || in.readUnsignedByte() != 1)
            throw new IOException("not a modip grid");
        Modip modip = new Modip();
        modip.epoch = in.readFloat();
        modip.rows = in.readUnsignedShort();
        modip.cols = in.readUnsignedShort();
        modip.grid = new float[modip.rows * modip.cols];
        for (int i = 0; i < modip.grid.length; i++) modip.grid[i] = in.readFloat();
        return modip;
    }

    public float epoch() { return epoch; }

    /** Degrees, interpolated between grid points 2 degrees of latitude and 4 of longitude apart. */
    public double at(double lat, double lon) {
        double r = Math.max(0, Math.min(rows - 1.000001, (lat + 90) / 2));
        double c = Math.max(0, Math.min(cols - 1.000001, (((lon + 180) % 360 + 360) % 360) / 4));
        int r0 = (int) r, c0 = (int) c;
        double fr = r - r0, fc = c - c0;
        double v00 = grid[r0 * cols + c0], v01 = grid[r0 * cols + c0 + 1];
        double v10 = grid[(r0 + 1) * cols + c0], v11 = grid[(r0 + 1) * cols + c0 + 1];
        return (v00 * (1 - fc) + v01 * fc) * (1 - fr) + (v10 * (1 - fc) + v11 * fc) * fr;
    }
}
