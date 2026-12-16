package app.linguo.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.linguo.ui.theme.X

/** Colour for a German article (der blue, die orange, das green). */
@Composable
fun genderColor(gender: String?): Color = when {
    gender == null -> MaterialTheme.colorScheme.onSurface
    gender.startsWith("der") -> X.c.der
    gender.startsWith("das") -> X.c.das
    gender.startsWith("die") -> X.c.die
    else -> MaterialTheme.colorScheme.onSurface
}

/** Article shown before a German noun, e.g. "das" in green. */
@Composable
fun Article(gender: String?, modifier: Modifier = Modifier, size: Int = 14) {
    if (gender == null) return
    Text(
        gender.removeSuffix(" (pl)"),
        color = genderColor(gender),
        fontWeight = FontWeight.SemiBold,
        fontSize = size.sp,
        modifier = modifier,
    )
}

enum class Status(val label: String) { NEEDS_MEANING("Pick meaning"), NEW("New"), LEARNING("Learning"), KNOWN("Known"), IGNORED("Not learning") }

@Composable
fun StatusPill(status: Status, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        Status.KNOWN -> X.c.goodSoft to X.c.good
        Status.LEARNING -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        Status.NEW -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        Status.NEEDS_MEANING -> X.c.amberSoft to MaterialTheme.colorScheme.onSecondaryContainer
        Status.IGNORED -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        status.label,
        color = fg,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier.background(bg, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** White card with a thin warm border, as in the mockups. */
@Composable
fun Panel(modifier: Modifier = Modifier, padding: Int = 16, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(16.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .padding(padding.dp),
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

@Composable
fun Dot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.padding(end = 6.dp).background(color, RoundedCornerShape(50)).padding(4.dp))
}
