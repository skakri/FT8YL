package radio.yl3ask.ft8yl.count

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import java.io.IOException
import java.io.UncheckedIOException
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import radio.yl3ask.ft8yl.AppContext.preferences
import radio.yl3ask.ft8yl.R
import radio.yl3ask.ft8yl.RadioSession
import radio.yl3ask.ft8yl.database.DatabaseWork
import radio.yl3ask.ft8yl.databinding.FragmentCountBinding
import radio.yl3ask.ft8yl.databinding.StatsRowBinding
import radio.yl3ask.ft8yl.maidenhead.LatLng
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid

/** QSO log statistics: totals, awards, activity, bands and distance. */
class CountFragment : Fragment() {
    private var request: DatabaseWork.Request? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val binding = FragmentCountBinding.inflate(inflater, container, false)
        val db = RadioSession.host(this).databaseOpr.db
        val assets = requireContext().applicationContext.assets
        val today = LocalDate.now(ZoneOffset.UTC)
        request = DatabaseWork.ORDERED.query({ signal ->
            val table = try {
                assets.open("cty.dat").reader().use(::CountryTable)
            } catch (error: IOException) {
                throw UncheckedIOException(error)
            }
            val myGrid = preferences().myMaidenheadGrid
            val stats = LogStats(table, today, distanceFrom(myGrid))
            db.rawQuery(
                "SELECT [call], band, qso_date, time_on, gridsquare, isQSL=1 OR isLotW_QSL=1 FROM QSLTable",
                null,
                signal
            ).use { row ->
                while (row.moveToNext()) {
                    stats.add(
                        row.getString(0),
                        row.getString(1),
                        row.getString(2),
                        row.getString(3),
                        row.getString(4),
                        row.getInt(5) == 1
                    )
                }
            }
            stats
        }, { show(binding, it, today) }, DatabaseWork::report)
        return binding.root
    }

    private fun distanceFrom(myGrid: String) = object : LogStats.Distance {
        override fun fromMe(grid: String) = MaidenheadGrid.getDist(grid, myGrid)

        override fun from(latitude: Double, longitude: Double, grid: String): Double {
            val there = MaidenheadGrid.gridToLatLng(grid) ?: return 0.0
            return MaidenheadGrid.getDist(LatLng(latitude, longitude), there)
        }
    }

    override fun onDestroyView() {
        request?.cancel()
        request = null
        super.onDestroyView()
    }

    private fun show(binding: FragmentCountBinding, stats: LogStats, today: LocalDate) {
        binding.statsEmpty.isVisible = stats.qsos == 0
        binding.statsContent.isVisible = stats.qsos > 0
        if (stats.qsos == 0) return

        binding.statsQsos.text = number(stats.qsos)
        binding.statsCallsigns.text = number(stats.callsigns())
        binding.statsConfirmed.text =
            getString(R.string.stats_percent, (100f * stats.confirmed / stats.qsos).roundToInt())
        binding.statsConfirmedLabel.text = getString(R.string.stats_confirmed_of, number(stats.confirmed))

        award(binding.statsAwards, R.string.stats_dxcc, stats.countries(), stats.entities) { it }
        award(binding.statsAwards, R.string.stats_cq_zones, stats.cqZones(), LogStats.CQ_ZONES, ::zone)
        award(binding.statsAwards, R.string.stats_itu_zones, stats.ituZones(), LogStats.ITU_ZONES, ::zone)

        days(binding, stats.days, today)
        hours(binding, stats.hours)
        bands(binding, stats.bands())
    }

    /** Worked and confirmed out of all there are; opens to the full list. */
    private fun award(
        parent: LinearLayout,
        title: Int,
        rows: List<LogStats.Tally>,
        total: Int,
        name: (String) -> String,
    ) {
        val confirmed = LogStats.confirmed(rows)
        val award =
            row(parent, getString(title), getString(R.string.stats_of, rows.size, total), confirmed, rows.size, total)
        award.rowCaption.text = getString(R.string.stats_award_caption, confirmed, total - rows.size)
        val list = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            isVisible = false
            setPaddingRelative((16 * resources.displayMetrics.density).toInt(), 0, 0, 0)
        }
        parent.addView(list)
        award.rowArrow.isVisible = true
        award.root.setBackgroundResource(
            android.util.TypedValue().also {
                requireContext().theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
            }.resourceId
        )
        award.root.setOnClickListener {
            if (list.childCount == 0) {
                val most = rows.firstOrNull()?.worked ?: 0
                for (tally in rows) {
                    row(list, name(tally.name), number(tally.worked), tally.confirmed, tally.worked, most)
                        .rowCaption.text = confirmedText(tally.confirmed)
                }
            }
            list.isVisible = !list.isVisible
            award.rowArrow.rotation = if (list.isVisible) 180f else 0f
            val state = if (list.isVisible) R.string.stats_open else R.string.stats_closed
            ViewCompat.setStateDescription(award.root, getString(state))
        }
        ViewCompat.setStateDescription(award.root, getString(R.string.stats_closed))
    }

    private fun days(binding: FragmentCountBinding, values: IntArray, today: LocalDate) {
        val format = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
        val day = { index: Int -> today.minusDays((values.size - 1 - index).toLong()).format(format) }
        val summary = getString(R.string.stats_days_summary, number(values.sum()), number(values.last()))
        binding.statsDaysCaption.text = summary
        val chart = ColumnChart(requireContext(), values, listOf(0, 10, 20, values.size - 1).associateWith(day)) {
            binding.statsDaysCaption.text =
                if (it == null) summary else getString(R.string.stats_selected, day(it), number(values[it]))
        }
        chart.contentDescription = values.indices.filter { values[it] > 0 }.joinToString { "${day(it)}: ${values[it]}" }
        binding.statsDays.addView(chart)
    }

    private fun hours(binding: FragmentCountBinding, values: IntArray) {
        val hour = { index: Int -> String.format(Locale.ROOT, "%02d:00–%02d:00", index, (index + 1) % 24) }
        val summary = getString(R.string.stats_hours_summary, hour(values.indices.maxBy { values[it] }))
        binding.statsHoursCaption.text = summary
        val labels = listOf(0, 6, 12, 18, 23).associateWith { String.format(Locale.ROOT, "%02d", it) }
        val chart = ColumnChart(requireContext(), values, labels) {
            binding.statsHoursCaption.text =
                if (it == null) summary else getString(R.string.stats_selected, hour(it), number(values[it]))
        }
        chart.contentDescription =
            values.indices.filter { values[it] > 0 }.joinToString { "${hour(it)}: ${values[it]}" }
        binding.statsHours.addView(chart)
    }

    private fun bands(binding: FragmentCountBinding, bands: List<LogStats.Band>) {
        val most = bands.maxOfOrNull { it.worked } ?: 0
        for (band in bands) {
            row(binding.statsBands, band.name, number(band.worked), band.confirmed, band.worked, most).rowCaption.text =
                getString(R.string.stats_band_caption, number(band.confirmed), band.countries())
        }
        val reached = bands.filter { it.farCall != null }
        val farthest = reached.maxOfOrNull { it.farKm } ?: 0.0
        binding.statsDistanceCard.isVisible = reached.isNotEmpty()
        for (band in reached) {
            val row = row(binding.statsDistance, band.name, MaidenheadGrid.formatDistance(band.farKm), 0, 0, 1)
            row.rowBar.show(band.farKm.roundToInt(), band.farKm.roundToInt(), farthest.roundToInt())
            row.rowCaption.text =
                listOf(band.farCall, band.farCountry, band.farGrid).filter { it.isNotEmpty() }.joinToString(", ")
        }
    }

    private fun row(
        parent: LinearLayout,
        name: String,
        value: String,
        confirmed: Int,
        worked: Int,
        total: Int,
    ): StatsRowBinding {
        val row = StatsRowBinding.inflate(layoutInflater, parent, false)
        row.rowName.text = name
        row.rowValue.text = value
        row.rowBar.show(confirmed, worked, total)
        parent.addView(row.root)
        return row
    }

    private fun zone(number: String) = getString(R.string.stats_zone, number)

    private fun confirmedText(count: Int) = if (count ==
        0
    ) {
        getString(R.string.stats_none_confirmed)
    } else {
        getString(R.string.stats_confirmed_of, number(count))
    }

    private fun number(value: Int): String = NumberFormat.getIntegerInstance(Locale.ENGLISH).format(value)
}
