package app.linguo.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.linguo.core.Point
import app.linguo.ui.theme.X
import java.time.format.TextStyle
import java.util.Locale

/** A simple line, with the area under it lightly filled. */
@Composable
fun LineChart(points: List<Point>, color: Color, modifier: Modifier = Modifier, description: String) {
    val fill = color.copy(alpha = 0.10f)
    val grid = X.c.line
    Canvas(modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = description }) {
        val max = (points.maxOfOrNull { it.value } ?: 0).coerceAtLeast(1)
        drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 2f)
        drawLine(grid, Offset(0f, 0f), Offset(size.width, 0f), 1f)
        if (points.size < 2) return@Canvas
        val step = size.width / (points.size - 1)
        fun y(v: Int) = size.height - (v.toFloat() / max) * (size.height - 6f)
        val line = Path()
        points.forEachIndexed { i, p -> if (i == 0) line.moveTo(0f, y(p.value)) else line.lineTo(i * step, y(p.value)) }
        val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(area, fill)
        drawPath(line, color, style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Two lines on the same scale, e.g. lookups vs words learned per week. */
@Composable
fun TwoLines(a: List<Point>, b: List<Point>, colorA: Color, colorB: Color, description: String) {
    val grid = X.c.line
    Canvas(Modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = description }) {
        val max = (a.map { it.value } + b.map { it.value }).maxOrNull()?.coerceAtLeast(1) ?: 1
        drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 2f)
        fun draw(ps: List<Point>, c: Color) {
            if (ps.isEmpty()) return
            val step = if (ps.size > 1) size.width / (ps.size - 1) else 0f
            val path = Path()
            ps.forEachIndexed { i, p ->
                val x = if (ps.size > 1) i * step else size.width / 2
                val y = size.height - (p.value.toFloat() / max) * (size.height - 6f)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                drawCircle(c, 5f, Offset(x, y))
            }
            drawPath(path, c, style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        draw(a, colorA); draw(b, colorB)
    }
}

/** Bars with the value above and the weekday below. */
@Composable
fun ForecastBars(points: List<Point>, color: Color) {
    val max = (points.maxOfOrNull { it.value } ?: 0).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().height(130.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        points.forEachIndexed { i, p ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(p.value.toString(), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val frac = p.value.toFloat() / max
                Box(Modifier.fillMaxWidth().height((80 * frac).coerceAtLeast(2f).dp)) {
                    Canvas(Modifier.matchParentSize()) {
                        drawRoundRect(if (i == 0) color else color.copy(alpha = 0.55f), cornerRadius = CornerRadius(8f, 8f))
                    }
                }
                Text(
                    if (i == 0) "Today" else p.day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** One bar split into new / learning / known. */
@Composable
fun StackedBar(parts: List<Pair<Int, Color>>) {
    val total = parts.sumOf { it.first }.coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        var x = 0f
        val gap = 4f
        parts.filter { it.first > 0 }.forEach { (n, c) ->
            val w = size.width * n / total
            drawRoundRect(c, Offset(x, 0f), Size((w - gap).coerceAtLeast(2f), size.height), CornerRadius(8f, 8f))
            x += w
        }
        if (parts.all { it.first == 0 }) drawRoundRect(Color.LightGray.copy(alpha = 0.3f), cornerRadius = CornerRadius(8f, 8f))
    }
}

/** Reviews per day as a grid of squares, weeks as columns (no streak counting). */
@Composable
fun Heatmap(points: List<Point>, color: Color, description: String) {
    if (points.isEmpty()) return
    val empty = X.c.line
    val firstDow = points.first().day.dayOfWeek.value - 1 // Monday = 0
    val cells = List(firstDow) { null as Point? } + points
    val weeks = (cells.size + 6) / 7
    val max = (points.maxOfOrNull { it.value } ?: 0).coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = description }) {
        val cell = minOf(size.height / 7f, size.width / weeks.coerceAtLeast(1))
        val pad = cell * 0.15f
        cells.forEachIndexed { i, p ->
            if (p == null) return@forEachIndexed
            val col = i / 7; val row = i % 7
            val c = if (p.value == 0) empty else color.copy(alpha = 0.25f + 0.75f * p.value / max)
            drawRoundRect(c, Offset(col * cell + pad / 2, row * cell + pad / 2), Size(cell - pad, cell - pad), CornerRadius(4f, 4f))
        }
    }
}
