package app.linguo.ui.stats

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.linguo.LinguoApp
import app.linguo.core.Opportunity
import app.linguo.core.Period
import app.linguo.core.StatsReport
import app.linguo.ui.common.Panel
import app.linguo.ui.common.SectionTitle
import app.linguo.ui.theme.X
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(app: LinguoApp) : ViewModel() {
    val period = MutableStateFlow(Period.MONTH)
    val report: StateFlow<StatsReport?> = combine(period, app.repo.reviewCount(), app.repo.wordRows()) { p, _, _ -> p }
        .mapLatest { app.repo.stats(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

private val shortDate = DateTimeFormatter.ofPattern("d MMM")

@Composable
fun StatsScreen(app: LinguoApp, practise: (List<Long>) -> Unit) {
    val vm: StatsViewModel = viewModel { StatsViewModel(app) }
    val period by vm.period.collectAsStateWithLifecycle()
    val r by vm.report.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
        Text("Stats", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
            Period.entries.forEach { p ->
                FilterChip(
                    selected = p == period,
                    onClick = { vm.period.value = p },
                    label = { Text(p.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }
        val report = r ?: return@Column

        // Headline: words known
        Panel(Modifier.padding(top = 14.dp)) {
            Text("Words known", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${report.knownNow}", fontSize = 44.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                val d = report.knownDelta
                Text(
                    (if (d >= 0) "+$d" else "$d") + " in ${periodPhrase(report.period)}",
                    color = if (d > 0) X.c.good else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            LineChart(report.knownSeries, MaterialTheme.colorScheme.primary, Modifier.padding(top = 6.dp), "Words known over time")
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(report.knownSeries.firstOrNull()?.day?.format(shortDate) ?: "", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text("Today", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                "A word counts as known once you'd remember it for more than 3 weeks.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
            )
        }

        // Retention and practice
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
            Panel(Modifier.weight(1f)) {
                Text("Retention", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(report.retention?.let { "${(it * 100).roundToInt()}%" } ?: "–", fontSize = 32.sp, fontWeight = FontWeight.Bold)
                val now = report.retention; val prev = report.retentionPrev
                val trend = if (now != null && prev != null) {
                    val pts = ((now - prev) * 100).roundToInt()
                    when { pts > 0 -> "▲ $pts pts vs before"; pts < 0 -> "▼ ${-pts} pts vs before"; else -> "Same as before" }
                } else if (report.reviewsInPeriod == 0) "No reviews yet" else "${report.reviewsInPeriod} reviews"
                Text(trend, fontSize = 13.sp, color = if (now != null && prev != null && now >= prev) X.c.good else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Panel(Modifier.weight(1f)) {
                Text("Days practised", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${report.daysPractised}", fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    Text(" of ${report.daysInPeriod}", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                }
                Text("${report.minutes} min in total", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Pipeline
        SectionTitle("From looked up to learned")
        Panel {
            StackedBar(listOf(report.countNew to X.c.line, report.countLearning to MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), report.countKnown to X.c.good))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 10.dp)) {
                Legend("New", report.countNew, X.c.muted)
                Legend("Learning", report.countLearning, MaterialTheme.colorScheme.primary)
                Legend("Known", report.countKnown, X.c.good)
            }
            if (report.countUnchosen > 0) Text(
                "${report.countUnchosen} more ${if (report.countUnchosen == 1) "word waits" else "words wait"} for a meaning to be chosen.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
            )
        }

        // What to work on
        SectionTitle("What to work on")
        if (report.opportunities.isEmpty()) {
            Panel { Text("Nothing stands out yet. Keep reviewing and this fills with your weak spots.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        report.opportunities.forEach { o -> OpportunityCard(o, practise); Spacer(Modifier.size(8.dp)) }

        // Forecast
        SectionTitle("Cards due, next 7 days")
        Panel { ForecastBars(report.forecast, MaterialTheme.colorScheme.primary) }

        // Consistency
        SectionTitle("Reviews per day")
        Panel {
            Heatmap(report.heatmap, X.c.good, "Reviews per day")
            Text("Each square is a day. Darker means more reviews.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }

        // Lookups vs learned
        SectionTitle("Looked up vs learned, per week")
        Panel {
            TwoLines(report.lookupsPerWeek, report.learnedPerWeek, X.c.amber, X.c.good, "Lookups and words learned per week")
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 8.dp)) {
                Legend("Lookups", report.lookupsPerWeek.sumOf { it.value }, X.c.amber)
                Legend("Learned", report.learnedPerWeek.sumOf { it.value }, X.c.good)
            }
            Text("When learned keeps up with lookups, new words stick.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

private fun periodPhrase(p: Period) = when (p) {
    Period.WEEK -> "7 days"; Period.MONTH -> "30 days"; Period.YEAR -> "12 months"; Period.ALL -> "total"
}

@Composable
private fun Legend(label: String, n: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Canvas(Modifier.size(10.dp)) { drawCircle(color) }
        Spacer(Modifier.width(6.dp))
        Text("$label ", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("$n", fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun OpportunityCard(o: Opportunity, practise: (List<Long>) -> Unit) {
    var open by rememberSaveable(o.id) { mutableStateOf(false) }
    Panel(Modifier.animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { open = !open }) {
                Text(o.title, style = MaterialTheme.typography.titleMedium)
                Text(o.body, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (open) "Hide words" else "Show words", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
            }
            if (o.cardIds.isNotEmpty()) {
                Button(
                    onClick = { practise(o.cardIds) },
                    modifier = Modifier.heightIn(min = 44.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = X.c.amber, contentColor = X.c.onAmber),
                ) { Text("Practise", fontWeight = FontWeight.Bold) }
            }
        }
        if (open) Column(Modifier.padding(top = 8.dp)) {
            o.items.forEach { Text("• $it", fontSize = 14.sp, modifier = Modifier.padding(vertical = 2.dp)) }
        }
    }
}
