package radio.yl3ask.ft8yl.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import radio.yl3ask.ft8yl.R

class EmptyLogoTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val context = ContextThemeWrapper(runner.targetContext, R.style.Theme_FT8YL)

    /** Whether [view] draws more than one colour in the lines [from] to its bottom or [to]. */
    private fun draws(view: View, width: Int = 600, height: Int = 600, from: Int = 0, to: Int = height): Boolean {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val pixels = IntArray(width * (to - from))
        bitmap.getPixels(pixels, 0, width, 0, from, width, to - from)
        return pixels.any { it != pixels[0] }
    }

    private fun list(rows: Int, ready: Boolean = true, rowHeight: Int = 100) = RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context)
        adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = rows
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(
                View(context).apply { layoutParams = RecyclerView.LayoutParams(600, rowHeight) }
            ) {}
        }
        EmptyLogo.behind(this) { ready }
    }

    @Test
    fun theLogoFillsWhatRowsLeaveFree() = runner.runOnMainSync {
        assertTrue("nothing in an empty list", draws(list(rows = 0)))
        assertTrue("one row hid the logo", draws(list(rows = 1)))
        assertFalse("the logo shows through rows", draws(list(rows = 3), to = 300))
        assertTrue("half a list hid the logo", draws(list(rows = 3), from = 300))
        assertFalse("the logo is behind a full list", draws(list(rows = 9)))
        assertFalse("the logo flashes while rows load", draws(list(rows = 0, ready = false)))
        assertFalse("a sliver of a list blurs the logo", draws(list(rows = 0), height = 20))
    }

    @Test
    fun anEmptyWaterfallShowsTheLogo() = runner.runOnMainSync {
        assertTrue(draws(WaterfallView(context, null)))
    }
}
