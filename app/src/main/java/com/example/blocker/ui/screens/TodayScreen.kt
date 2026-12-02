package com.example.blocker.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import com.example.blocker.ui.countUp

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import com.example.blocker.ui.StampToggle
import com.example.blocker.ui.AppIcon
import com.example.blocker.categoryName
import com.example.blocker.InstalledApp
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blocker.AppModel
import com.example.blocker.UsageReport
import com.example.blocker.fmtMinutes
import com.example.blocker.durationLabel
import com.example.blocker.formatTime
import com.example.blocker.ui.Barcode
import com.example.blocker.ui.BrutalButton
import com.example.blocker.ui.Cobalt
import com.example.blocker.ui.Ink
import com.example.blocker.ui.Leader
import com.example.blocker.ui.Lime
import com.example.blocker.ui.Paper
import com.example.blocker.ui.PunchStrip
import com.example.blocker.ui.Receipt
import com.example.blocker.ui.Ruler
import com.example.blocker.ui.SealType
import com.example.blocker.ui.SectionLabel
import com.example.blocker.ui.SegmentBar
import com.example.blocker.ui.Tag
import com.example.blocker.ui.Vermilion
import com.example.blocker.ui.ZigZagShape
import com.example.blocker.ui.brutal
import com.example.blocker.ui.hardShadow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Shared list padding: the extra right/bottom room is for the hard shadows. */
val ScreenPadding = PaddingValues(start = 20.dp, end = 26.dp, top = 10.dp, bottom = 28.dp)

@Composable
fun TodayScreen(model: AppModel, onOpenSettings: () -> Unit) {
    val u = model.usage
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        item { Masthead() }
        if (!model.protection.usage) {
            item { UsageAccessCard() }
        } else {
            item { Hero(u) }
            item { BudgetCard(model, onOpenSettings) }
            item { StripCard(u) }
            item { ReceiptCard(model) }
        }
        item { NotificationsCard(model) }
        item { FocusCard(model) }
    }
}

@Composable
private fun NotificationsCard(model: AppModel) {
    val ctx = LocalContext.current
    var showApps by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().brutal(Receipt).padding(16.dp)) {
        SectionLabel("NOTIFICATIONS BLOCKED · TODAY")
        Spacer(Modifier.height(4.dp))
        Text("${countUp(model.notifsToday)}", style = SealType.Numeral)
        Text("${model.notifsTotal} all time", style = SealType.Label, color = Ink.copy(alpha = 0.7f))
        Spacer(Modifier.height(10.dp))
        if (model.protection.notifBlock) {
            Text("Blocked apps can't ping you. Their notifications never reach your screen.", style = SealType.Body.copy(fontSize = 12.sp))
        } else {
            Text("Turn on Notification access so blocked apps can't ping you.", style = SealType.Body.copy(fontSize = 12.sp))
            Spacer(Modifier.height(14.dp))
            BrutalButton("TURN ON  →", { grant(ctx, model, Perm.NOTIF_BLOCK) })
        }
        Spacer(Modifier.height(12.dp))
        Text(
            if (showApps) "HIDE BY APP  ▴" else "SEE BY APP  ▾",
            style = SealType.Label.copy(fontSize = 12.sp),
            color = Cobalt,
            modifier = Modifier.clickable { showApps = !showApps }.padding(vertical = 6.dp),
        )
        AnimatedVisibility(showApps, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                Spacer(Modifier.height(8.dp))
                NotifsByApp(model)
            }
        }
    }
}

@Composable
private fun NotifsByApp(model: AppModel) {
    val rows = model.notifsByApp
    Column(Modifier.fillMaxWidth().border(2.5.dp, Ink).padding(12.dp)) {
        Row(Modifier.fillMaxWidth()) {
            SectionLabel("APP", Modifier.weight(1f))
            SectionLabel("TODAY", Modifier.width(56.dp))
            SectionLabel("ALL TIME", Modifier.width(64.dp))
        }
        Spacer(Modifier.height(6.dp))
        if (rows.isEmpty()) Text("Nothing blocked yet.", style = SealType.Body.copy(fontSize = 12.sp))
        rows.forEach { r ->
            val label = model.label(r.pkg)
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(model.icon(r.pkg), label, size = 28.dp)
                Text(
                    label.uppercase(),
                    style = SealType.Title.copy(fontSize = 13.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                )
                Text("${r.today}", style = SealType.Label.copy(fontSize = 13.sp), modifier = Modifier.width(56.dp))
                Text("${r.total}", style = SealType.Label.copy(fontSize = 13.sp), modifier = Modifier.width(64.dp))
            }
        }
    }
}

