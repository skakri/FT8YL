package radio.yl3ask.ft8yl.ui

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.button.MaterialButtonToggleGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import radio.yl3ask.ft8yl.R

/** Short settings choices are Material segmented buttons: one choice, always one. */
class SegmentedChoicesTest {
    @Test
    fun trackerChoicesAreSegmentedButtons() {
        val runner = InstrumentationRegistry.getInstrumentation()
        runner.runOnMainSync {
            val context = ContextThemeWrapper(runner.targetContext, R.style.Theme_FT8YL)
            val root = LayoutInflater.from(context).inflate(R.layout.tracker_settings, null)
            for ((id, options) in listOf(R.id.baseMap to 2, R.id.tips to 3)) {
                val group = root.findViewById<android.view.View>(id)
                assertTrue(
                    "${context.resources.getResourceEntryName(id)} is ${group.javaClass.simpleName}",
                    group is MaterialButtonToggleGroup
                )
                group as MaterialButtonToggleGroup
                assertTrue(group.isSingleSelection)
                assertTrue(group.isSelectionRequired)
                assertEquals(options, group.childCount)
            }
        }
    }

    @Test
    fun layoutTextFieldsAreMaterialTextFields() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val layouts =
            listOf(
                R.layout.fragment_config,
                R.layout.fragment_log,
                R.layout.login_icom_dialog_layout,
                R.layout.select_network_radio
            )
        runner.runOnMainSync {
            val context = ContextThemeWrapper(runner.targetContext, R.style.Theme_FT8YL)
            for (layout in layouts) {
                val root = LayoutInflater.from(context).inflate(layout, null)
                val fields = mutableListOf<android.widget.EditText>()
                fun collect(view: android.view.View) {
                    if (view is android.widget.EditText) fields.add(view)
                    if (view is android.view.ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i))
                }
                collect(root)
                assertTrue("no fields in ${context.resources.getResourceEntryName(layout)}", fields.isNotEmpty())
                for (field in fields) {
                    var parent = field.parent
                    while (parent != null &&
                        parent !is com.google.android.material.textfield.TextInputLayout
                    ) {
                        parent = parent.parent
                    }
                    assertTrue(
                        "${context.resources.getResourceEntryName(layout)}: ${field.id.takeIf { it > 0 }?.let {
                            context.resources.getResourceEntryName(it)
                        }}",
                        field is com.google.android.material.textfield.TextInputEditText && parent != null
                    )
                }
            }
        }
    }

    @Test
    fun settingsChoicesAreConnectedGroups() {
        val runner = InstrumentationRegistry.getInstrumentation()
        runner.runOnMainSync {
            val context = ContextThemeWrapper(runner.targetContext, R.style.Theme_FT8YL)
            val root = LayoutInflater.from(context).inflate(R.layout.fragment_config, null)
            val groups =
                listOf(
                    R.id.controlModeRadioGroup,
                    R.id.connectModeRadioGroup,
                    R.id.audioBitsRadioGroup,
                    R.id.audioRateRadioGroup,
                    R.id.digibrigRateGroup,
                    R.id.darkModeRadioGroup,
                    R.id.distanceUnitRadioGroup
                )
            for (id in groups) {
                val group = root.findViewById<android.view.View>(id)
                val name = context.resources.getResourceEntryName(id)
                assertTrue("$name is ${group.javaClass.simpleName}", group is MaterialButtonToggleGroup)
                group as MaterialButtonToggleGroup
                assertTrue("$name allows several", group.isSingleSelection)
            }
        }
    }
}
