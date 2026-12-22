package radio.yl3ask.ft8yl.grid_tracker;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import org.junit.Test;
import radio.yl3ask.ft8yl.maidenhead.LatLng;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.map.AzimuthalProjection;
import radio.yl3ask.ft8yl.map.MapFrame;

import static org.junit.Assert.*;

public class GridGeometryTest {
    @Test public void dateLineSquareStaysLocalFromRiga() {
        Path path = new Path();
        AzimuthalProjection projection = new AzimuthalProjection(56.94, 24.04);
        TrackerMap.projectSquare(projection, "RO94", path);
        PathMeasure measure = new PathMeasure(path, false);
        assertTrue(measure.isClosed());
        assertTrue("perimeter in km " + measure.getLength(), measure.getLength() < 800);
    }

    @Test public void dateLineFillOnlyPaintsNearTheStation() {
        AzimuthalProjection projection = new AzimuthalProjection(56.94, 24.04);
        MapFrame frame = new MapFrame(projection, 270, 695, 0.06f);
        Path path = new Path();
        TrackerMap.projectSquare(projection, "RO94", path);
        path.transform(frame.kmToScreen);
        Bitmap bitmap = Bitmap.createBitmap(540, 900, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint();
        paint.setColor(Color.BLUE);
        new Canvas(bitmap).drawPath(path, paint);
        float[] center = new float[2];
        frame.toScreen(54.5, 179, center);
        int x = Math.round(center[0]), y = Math.round(center[1]);
        assertEquals(Color.BLUE, bitmap.getPixel(x, y));
        int[] row = new int[bitmap.getWidth()];
        for (int j = 0; j < bitmap.getHeight(); j++) {
            bitmap.getPixels(row, 0, row.length, 0, j, row.length, 1);
            for (int i = 0; i < row.length; i++) {
                if (row[i] != 0) assertTrue(Math.hypot(i - x, j - y) < 15);
            }
        }
    }

    @Test public void allFourCharacterGridCentersRoundTripExceptReservedAck() {
        for (int lat = -90; lat < 90; lat++) {
            for (int lon = -180; lon < 180; lon += 2) {
                String grid = MaidenheadGrid.getGridSquare(new LatLng(lat + 0.5, lon + 1)).substring(0, 4);
                if (grid.equals("RR73")) continue;
                LatLng center = MaidenheadGrid.gridToLatLng(grid);
                assertEquals(lat + 0.5, center.latitude, 1e-8);
                assertEquals(lon + 1, center.longitude, 1e-8);
            }
        }
    }

    @Test public void stationAndTappedSubsquareAgree() {
        LatLng center = MaidenheadGrid.gridToLatLng("KO26aw");
        assertEquals("KO26aw", MaidenheadGrid.getGridSquare(center).substring(0, 6));
    }

    @Test public void polarGridDoesNotCollapse() {
        assertEquals(89.5, MaidenheadGrid.gridToLatLng("AR09").latitude, 1e-8);
    }

    @Test public void keysAndCoordinatesRespectPrecision() {
        assertEquals("KO26aw", TrackerMap.squareKey("ko26AW12xx"));
        for (String grid : new String[]{"KO26aw", "KO26aw12", "KO26aw12xx", "RO94xx", "AA00aa", "AR09xx"}) {
            LatLng center = MaidenheadGrid.gridToLatLng(grid);
            assertEquals(grid, MaidenheadGrid.getGridSquare(center).substring(0, grid.length()));
        }
        assertEquals("AR09ax09ax", MaidenheadGrid.getGridSquare(new LatLng(90, -180)));
        assertEquals("RR99xx99xx", MaidenheadGrid.getGridSquare(new LatLng(90, 179.999999999)));
        assertEquals(24 + 1.0 / 24, MaidenheadGrid.gridToLatLng("KO26aw").longitude, 1e-8);
        assertEquals(56.9375, MaidenheadGrid.gridToLatLng("KO26aw").latitude, 1e-8);
    }

    @Test public void malformedLocatorsAndAcknowledgementsAreIgnored() {
        for (String grid : new String[]{null, "", "RR", "rr73", "ST00", "AA0A", "KO26yz", "KO26awAA"}) {
            assertNull(TrackerMap.squareKey(grid));
            assertNull(MaidenheadGrid.gridToLatLng(grid));
            assertFalse(MaidenheadGrid.checkMaidenhead(grid));
        }
    }

    @Test public void projectionRimCannotCloseAcrossDisc() {
        Path path = new Path();
        AzimuthalProjection projection = new AzimuthalProjection(-54.5, -1);
        TrackerMap.projectSquare(projection, "KO26", path);
        assertFalse(path.isEmpty());
        TrackerMap.projectSquare(projection, "RO94", path);
        assertTrue(path.isEmpty());
    }
}
