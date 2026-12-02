package com.example.blocker.ui.screens

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blocker.AppModel
import com.example.blocker.BlockerService
import com.example.blocker.CooldownActivity
import com.example.blocker.DNS_HOST
import com.example.blocker.OPEN_MS
import com.example.blocker.Phase
import com.example.blocker.WAIT_MS
import com.example.blocker.AdminReceiver
import com.example.blocker.categoryName
import com.example.blocker.durationLabel
import com.example.blocker.fmtMinutes
import com.example.blocker.formatTime
import com.example.blocker.isDistracting
import com.example.blocker.ui.AppIcon
import com.example.blocker.ui.BrutalButton
import com.example.blocker.ui.BrutalChip
import com.example.blocker.ui.BrutalField
import com.example.blocker.ui.Ink
import com.example.blocker.ui.Lime
import com.example.blocker.ui.OutlineTitle
import com.example.blocker.ui.Paper
import com.example.blocker.ui.PaperDeep
import com.example.blocker.ui.Receipt
import com.example.blocker.ui.SealType
import com.example.blocker.ui.SectionLabel
import com.example.blocker.ui.SegmentBar
import com.example.blocker.ui.StampToggle
import com.example.blocker.ui.Tag
import com.example.blocker.ui.Vermilion
import com.example.blocker.ui.brutal
import com.example.blocker.ui.hardShadow
import com.example.blocker.ui.hatch

@Composable
fun SealsScreen(model: AppModel) {
    val focus = model.focusMs > 0
    var query by rememberSaveable { mutableStateOf("") }
    val usageByPkg = remember(model.usage) { model.usage.apps.associateBy { it.pkg } }
    // Sealed apps first, then A-Z; filtered by the search box.
    val apps = remember(model.blocked, query) {
        model.installed
            .filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
            .sortedByDescending { it.pkg in model.blocked }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                OutlineTitle("SEALS", fill = Vermilion)
                Tag("${model.blocked.size} SEALED", Lime, modifier = Modifier.padding(bottom = 10.dp))
            }
        }
        item {
            Text(
                when {
                    focus -> "Focus session is on. Everything's shut."
                    model.open -> "Window open. Unstamp only what you must."
                    else -> "Tap a stamp to shut an app."
                },
                style = SealType.Voice.copy(fontSize = 20.sp),
            )
        }
        if (!model.protection.complete) item { SetupCard(model) }
        item { UnlockCard(model) }
        item { SitesCard(model) }
        item {
            Spacer(Modifier.height(6.dp))
            SectionLabel("APPS · SEALING IS ALWAYS ALLOWED")
            Spacer(Modifier.height(10.dp))
            BrutalField(query, { query = it }, "Search apps")
        }
        items(apps, key = { it.pkg }) { app ->
            val listed = app.pkg in model.blocked
            val focusSealed = focus && !listed && isDistracting(app.category)
            val sealed = listed || focusSealed
            val used = usageByPkg[app.pkg]
            Row(
                Modifier
                    .fillMaxWidth()
                    .hardShadow(4.dp)
                    .background(if (sealed) PaperDeep else Receipt)
                    .hatch(if (sealed) Ink.copy(alpha = 0.13f) else Ink.copy(alpha = 0f))
                    .border(2.5.dp, Ink)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(model.icon(app.pkg), app.label)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(app.label.uppercase(), style = SealType.Title, maxLines = 1)
                    Text(
                        when {
                            focusSealed -> "SEALED BY FOCUS SESSION"
                            used != null -> "${fmtMinutes(used.minutes)} TODAY · ${used.opens} OPENS"
                            else -> categoryName(app.category)
                        },
                        style = SealType.Label.copy(fontSize = 10.sp),
                        color = Ink.copy(alpha = 0.65f),
                    )
                }
                StampToggle(sealed, { model.toggleApp(app.pkg) }, enabled = !focusSealed)
            }
        }
    }
}

// ---- setup ----

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SetupCard(model: AppModel) {
    val ctx = LocalContext.current
    val p = model.protection
    Column(Modifier.fillMaxWidth().brutal(Receipt).padding(14.dp)) {
        Text("SETUP", style = SealType.Title)
        Text("Tap a row to turn it on. No computer needed.", style = SealType.Body.copy(fontSize = 12.sp))
        Spacer(Modifier.height(8.dp))
        val rows = listOf(
            Triple("ACCESSIBILITY", p.accessibility,
                if (Build.VERSION.SDK_INT >= 33) "Sees which app opens. Required.\nGreyed out? Long-press → ⋮ → Allow restricted settings"
                else "Sees which app opens. Required."),
            Triple("DEVICE ADMIN", p.admin, "Stops Blocker being uninstalled."),
            Triple("USAGE ACCESS", p.usage, "Screen time for TODAY, LEDGER and nudges."),
            Triple("NOTIFICATIONS", p.notifications, "Nudges, seal alerts, receipts, unlock timer."),
            Triple("ADULT DNS FILTER", p.dns,
                when {
                    p.dns -> DNS_HOST
                    p.dnsPermission -> "$DNS_HOST\nTap to enforce."
                    else -> "Optional. Needs a computer once: tap to copy the adb command."
                }),
        )
        rows.forEachIndexed { i, (name, on, detail) ->
            if (i > 0) HorizontalDivider(thickness = 1.5.dp, color = Ink.copy(alpha = 0.2f))
            Row(
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = { setupTap(ctx, model, i) },
                        onLongClick = if (i == 0) ({
                            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                        }) else null,
                    )
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(name, style = SealType.Title.copy(fontSize = 15.sp))
                    Text(detail, style = SealType.Body.copy(fontSize = 11.sp, lineHeight = 15.sp), color = Ink.copy(alpha = 0.7f))
                }
                Tag(if (on) "ON" else "OFF", if (on) Lime else Vermilion)
            }
        }
    }
}

