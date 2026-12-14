package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class IntChoiceAdapterTest {
    @Test public void choicesPreserveStoredValuesAndReuseRows() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            Context context = runner.getTargetContext();
            FrameLayout parent = new FrameLayout(context);
            IntChoiceAdapter stop = IntChoiceAdapter.stopBits();
            assertEquals(1, stop.getPosition(3));
            TextView row = (TextView) stop.getView(1, null, parent);
            assertEquals("1.5", row.getText().toString());
            assertSame(row, stop.getView(2, row, parent));
            assertEquals("2", row.getText().toString());
            assertEquals(2, IntChoiceAdapter.parity(context).getPosition(-1));
            assertEquals(2, IntChoiceAdapter.baudRates().getPosition(-1));
            assertEquals(190, IntChoiceAdapter.delays(context).getValue(19));
            assertEquals(-75, IntChoiceAdapter.utcOffsets(context).getValue(0));
            assertEquals(30, IntChoiceAdapter.replyLimits(context).getValue(30));
            IntChoiceAdapter supervision = IntChoiceAdapter.supervision(context);
            for (int i = 0; i < supervision.getCount(); i++)
                assertEquals(i, IntChoiceAdapter.supervisionPosition(supervision.getValue(i)));
        });
    }
}
