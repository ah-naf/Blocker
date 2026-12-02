package com.example.blocker.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import com.example.blocker.CooldownActivity
import com.example.blocker.Phase
import com.example.blocker.categoryName
import com.example.blocker.durationLabel
import com.example.blocker.fmtMinutes
import com.example.blocker.formatTime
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
fun BlockListScreen(model: AppModel) {
    val focus = model.focusMs > 0
    var query by rememberSaveable { mutableStateOf("") }
    val usageByPkg = remember(model.usage) { model.usage.apps.associateBy { it.pkg } }
    // Blocked apps first, then A-Z; filtered by the search box.
    val apps = remember(model.installed, model.blocked, query) {
        model.installed
            .filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
            .sortedByDescending { it.pkg in model.blocked }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                OutlineTitle("BLOCK", fill = Vermilion)
                Tag("${model.blocked.size} BLOCKED", Lime, modifier = Modifier.padding(bottom = 10.dp))
            }
        }
        item {
            Text(
                when {
                    focus -> "Focus mode is on. Distracting apps are blocked."
                    model.open -> "Unlocked. Unblock only what you really need."
                    else -> "Tap the stamp next to an app to block it."
                },
                style = SealType.Voice.copy(fontSize = 20.sp),
            )
        }
        // Only while something is missing; Settings always shows the full list.
        if (!model.protection.complete) item {
            Column(Modifier.fillMaxWidth().brutal(Receipt).padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("FINISH SETUP", style = SealType.Title, modifier = Modifier.weight(1f))
                    Tag("${model.protection.missing} LEFT", Vermilion)
                }
                Text("Blocker needs these to work. Tap a row to turn it on.", style = SealType.Body.copy(fontSize = 12.sp))
                PermissionList(model, onlyMissing = true)
            }
        }
        item { UnlockCard(model) }
        item { SitesCard(model) }
        item {
            Spacer(Modifier.height(6.dp))
            SectionLabel("APPS · BLOCKING IS ALWAYS ALLOWED")
            Spacer(Modifier.height(10.dp))
            BrutalField(query, { query = it }, "Search apps")
        }
        items(apps, key = { it.pkg }) { app ->
            val listed = app.pkg in model.blocked
            val byFocus = focus && model.blockedByFocus(app)
            val blocked = listed || byFocus
            val used = usageByPkg[app.pkg]
            Row(
                Modifier
                    .fillMaxWidth()
                    .hardShadow(4.dp)
                    .background(if (blocked) PaperDeep else Receipt)
                    .hatch(if (blocked) Ink.copy(alpha = 0.13f) else Ink.copy(alpha = 0f))
                    .border(2.5.dp, Ink)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(model.icon(app.pkg), app.label)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(app.label.uppercase(), style = SealType.Title, maxLines = 1)
                    Text(
                        when {
                            byFocus -> "BLOCKED BY FOCUS MODE"
                            used != null -> "${fmtMinutes(used.minutes)} TODAY · OPENED ${used.opens}×"
                            else -> categoryName(app.category)
                        },
                        style = SealType.Label.copy(fontSize = 10.sp),
                        color = Ink.copy(alpha = 0.65f),
                    )
                }
                StampToggle(blocked, { model.toggleApp(app.pkg) }, onLabel = "BLOCKED", offLabel = "ALLOWED", enabled = !byFocus)
            }
        }
    }
}

@Composable
private fun UnlockCard(model: AppModel) {
    val ctx = LocalContext.current
    val u = model.unlock
    val wait = durationLabel(model.waitMs)
    val open = durationLabel(model.openMs)
    Column(Modifier.fillMaxWidth().brutal(Receipt, shadow = 6.dp).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("UNLOCK")
            when (u.phase) {
                Phase.LOCKED -> Tag("LOCKED", Paper)
                Phase.WAITING -> Tag("WAITING", Lime)
                Phase.OPEN -> Tag("UNLOCKED", Vermilion)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (u.phase == Phase.LOCKED) {
            Text("LOCKED", style = SealType.Headline.copy(fontSize = 44.sp, lineHeight = 46.sp))
        } else {
            Text(formatTime(u.msLeft), style = SealType.Numeral.copy(fontSize = 64.sp, lineHeight = 64.sp))
            Spacer(Modifier.height(12.dp))
            SegmentBar(if (u.phase == Phase.WAITING) 1f - u.msLeft.toFloat() / model.waitMs else u.msLeft.toFloat() / model.openMs)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            when (u.phase) {
                Phase.LOCKED -> "To unblock an app, remove a site or loosen a setting: request an unlock, wait $wait, then you have $open."
                Phase.WAITING -> "Everything stays blocked until the countdown ends. Changed your mind? Cancel it."
                Phase.OPEN -> "Make your changes now. Everything locks again when this reaches zero."
            },
            style = SealType.Body.copy(fontSize = 12.sp),
        )
        val left = model.unlocksLeft
        if (left != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                "$left of ${model.unlockLimit} ${if (model.unlockLimit == 1) "unlock" else "unlocks"} left today.",
                style = SealType.Label.copy(fontSize = 11.sp),
                color = if (left == 0) Vermilion else Ink.copy(alpha = 0.7f),
            )
        }
        Spacer(Modifier.height(14.dp))
        val usedUp = u.phase == Phase.LOCKED && left == 0
        BrutalButton(
            text = when {
                usedUp -> "NO UNLOCKS LEFT TODAY"
                u.phase == Phase.LOCKED -> "REQUEST UNLOCK  →"
                else -> "SEE COUNTDOWN"
            },
            onClick = {
                if (model.requestUnlock()) ctx.startActivity(Intent(ctx, CooldownActivity::class.java))
            },
            fill = if (usedUp) Receipt else if (u.phase == Phase.LOCKED) Vermilion else Receipt,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SitesCard(model: AppModel) {
    var selected by remember { mutableStateOf(setOf<String>()) }
    var input by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().brutal(Receipt).padding(14.dp)) {
        Text("WEBSITES", style = SealType.Title)
        Text("Blocked in Chrome, including subdomains (m.youtube.com, …).", style = SealType.Body.copy(fontSize = 12.sp))
        Spacer(Modifier.height(12.dp))
        if (model.domains.isEmpty()) Text("No websites yet.", style = SealType.Body.copy(fontSize = 12.sp), color = Ink.copy(alpha = 0.6f))
        else Text("Tap a website to select it for removal.", style = SealType.Body.copy(fontSize = 11.sp), color = Ink.copy(alpha = 0.6f))
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            model.domains.sorted().forEach { d ->
                BrutalChip(d, d in selected, { selected = if (d in selected) selected - d else selected + d })
            }
        }
        Spacer(Modifier.height(12.dp))
        BrutalField(input, { input = it }, "example.com", onDone = { model.addDomain(input); input = "" })
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            BrutalButton("ADD", { model.addDomain(input); input = "" }, Modifier.weight(1f), fill = Lime, shadow = 4.dp)
            BrutalButton(
                if (selected.isEmpty()) "REMOVE" else "REMOVE (${selected.size})",
                {
                    if (selected.isEmpty()) model.toast("Tap websites to select them first")
                    else if (model.open) { model.removeDomains(selected); selected = emptySet() } else model.removeDomains(selected)
                },
                Modifier.weight(1f),
                fill = Receipt,
                shadow = 4.dp,
            )
        }
        Spacer(Modifier.height(6.dp))
        BrutalButton("BLOCK SOCIAL MEDIA APPS + SITES", { model.addPreset() }, fill = Vermilion, shadow = 4.dp)
    }
}
