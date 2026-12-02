package com.example.blocker.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blocker.Alert
import com.example.blocker.AppModel
import com.example.blocker.NotifSpec
import com.example.blocker.Notify
import com.example.blocker.RECEIPT_HOUR
import com.example.blocker.nudgeSpec
import com.example.blocker.receiptSpec
import com.example.blocker.sealedSpec
import com.example.blocker.ui.BrutalButton
import com.example.blocker.ui.Cobalt
import com.example.blocker.ui.Ink
import com.example.blocker.ui.Lime
import com.example.blocker.ui.OutlineTitle
import com.example.blocker.ui.Receipt
import com.example.blocker.ui.SealType
import com.example.blocker.ui.SectionLabel
import com.example.blocker.ui.StampToggle
import com.example.blocker.ui.brutal

/** The three alerts, previewed with today's real numbers. */
private fun specFor(a: Alert, model: AppModel): NotifSpec {
    val u = model.usage
    return when (a) {
        Alert.NUDGE -> nudgeSpec(u.totalToday, model.budget, u.apps.firstOrNull { it.pkg !in model.blocked })
        Alert.SEALED -> sealedSpec(
            model.blocked.firstOrNull()?.let(model::label) ?: "Instagram",
            model.attempts.coerceAtLeast(1),
            model.focusMs,
        )
        Alert.RECEIPT -> receiptSpec(u.totalToday, u.yesterday, u.apps.firstOrNull(), model.budget)
    }
}

@Composable
fun AlertsScreen(model: AppModel) {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<Alert?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pending?.let { Notify.test(ctx, it, specFor(it, model)) }
        pending = null
        model.reload()
    }

    fun fire(a: Alert) {
        val needsPermission = Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pending = a
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            Notify.test(ctx, a, specFor(a, model))
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item { OutlineTitle("ALERTS", fill = Cobalt) }
        item { Text("Three ways Blocker taps your shoulder.", style = SealType.Voice.copy(fontSize = 20.sp)) }

        Alert.entries.forEachIndexed { i, a ->
            item(key = a.name) {
                val spec = specFor(a, model)
                Column {
                    SectionLabel("0${i + 1}  ${spec.caption}")
                    Spacer(Modifier.height(10.dp))
                    NotifMock(spec)
                    Spacer(Modifier.height(12.dp))
                    BrutalButton("SEND ME THIS ONE", { fire(a) }, fill = Receipt, style = SealType.Label, shadow = 4.dp)
                }
            }
        }

        item { SectionLabel("WHAT TO SEND") }
        item {
            val needsUsage = if (model.protection.usage) "" else " · needs usage access"
            Column(Modifier.fillMaxWidth().brutal(Receipt).padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ToggleRow("NUDGES", "At 80% and 95% of budget$needsUsage", model.alerts[Alert.NUDGE] == true) { model.setAlert(Alert.NUDGE, it) }
                ToggleRow("SEAL ALERTS", "Whenever a sealed app is opened", model.alerts[Alert.SEALED] == true) { model.setAlert(Alert.SEALED, it) }
                ToggleRow("DAILY RECEIPT", "Itemised, every night at $RECEIPT_HOUR:00$needsUsage", model.alerts[Alert.RECEIPT] == true) { model.setAlert(Alert.RECEIPT, it) }
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = SealType.Title.copy(fontSize = 16.sp))
            Text(sub, style = SealType.Body.copy(fontSize = 12.sp), color = Ink.copy(alpha = 0.7f))
        }
        StampToggle(on, { onChange(!on) }, onLabel = "ON", offLabel = "OFF")
    }
}

/** Compose twin of res/layout/notif_expanded.xml, wrapped in a system-style card. */
@Composable
private fun NotifMock(spec: NotifSpec) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Receipt)
            .border(1.5.dp, Ink.copy(alpha = 0.18f), RoundedCornerShape(22.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp).background(spec.badgeFill).border(1.5.dp, Ink))
            Text("  BLOCKER  ·  now", style = SealType.Label.copy(fontSize = 10.sp), color = Ink.copy(alpha = 0.6f))
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).background(spec.badgeFill).border(2.dp, Ink), contentAlignment = Alignment.Center) {
                Text(spec.badge, style = SealType.Title.copy(fontSize = 15.sp), color = spec.badgeText)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(spec.title, style = SealType.Title.copy(fontSize = 15.sp, lineHeight = 19.sp))
                Spacer(Modifier.height(2.dp))
                Text(spec.body, style = SealType.Body.copy(fontSize = 12.sp, lineHeight = 17.sp))
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(spec.meterLabel, style = SealType.Label.copy(fontSize = 10.sp))
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(12.dp).border(2.dp, Ink)) {
            Box(Modifier.fillMaxWidth(spec.meter.coerceIn(0f, 1f)).fillMaxHeight().background(Ink))
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NotifButton(spec.primary, Lime, Modifier.weight(1f))
            NotifButton(spec.secondary, Receipt, Modifier.weight(1f))
        }
    }
}

@Composable
private fun NotifButton(text: String, fill: Color, modifier: Modifier) {
    Box(modifier.background(fill).border(2.dp, Ink).padding(10.dp), contentAlignment = Alignment.Center) {
        Text(text, style = SealType.Label.copy(fontSize = 11.sp), textAlign = TextAlign.Center, maxLines = 1)
    }
}
