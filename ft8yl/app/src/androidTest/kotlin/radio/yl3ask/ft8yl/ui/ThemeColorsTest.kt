package radio.yl3ask.ft8yl.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.ContextThemeWrapper
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.color.MaterialColors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import radio.yl3ask.ft8yl.R

/** The Material 3 palette from #365778, and that text stays readable on it in both themes. */
class ThemeColorsTest {
    private fun themed(night: Boolean): Context {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val config = Configuration(base.resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        return ContextThemeWrapper(base.createConfigurationContext(config), R.style.Theme_FT8YL)
    }

    private fun attr(context: Context, id: Int) = MaterialColors.getColor(context, id, Color.MAGENTA)

    private fun color(context: Context, id: Int) = ContextCompat.getColor(context, id)

    private fun luminance(color: Int): Double {
        fun channel(value: Int): Double {
            val c = value / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(Color.red(color)) + 0.7152 * channel(Color.green(color)) +
            0.0722 * channel(Color.blue(color))
    }

    private fun contrast(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    private fun readable(what: String, text: Int, background: Int) =
        assertTrue("$what contrast ${contrast(text, background)}", contrast(text, background) >= 4.5)

    @Test
    fun primaryIsTheSeedScheme() {
        for (night in listOf(false, true)) {
            val context = themed(night)
            assertEquals(
                "night=$night",
                color(context, R.color.m3_primary),
                attr(context, androidx.appcompat.R.attr.colorPrimary)
            )
            assertEquals(
                "night=$night",
                color(context, R.color.m3_surface),
                attr(context, com.google.android.material.R.attr.colorSurface)
            )
            assertEquals(
                "night=$night",
                color(context, R.color.m3_surface_container),
                attr(context, com.google.android.material.R.attr.colorSurfaceContainer)
            )
        }
    }

    @Test
    fun stopTxPairIsTheSchemeError() {
        for (night in listOf(false, true)) {
            val context = themed(night)
            val colors = ShelfColors(View(context))
            assertEquals("night=$night", color(context, R.color.m3_error), colors.alert)
            // A solid red button glares on the light theme: both themes use a tint with dark text.
            val fill = ColorUtils.calculateLuminance(colors.danger)
            assertTrue("night=$night $fill", fill > 0.4)
            readable("Stop TX night=$night", colors.onDanger, colors.danger)
        }
    }

    @Test
    fun textReadableOnPanels() {
        for (night in listOf(false, true)) {
            val context = themed(night)
            readable(
                "ui_text on ui_panel night=$night",
                color(context, R.color.ui_text),
                color(context, R.color.ui_panel)
            )
            readable(
                "onSurface on surface night=$night",
                attr(context, com.google.android.material.R.attr.colorOnSurface),
                attr(context, com.google.android.material.R.attr.colorSurface)
            )
        }
    }

    @Test
    fun messageColoursReadable() {
        val messages =
            listOf(
                R.color.ui_message_followed,
                R.color.ui_message_cq,
                R.color.ui_message_worked,
                R.color.ui_message_related
            )
        for (night in listOf(false, true)) {
            val context = themed(night)
            for (message in messages) {
                val name = context.resources.getResourceEntryName(message)
                readable("$name on ui_panel night=$night", color(context, message), color(context, R.color.ui_panel))
                readable(
                    "$name on surface night=$night",
                    color(context, message),
                    attr(context, com.google.android.material.R.attr.colorSurface)
                )
            }
        }
    }

    @Test
    fun customDialogsKeepThePalette() {
        for (night in listOf(false, true)) {
            val base = themed(night)
            val dialog = ContextThemeWrapper(base, R.style.HelpDialog)
            assertEquals(
                "night=$night",
                color(base, R.color.m3_primary),
                attr(dialog, androidx.appcompat.R.attr.colorPrimary)
            )
            assertEquals(
                "night=$night",
                color(base, R.color.m3_surface_container_high),
                attr(dialog, com.google.android.material.R.attr.colorSurfaceContainerHigh)
            )
        }
    }
}
