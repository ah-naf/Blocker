package com.example.blocker.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.example.blocker.ui.countUp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blocker.AppModel
import com.example.blocker.Streaks
import com.example.blocker.UsageReport
import com.example.blocker.categoryName
import com.example.blocker.fmtMinutes
import com.example.blocker.ui.AppIcon
import com.example.blocker.ui.BarChart
import com.example.blocker.ui.Bubblegum
import com.example.blocker.ui.BrutalChip
import com.example.blocker.ui.Ink
import com.example.blocker.ui.Lime
import com.example.blocker.ui.OutlineTitle
import com.example.blocker.ui.Receipt
import com.example.blocker.ui.SealType
import com.example.blocker.ui.SectionLabel
import com.example.blocker.ui.Vermilion
import com.example.blocker.ui.brutal
import com.example.blocker.ui.hardShadow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(model: AppModel) {
    var range by rememberSaveable { mutableIntStateOf(1) } // 0 today · 1 last 7 days · 2 last 30 days
    val u = model.usage
    val values = when (range) { 0 -> u.hourly; 1 -> u.days.takeLast(7); else -> u.days }
    val labels = when (range) {
        0 -> List(24) { if (it % 6 == 0 || it == 23) "%02d".format(it) else "" }
        1 -> u.dayStarts.takeLast(7).mapIndexed { i, d ->
            if (i == 6) "TODAY" else SimpleDateFormat("EEE", Locale.ENGLISH).format(Date(d)).uppercase()
        }
        // A date every 7 days, counting back from today.
        else -> u.dayStarts.mapIndexed { i, d ->
            val back = UsageReport.DAYS - 1 - i
            when {
                back == 0 -> "TODAY"
                back % 7 == 0 -> SimpleDateFormat("d MMM", Locale.ENGLISH).format(Date(d)).uppercase()
                else -> ""
            }
        }
    }
    val axisNote = when (range) { 0 -> "HOUR OF THE DAY · MINUTES USED"; else -> "DAY · MINUTES USED" }
    val highlight = if (range == 0) Calendar.getInstance().get(Calendar.HOUR_OF_DAY) else values.size - 1
    val budget = if (range == 0) null else model.budget
    val headline = if (range == 0) values.sum() else values.sum() / values.size.coerceAtLeast(1)
    val caption = when (range) { 0 -> "SCREEN TIME TODAY"; 1 -> "AVERAGE PER DAY · LAST 7 DAYS"; else -> "AVERAGE PER DAY · LAST 30 DAYS" }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item { OutlineTitle("HISTORY", fill = Lime) }
        item { StreakCard(model.streaks) }

        if (!model.protection.usage) {
            item { UsageAccessCard() }
            return@LazyColumn
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("TODAY", "7 DAYS", "30 DAYS").forEachIndexed { i, t ->
                    BrutalChip(t, selected = range == i, onClick = { range = i }, modifier = Modifier.weight(1f))
                }
            }
        }

        item {
            Column(Modifier.fillMaxWidth().brutal(Receipt, shadow = 6.dp).padding(16.dp)) {
                SectionLabel(caption)
                Spacer(Modifier.height(2.dp))
                Text(fmtMinutes(headline), style = SealType.Headline.copy(fontSize = 44.sp, lineHeight = 46.sp))
                Spacer(Modifier.height(18.dp))
                BarChart(values, labels, highlight, budget)
                Spacer(Modifier.height(4.dp))
                Text(axisNote, style = SealType.Label.copy(fontSize = 9.sp), color = Ink.copy(alpha = 0.6f))
                if (budget != null) {
                    Spacer(Modifier.height(10.dp))
                    Text("- - -  your daily goal: ${fmtMinutes(budget)}. Red bars went over it.", style = SealType.Body.copy(fontSize = 11.sp))
                }
            }
        }

        item { SectionLabel("APPS USED TODAY") }

        val maxMin = u.apps.maxOfOrNull { it.minutes }?.coerceAtLeast(1) ?: 1
        items(u.apps, key = { it.pkg }) { app ->
            val sealed = app.pkg in model.blocked
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(model.icon(app.pkg), app.label, size = 38.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(app.label.uppercase(), style = SealType.Title.copy(fontSize = 15.sp), maxLines = 1, modifier = Modifier.weight(1f))
                        Text(fmtMinutes(app.minutes), style = SealType.Label.copy(fontSize = 13.sp))
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(12.dp).border(2.dp, Ink)) {
                        Box(Modifier.fillMaxWidth(app.minutes.toFloat() / maxMin).fillMaxHeight().background(if (sealed) Ink else Lime))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${categoryName(app.category)} · OPENED ${app.opens}×" + if (sealed) " · BLOCKED" else "",
                        style = SealType.Label.copy(fontSize = 10.sp),
                        color = Ink.copy(alpha = 0.65f),
                    )
                }
            }
        }

        patternNote(model)?.let { note -> item { PatternNote(note) } }
    }
}

