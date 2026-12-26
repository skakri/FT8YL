package radio.yl3ask.ft8yl.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

import static org.junit.Assert.*;

public class OutlineSourceTest {
    @Test public void aReopenedMapHasItsCoastlinesAtOnce() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        Context context = runner.getTargetContext();
        AzimuthalProjection[] centers = new AzimuthalProjection[2];
        runner.runOnMainSync(() -> {
            for (int i = 0; i < 2; i++) {
                AzimuthalMapView view = new AzimuthalMapView(context, null);
                view.setCenter(56.9375, 24.041667, "KO26aw");
                centers[i] = view.getProjection();
            }
        });
        new OutlineSource(context).prepare(centers[0]);
        assertEquals(MapColors.LAND, center(context, centers[1]));
        assertEquals("another centre has no coastlines yet", MapColors.SEA,
                center(context, new AzimuthalProjection(56.9375, 24.041667)));
    }

    private static int center(Context context, AzimuthalProjection projection) {
        Bitmap bitmap = Bitmap.createBitmap(9, 9, Bitmap.Config.ARGB_8888);
        new OutlineSource(context).draw(new Canvas(bitmap), new MapFrame(projection, 4.5f, 4.5f, 0.1f));
        return bitmap.getPixel(4, 4);
    }
}
