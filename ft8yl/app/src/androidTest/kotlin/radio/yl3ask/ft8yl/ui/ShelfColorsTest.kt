package radio.yl3ask.ft8yl.ui

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.color.MaterialColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import radio.yl3ask.ft8yl.R

class ShelfColorsTest {
    private fun view(night: Boolean): View {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val config = Configuration(base.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        return View(ContextThemeWrapper(base.createConfigurationContext(config), R.style.Theme_FT8YL))
    }

    @Test
    fun textFollowsTheThemeSurface() {
        for (night in listOf(false, true)) {
            val view = view(night)
            val colors = ShelfColors(view)
            assertEquals(MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurface), colors.text)
            assertEquals(MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimary), colors.accent)
        }
    }

    @Test
    fun stopLabelReadsOnBothPartsOfTheProgress() {
        for (night in listOf(false, true)) {
            val colors = ShelfColors(view(night))
            for (part in listOf(colors.danger, colors.dangerSpent)) {
                val contrast = androidx.core.graphics.ColorUtils.calculateContrast(colors.onDanger, part)
                org.junit.Assert.assertTrue("night $night contrast $contrast", contrast >= 4.5)
            }
        }
    }

    @Test
    fun lightAndDarkDiffer() {
        assertNotEquals(ShelfColors(view(false)).text, ShelfColors(view(true)).text)
    }
}
