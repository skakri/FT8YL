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

    /** Whether [view] draws more than one colour. */
    private fun draws(view: View, width: Int = 600, height: Int = 600): Boolean {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return pixels.any { it != pixels[0] }
    }

    private fun list(rows: Int, ready: Boolean = true) = RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context)
        adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = rows
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
                object : RecyclerView.ViewHolder(View(context)) {}
        }
        EmptyLogo.behind(this) { ready }
    }

    @Test
    fun onlyAnEmptyLoadedListShowsTheLogo() = runner.runOnMainSync {
        assertTrue("nothing in an empty list", draws(list(rows = 0)))
        assertFalse("the logo is behind rows", draws(list(rows = 1)))
        assertFalse("the logo flashes while rows load", draws(list(rows = 0, ready = false)))
        assertFalse("a sliver of a list blurs the logo", draws(list(rows = 0), height = 20))
    }

    @Test
    fun anEmptyWaterfallShowsTheLogo() = runner.runOnMainSync {
        assertTrue(draws(WaterfallView(context, null)))
    }
}