private fun setupTap(ctx: Context, model: AppModel, row: Int) {
    fun open(i: Intent) = try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: ActivityNotFoundException) { model.toast("Can't open that screen on this phone") }
    when (row) {
        // Straight to Blocker's own accessibility page (Android 14+), else the accessibility list.
        0 -> if (Build.VERSION.SDK_INT >= 34) {
            try {
                ctx.startActivity(Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                    .putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(ctx, BlockerService::class.java).flattenToString()))
            } catch (e: Exception) {
                open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        } else open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        1 -> if (model.protection.admin) open(Intent(Settings.ACTION_SECURITY_SETTINGS)) else open(
            Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(ctx, AdminReceiver::class.java)),
        )
        2 -> open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        3 -> open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        else -> if (model.protection.dnsPermission) model.applyDns() else {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                ClipData.newPlainText("adb", "adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS"),
            )
            model.toast("Command copied. Run it from a computer with USB debugging on.")
        }
    }
}

// ---- unlock ----

@Composable
private fun UnlockCard(model: AppModel) {
    val ctx = LocalContext.current
    val u = model.unlock
    Column(Modifier.fillMaxWidth().brutal(Receipt, shadow = 6.dp).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("UNLOCK")
            when (u.phase) {
                Phase.LOCKED -> Tag("LOCKED", Paper)
                Phase.WAITING -> Tag("COOLDOWN", Lime)
                Phase.OPEN -> Tag("OPEN", Vermilion)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (u.phase == Phase.LOCKED) {
            Text("SEALED", style = SealType.Headline.copy(fontSize = 44.sp, lineHeight = 46.sp))
        } else {
            Text(formatTime(u.msLeft), style = SealType.Numeral.copy(fontSize = 64.sp, lineHeight = 64.sp))
            Spacer(Modifier.height(12.dp))
            SegmentBar(if (u.phase == Phase.WAITING) 1f - u.msLeft.toFloat() / WAIT_MS else u.msLeft.toFloat() / OPEN_MS)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            when (u.phase) {
                Phase.LOCKED -> "Unstamping apps, removing sites and opening Blocker's Settings pages need an unlock: " +
                    "${durationLabel(WAIT_MS)} wait, then ${durationLabel(OPEN_MS)} open."
                Phase.WAITING -> "Cooldown running. Everything stays sealed until it hits zero."
                Phase.OPEN -> "Window open. It seals itself again at zero."
            },
            style = SealType.Body.copy(fontSize = 12.sp),
        )
        Spacer(Modifier.height(14.dp))
        BrutalButton(
            text = when (u.phase) { Phase.LOCKED -> "REQUEST UNLOCK  →"; Phase.WAITING -> "VIEW COOLDOWN"; Phase.OPEN -> "VIEW WINDOW" },
            onClick = {
                model.requestUnlock()
                ctx.startActivity(Intent(ctx, CooldownActivity::class.java))
            },
            fill = if (u.phase == Phase.LOCKED) Vermilion else Receipt,
        )
    }
}

// ---- sites ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SitesCard(model: AppModel) {
    var selected by remember { mutableStateOf(setOf<String>()) }
    var input by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().brutal(Receipt).padding(14.dp)) {
        Text("SITES · CHROME", style = SealType.Title)
        Text("Blocked by host, subdomains included.", style = SealType.Body.copy(fontSize = 12.sp))
        Spacer(Modifier.height(12.dp))
        if (model.domains.isEmpty()) Text("No sites yet.", style = SealType.Body.copy(fontSize = 12.sp), color = Ink.copy(alpha = 0.6f))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            model.domains.sorted().forEach { d ->
                BrutalChip(d, d in selected, { selected = if (d in selected) selected - d else selected + d })
            }
        }
        Spacer(Modifier.height(12.dp))
        BrutalField(input, { input = it }, "example.com", onDone = { model.addDomain(input); input = "" })
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            BrutalButton("ADD SITE", { model.addDomain(input); input = "" }, Modifier.weight(1f), fill = Lime, shadow = 4.dp)
            BrutalButton(
                "REMOVE ${if (selected.isEmpty()) "" else "(${selected.size})"}".trim(),
                {
                    if (selected.isEmpty()) model.toast("Tap sites to select them first")
                    else if (model.open) { model.removeDomains(selected); selected = emptySet() } else model.removeDomains(selected)
                },
                Modifier.weight(1f),
                fill = Receipt,
                shadow = 4.dp,
            )
        }
        Spacer(Modifier.height(6.dp))
        BrutalButton("SEAL SOCIAL MEDIA PRESET", { model.addPreset() }, fill = Vermilion, shadow = 4.dp)
    }
}
