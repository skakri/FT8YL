package radio.yl3ask.ft8yl.ui

import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test

class RadioSectionsTest {
    @Test
    fun unfoldOfADetachedSectionDoesNothing() {
        val runner = InstrumentationRegistry.getInstrumentation()
        // A posted unfold can run after a redraw has already removed the section.
        runner.runOnMainSync { RadioSections.unfold(View(runner.targetContext)) }
    }
}