@Composable
private fun Masthead() {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Row(verticalAlignment = Alignment.Top) {
                Text("BLOCKER", style = SealType.Headline.copy(fontSize = 34.sp))
                Text("®", style = SealType.Label, modifier = Modifier.padding(start = 2.dp, top = 2.dp))
            }
            Text(SimpleDateFormat("EEE dd MMM yyyy", Locale.ENGLISH).format(Date()).uppercase(), style = SealType.Label)
        }
        Spacer(Modifier.height(8.dp))
        Ruler()
    }
}

@Composable
fun UsageAccessCard() {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().brutal(Receipt).padding(16.dp)) {
        SectionLabel("SCREEN TIME · TODAY")
        Spacer(Modifier.height(6.dp))
        Text("Blocker can't see your screen time yet.", style = SealType.Voice.copy(fontSize = 20.sp, lineHeight = 26.sp))
        Spacer(Modifier.height(8.dp))
        Text("Allow Usage access to see your screen time here. Blocking works without it.", style = SealType.Body.copy(fontSize = 12.sp))
        Spacer(Modifier.height(14.dp))
        BrutalButton("GRANT USAGE ACCESS  →", { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) })
    }
}

@Composable
private fun Hero(u: UsageReport) {
    val total = countUp(u.totalToday)
    Column {
        SectionLabel("SCREEN TIME · TODAY")
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${total / 60}", style = SealType.Numeral)
            Text("H", style = SealType.Headline.copy(fontSize = 30.sp), modifier = Modifier.padding(start = 4.dp, end = 14.dp, bottom = 12.dp))
            Text((total % 60).toString().padStart(2, '0'), style = SealType.Numeral)
            Text("M", style = SealType.Headline.copy(fontSize = 30.sp), modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (u.yesterday > 0) {
                val pct = (total - u.yesterday) * 100 / u.yesterday
                if (pct <= 0) Tag("▼ ${abs(pct)}% LESS THAN YESTERDAY", Lime) else Tag("▲ $pct% MORE THAN YESTERDAY", Vermilion)
            }
            Tag("UNLOCKED ${u.pickups}×", Paper)
        }
    }
}

@Composable
private fun BudgetCard(model: AppModel, onOpenSettings: () -> Unit) {
    val total = model.usage.totalToday
    val left = (model.budget - total).coerceAtLeast(0)
    Column(Modifier.fillMaxWidth().brutal(Receipt).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("DAILY GOAL · ${fmtMinutes(model.budget)}")
            Tag(if (left > 0) "${fmtMinutes(left)} LEFT" else "GOAL REACHED", Vermilion)
        }
        Spacer(Modifier.height(14.dp))
        SegmentBar(total.toFloat() / model.budget)
        Spacer(Modifier.height(10.dp))
        Text(
            "Change your goal and warnings in Settings →",
            style = SealType.Body.copy(fontSize = 12.sp),
            color = Ink.copy(alpha = 0.7f),
            modifier = Modifier.clickable(onClick = onOpenSettings),
        )
    }
}

@Composable
private fun StripCard(u: UsageReport) {
    val now = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val peak = u.hourly.indices.maxByOrNull { u.hourly[it] } ?: 0
    val note = when {
        u.hourly[peak] == 0 -> "No screen time yet today. Keep it up."
        peak >= 18 -> "Busiest hour: %02d:00 (${u.hourly[peak]} min). Evenings are your weak spot.".format(peak)
        peak < 12 -> "Busiest hour: %02d:00 (${u.hourly[peak]} min). Mornings are your weak spot.".format(peak)
        else -> "Busiest hour: %02d:00 (${u.hourly[peak]} min). Afternoons are your weak spot.".format(peak)
    }
    Column(Modifier.fillMaxWidth().brutal(Receipt).padding(16.dp)) {
        SectionLabel("HOUR BY HOUR")
        Spacer(Modifier.height(14.dp))
        PunchStrip(u.hourly, now)
        Spacer(Modifier.height(10.dp))
        Text(note, style = SealType.Body.copy(fontSize = 12.sp))
    }
}

