package radio.yl3ask.ft8yl.map;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The bundled Natural Earth outlines (assets/map_outlines.bin, built by tools/map/build_outlines.py):
 * land polygons and country borders, as lat/lon in hundredths of a degree.
 */
public final class Outlines {
    public static final int LAND = 0;
    public static final int BORDERS = 1;
    /** Edges longer than this are drawn along their great circle, not as one straight line. */
    static final double MAX_EDGE_DEG = 1.0;
    /** A step this long on the map wraps around the rim near the antipode; lines break there. */
    static final double WRAP_KM = 4_000;

    /** Per layer, paths of interleaved lat, lon in hundredths of a degree. */
    public final List<List<short[]>> layers = new ArrayList<>();

    public static Outlines read(InputStream input) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(input));
        byte[] magic = new byte[4];
        in.readFully(magic);
        if (!new String(magic, java.nio.charset.StandardCharsets.US_ASCII).equals("FT8M") || in.readUnsignedByte() != 1)
            throw new IOException("not a map outline file");
        Outlines outlines = new Outlines();
        int layerCount = in.readUnsignedByte();
        for (int l = 0; l < layerCount; l++) {
            int kind = in.readUnsignedByte();
            int pathCount = in.readInt();
            List<short[]> paths = new ArrayList<>(pathCount);
            for (int p = 0; p < pathCount; p++) {
                short[] path = new short[in.readInt() * 2];
                for (int i = 0; i < path.length; i++) path[i] = in.readShort();
                paths.add(path);
            }
            while (outlines.layers.size() <= kind) outlines.layers.add(new ArrayList<>());
            outlines.layers.get(kind).addAll(paths);
        }
        return outlines;
    }

    /**
     * The path in map km as runs of interleaved x, y (y north), long edges following their great
     * circle. A line is cut where it wraps around the rim; a ring ({@code closed}) is never cut.
     */
    public static List<float[]> project(short[] path, boolean closed, AzimuthalProjection projection) {
        List<float[]> runs = new ArrayList<>();
        FloatList run = new FloatList();
        double[] xy = new double[2];
        int points = path.length / 2;
        int edges = closed ? points : points - 1;
        double prevX = 0, prevY = 0;
        for (int i = 0; i <= edges; i++) {
            int k = i % points;
            double lat = path[2 * k] / 100.0, lon = path[2 * k + 1] / 100.0;
            if (i > 0) {
                int j = (i - 1) % points;
                double lat0 = path[2 * j] / 100.0, lon0 = path[2 * j + 1] / 100.0;
                double degrees = Math.toDegrees(Geodesy.angle(lat0, lon0, lat, lon));
                int steps = (int) Math.ceil(degrees / MAX_EDGE_DEG);
                double[][] arc = steps > 1 ? Geodesy.greatCircle(lat0, lon0, lat, lon, steps) : null;
                for (int s = 1; arc != null && s < arc.length - 1; s++) {
                    projection.forward(arc[s][0], arc[s][1], xy);
                    if (!closed && Math.hypot(xy[0] - prevX, xy[1] - prevY) > WRAP_KM) run = cut(runs, run);
                    run.add(xy[0], xy[1]);
                    prevX = xy[0]; prevY = xy[1];
                }
            }
            projection.forward(lat, lon, xy);
            if (i > 0 && !closed && Math.hypot(xy[0] - prevX, xy[1] - prevY) > WRAP_KM) run = cut(runs, run);
            run.add(xy[0], xy[1]);
            prevX = xy[0]; prevY = xy[1];
        }
        if (run.size >= 4) runs.add(run.toArray());
        return runs;
    }

    /** Whether a ring encloses a point, tested in lat/lon as Natural Earth draws its rings. */
    public static boolean encloses(short[] ring, double lat, double lon) {
        boolean inside = false;
        int points = ring.length / 2;
        for (int i = 0, j = points - 1; i < points; j = i++) {
            double yi = ring[2 * i] / 100.0, xi = ring[2 * i + 1] / 100.0;
            double yj = ring[2 * j] / 100.0, xj = ring[2 * j + 1] / 100.0;
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside;
        }
        return inside;
    }

    private static FloatList cut(List<float[]> runs, FloatList run) {
        if (run.size >= 4) runs.add(run.toArray());
        return new FloatList();
    }

    private static final class FloatList {
        float[] values = new float[64];
        int size;

        void add(double x, double y) {
            if (size + 2 > values.length) values = java.util.Arrays.copyOf(values, values.length * 2);
            values[size++] = (float) x;
            values[size++] = (float) y;
        }

        float[] toArray() { return java.util.Arrays.copyOf(values, size); }
    }
}