/** Two rubber stamps on a receipt: days with no tries on blocked apps, and days under the screen-time goal. */
@Composable
private fun StreakCard(s: Streaks) {
    Column(Modifier.fillMaxWidth().brutal(Receipt, shadow = 6.dp).padding(16.dp)) {
        SectionLabel("STREAKS · DAYS IN A ROW")
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Stamp(s.clean, "CLEAN", "BEST ${s.cleanBest}", Vermilion, tilt = -5f, Modifier.weight(1f))
            if (s.goal != null) Stamp(s.goal, "UNDER GOAL", "BEST ${s.goalBest}", Ink, tilt = 4f, Modifier.weight(1f))
            else Stamp(null, "UNDER GOAL", "NEEDS USAGE ACCESS", Ink.copy(alpha = 0.4f), tilt = 4f, Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Clean: no tries on blocked apps. Under goal: less screen time than your daily goal. Today counts while it lasts.",
            style = SealType.Body.copy(fontSize = 11.sp, lineHeight = 15.sp),
            color = Ink.copy(alpha = 0.7f),
        )
    }
}

/** "12 DAYS CLEAN" as a double-ruled rubber stamp, slightly tilted. */
@Composable
private fun Stamp(days: Int?, what: String, note: String, ink: Color, tilt: Float, modifier: Modifier = Modifier) {
    // Wobbles into its tilt when the tab opens; the number counts up.
    val rot = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rot.animateTo(tilt, spring(dampingRatio = 0.3f, stiffness = 300f)) }
    val shown = countUp(days ?: 0)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { rotationZ = rot.value }
                .border(4.dp, ink)
                .padding(4.dp)
                .border(1.5.dp, ink)
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(if (days == null) "–" else shown.toString(), style = SealType.Numeral.copy(fontSize = 52.sp, lineHeight = 54.sp), color = ink, maxLines = 1)
            Text(if (days == 1) "DAY" else "DAYS", style = SealType.Label.copy(fontSize = 11.sp), color = ink)
            Text(what, style = SealType.Title.copy(fontSize = 15.sp), color = ink, maxLines = 1)
        }
        Spacer(Modifier.height(10.dp))
        Text(note, style = SealType.Label.copy(fontSize = 10.sp), color = Ink.copy(alpha = 0.65f), maxLines = 1)
    }
}

/** "You reach for X most between 21:00 and 23:00": busiest two-hour window over the last week. */
private fun patternNote(model: AppModel): String? {
    val u = model.usage
    val top = u.weekTop ?: return null
    val h = u.weekHourly
    val start = (0 until 24).maxByOrNull { h[it] + h[(it + 1) % 24] } ?: return null
    if (h[start] + h[(start + 1) % 24] == 0) return null
    val window = "%02d:00 and %02d:00".format(start, (start + 2) % 24)
    return if (top.pkg in model.blocked) "You use your phone most between $window. ${top.label} is already blocked. Nice."
    else "You use ${top.label} most between $window. Try blocking it during those hours."
}

/** A taped-on sticky note with an observation. */
@Composable
private fun PatternNote(text: String) {
    Box(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { rotationZ = 1.4f }
                .hardShadow(5.dp)
                .background(Bubblegum)
                .border(2.5.dp, Ink)
                .padding(start = 18.dp, end = 18.dp, top = 26.dp, bottom = 18.dp),
        ) {
            SectionLabel("YOUR HABIT · LAST 7 DAYS")
            Spacer(Modifier.height(6.dp))
            Text(text, style = SealType.Voice.copy(fontSize = 20.sp, lineHeight = 26.sp))
        }
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-10).dp)
                .size(width = 78.dp, height = 24.dp)
                .graphicsLayer { rotationZ = -4f }
                .background(Color(0xCCE3D9C0))
                .border(1.dp, Ink.copy(alpha = 0.25f)),
        )
    }
}