@Composable
private fun ReceiptCard(model: AppModel) {
    val zig = ZigZagShape()
    val u = model.usage
    val top = u.apps.take(5)
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { rotationZ = -1.1f }
            .hardShadow(6.dp, Ink, zig)
            .background(Receipt, zig)
            .padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 34.dp),
    ) {
        Text("— TODAY'S TOP APPS —", style = SealType.Label, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text(
            SimpleDateFormat("dd.MM.yyyy  ·  HH:mm", Locale.ENGLISH).format(Date()),
            style = SealType.Body.copy(fontSize = 11.sp),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
        )
        if (top.isEmpty()) Text("NO APPS YET", style = SealType.Body.copy(fontSize = 13.sp), modifier = Modifier.padding(vertical = 5.dp))
        top.forEach { app ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Bottom) {
                Text(app.label.uppercase(), style = SealType.Body.copy(fontSize = 13.sp), maxLines = 1)
                if (app.pkg in model.blocked) Text(" ■", style = SealType.Body.copy(fontSize = 13.sp), color = Vermilion)
                Leader(Modifier.weight(1f).padding(horizontal = 4.dp))
                Text(fmtMinutes(app.minutes), style = SealType.Label.copy(fontSize = 13.sp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text("TOTAL", style = SealType.Title)
            Leader(Modifier.weight(1f).padding(horizontal = 4.dp))
            Text(fmtMinutes(u.totalToday), style = SealType.Title)
        }
        Spacer(Modifier.height(4.dp))
        Text("■ = blocked app", style = SealType.Body.copy(fontSize = 11.sp), color = Ink.copy(alpha = 0.6f))
        Spacer(Modifier.height(14.dp))
        Barcode(seed = u.totalToday.toLong())
    }
}

@Composable
private fun FocusCard(model: AppModel) {
    val active = model.focusMs > 0
    var showApps by rememberSaveable { mutableStateOf(false) }
    val count = model.focusApps.size
    Column(Modifier.fillMaxWidth().brutal(Cobalt, shadow = 6.dp).padding(18.dp)) {
        Text("FOCUS MODE", style = SealType.Label, color = Lime)
        Spacer(Modifier.height(6.dp))
        Text(
            formatTime(if (active) model.focusMs else model.focusLength),
            style = SealType.Numeral.copy(fontSize = 64.sp, lineHeight = 64.sp),
            color = Paper,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Blocks $count ${if (count == 1) "app" else "apps"} for ${durationLabel(model.focusLength)}: your block list, plus games, social, video and news apps.",
            style = SealType.Voice.copy(fontSize = 18.sp, lineHeight = 24.sp),
            color = Paper,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            if (showApps) "HIDE THE APPS  ▴" else "SEE WHICH APPS  ▾",
            style = SealType.Label.copy(fontSize = 12.sp),
            color = Lime,
            modifier = Modifier.clickable { showApps = !showApps }.padding(vertical = 6.dp),
        )
        AnimatedVisibility(showApps, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                Spacer(Modifier.height(8.dp))
                FocusAppList(model)
            }
        }
        Spacer(Modifier.height(18.dp))
        BrutalButton(
            text = if (active) "END FOCUS MODE" else "START FOCUS MODE  →",
            onClick = { if (active) model.endFocus() else model.startFocus() },
            fill = Lime,
        )
        if (active) {
            Text("Ending early needs an unlock.", style = SealType.Body.copy(fontSize = 11.sp), color = Paper.copy(alpha = 0.8f))
        }
    }
}

/** What focus mode blocks, in two groups. Distracting apps get a stamp so Chrome or WhatsApp can stay allowed. */
@Composable
private fun FocusAppList(model: AppModel) {
    val listed = model.installed.filter { it.pkg in model.blocked }
    val distracting = model.distracting.filter { it.pkg !in model.blocked }
    Column(Modifier.fillMaxWidth().background(Receipt).border(2.5.dp, Ink).padding(12.dp)) {
        SectionLabel("YOUR BLOCK LIST · ${listed.size}")
        Spacer(Modifier.height(6.dp))
        if (listed.isEmpty()) Text("Nothing yet. Add apps in the Block tab.", style = SealType.Body.copy(fontSize = 12.sp))
        listed.forEach { app -> FocusRow(model, app, category = "ALWAYS BLOCKED", toggle = null) }

        Spacer(Modifier.height(14.dp))
        SectionLabel("GAMES, SOCIAL, VIDEO, NEWS · ${distracting.size}")
        Text(
            "Apps say which category they're in, so a few surprises (like a browser) can land here. Tap a stamp to keep one allowed.",
            style = SealType.Body.copy(fontSize = 11.sp, lineHeight = 15.sp),
            color = Ink.copy(alpha = 0.7f),
        )
        Spacer(Modifier.height(6.dp))
        if (distracting.isEmpty()) Text("None installed.", style = SealType.Body.copy(fontSize = 12.sp))
        distracting.forEach { app ->
            FocusRow(model, app, categoryName(app.category), toggle = { model.toggleFocusAllow(app.pkg) })
        }
    }
}

@Composable
private fun FocusRow(model: AppModel, app: InstalledApp, category: String, toggle: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(model.icon(app.pkg), app.label, size = 32.dp)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(app.label.uppercase(), style = SealType.Title.copy(fontSize = 14.sp), maxLines = 1)
            Text(category, style = SealType.Label.copy(fontSize = 9.sp), color = Ink.copy(alpha = 0.6f))
        }
        if (toggle != null) {
            val blocked = app.pkg !in model.focusAllowed
            StampToggle(blocked, toggle, onLabel = "BLOCKED", offLabel = "ALLOWED")
        }
    }
}
