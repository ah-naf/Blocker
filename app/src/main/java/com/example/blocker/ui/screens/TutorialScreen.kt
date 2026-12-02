package com.example.blocker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blocker.AppModel
import com.example.blocker.PRESET_APPS
import com.example.blocker.durationLabel
import com.example.blocker.ui.AppGlyph
import com.example.blocker.ui.BrutalButton
import com.example.blocker.ui.Bubblegum
import com.example.blocker.ui.Cobalt
import com.example.blocker.ui.Ink
import com.example.blocker.ui.Lime
import com.example.blocker.ui.OutlineTitle
import com.example.blocker.ui.Paper
import com.example.blocker.ui.PaperDeep
import com.example.blocker.ui.Receipt
import com.example.blocker.ui.SealType
import com.example.blocker.ui.SectionLabel
import com.example.blocker.ui.StampToggle
import com.example.blocker.ui.Tag
import com.example.blocker.ui.Vermilion
import com.example.blocker.ui.brutal
import com.example.blocker.ui.hardShadow
import com.example.blocker.ui.hatch

private const val STEPS = 6

/** First-run guide, one idea per step. SKIP or the last step marks it done; SETTINGS can replay it. */
@Composable
fun TutorialScreen(model: AppModel, onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = step > 0) { step-- }
    val finish = { model.finishTutorial(); onDone() }

    Column(
        Modifier
            .fillMaxSize()
            .background(Paper)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 26.dp, top = 14.dp, bottom = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("STEP ${step + 1} OF $STEPS", Modifier.weight(1f))
            if (step < STEPS - 1) {
                Text(
                    "SKIP",
                    style = SealType.Label.copy(fontSize = 13.sp),
                    modifier = Modifier
                        .border(2.dp, Ink)
                        .clickable(role = Role.Button, onClick = finish)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().height(10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(STEPS) { i ->
                Box(Modifier.weight(1f).fillMaxHeight().background(if (i <= step) Ink else Color.Transparent).border(1.5.dp, Ink))
            }
        }
        Spacer(Modifier.height(20.dp))

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(220)) { it / 4 * dir } + fadeIn(tween(220))) togetherWith fadeOut(tween(120))
            },
            label = "step",
            modifier = Modifier.weight(1f),
        ) { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                when (s) {
                    0 -> Welcome()
                    1 -> HowBlocking()
                    2 -> HowUnlocking(model)
                    3 -> Permissions(model)
                    4 -> PickApps(model)
                    else -> Ready()
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (step > 0) BrutalButton("BACK", { step-- }, Modifier.weight(1f), fill = Receipt, shadow = 4.dp)
            BrutalButton(
                if (step == STEPS - 1) "START USING BLOCKER" else "NEXT  →",
                { if (step == STEPS - 1) finish() else step++ },
                Modifier.weight(if (step > 0) 2f else 1f),
                fill = Lime,
                shadow = 4.dp,
            )
        }
    }
}

@Composable
private fun Point(n: Int, text: String) {
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Tag("$n", Lime)
        Text(text, style = SealType.Body.copy(fontSize = 14.sp, lineHeight = 20.sp), modifier = Modifier.padding(start = 12.dp, top = 2.dp))
    }
}

@Composable
private fun Welcome() {
    OutlineTitle("HELLO", fill = Lime)
    Spacer(Modifier.height(16.dp))
    Text("Blocker keeps distracting apps closed, so your phone stops eating your day.", style = SealType.Voice)
    Spacer(Modifier.height(20.dp))
    Point(1, "Block apps and websites with one tap.")
    Point(2, "Unblocking takes a short wait, so you can't give in on a whim.")
    Point(3, "See how much time your phone takes, and get a warning before you overdo it.")
    Spacer(Modifier.height(16.dp))
    Text("This guide takes a minute. You can skip it and replay it later from Settings.", style = SealType.Body.copy(fontSize = 12.sp), color = Ink.copy(alpha = 0.7f))
}

@Composable
private fun HowBlocking() {
    var blocked by remember { mutableStateOf(false) }
    OutlineTitle("BLOCK", fill = Vermilion)
    Spacer(Modifier.height(16.dp))
    Text("Tap the stamp next to an app to block it. Try it:", style = SealType.Voice)
    Spacer(Modifier.height(18.dp))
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
        AppGlyph("Instagram", Bubblegum)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text("INSTAGRAM", style = SealType.Title)
            Text(if (blocked) "BLOCKED" else "1H 36M TODAY", style = SealType.Label.copy(fontSize = 10.sp), color = Ink.copy(alpha = 0.65f))
        }
        StampToggle(blocked, { blocked = !blocked }, onLabel = "BLOCKED", offLabel = "ALLOWED")
    }
    Spacer(Modifier.height(22.dp))
    Point(1, "Open a blocked app and Blocker sends you back to the home screen.")
    Point(2, "Websites work the same way in Chrome: add them in the Block tab.")
    Point(3, "Blocking is always instant. Only unblocking makes you wait.")
}

@Composable
private fun HowUnlocking(model: AppModel) {
    val wait = durationLabel(model.waitMs)
    val open = durationLabel(model.openMs)
    OutlineTitle("WAIT", fill = Cobalt)
    Spacer(Modifier.height(16.dp))
    Text("Unblocking takes patience. That's the point.", style = SealType.Voice)
    Spacer(Modifier.height(18.dp))
    Column(Modifier.fillMaxWidth().brutal(Receipt).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Tag("1", Paper); Text("  Tap REQUEST UNLOCK", style = SealType.Title.copy(fontSize = 15.sp)) }
        Row(verticalAlignment = Alignment.CenterVertically) { Tag("2", Lime); Text("  Wait $wait", style = SealType.Title.copy(fontSize = 15.sp)) }
        Row(verticalAlignment = Alignment.CenterVertically) { Tag("3", Vermilion); Text("  $open to make changes", style = SealType.Title.copy(fontSize = 15.sp)) }
    }
    Spacer(Modifier.height(18.dp))
    Point(1, "During those $open you can unblock apps, remove sites and loosen settings.")
    Point(2, "After that, everything locks again by itself.")
    Point(3, "Changed your mind while waiting? Good. Tap Cancel.")
}

@Composable
private fun Permissions(model: AppModel) {
    OutlineTitle("ALLOW", fill = Lime)
    Spacer(Modifier.height(16.dp))
    Text("Blocker needs a few permissions. Tap each row to turn it on, then come back.", style = SealType.Voice.copy(fontSize = 20.sp, lineHeight = 26.sp))
    Spacer(Modifier.height(16.dp))
    Column(Modifier.fillMaxWidth().brutal(Receipt).padding(horizontal = 14.dp, vertical = 4.dp)) { PermissionList(model) }
    Spacer(Modifier.height(14.dp))
    if (model.protection.complete) Tag("ALL SET", Lime)
    else Text("Turn on Accessibility last. You can change all of these later in Settings.", style = SealType.Body.copy(fontSize = 12.sp), color = Ink.copy(alpha = 0.7f))
}

@Composable
private fun PickApps(model: AppModel) {
    val installedPreset = model.installed.filter { it.pkg in PRESET_APPS }
    val added = installedPreset.isNotEmpty() && installedPreset.all { it.pkg in model.blocked }
    OutlineTitle("PICK", fill = Bubblegum)
    Spacer(Modifier.height(16.dp))
    Text("Start with social media?", style = SealType.Voice)
    Spacer(Modifier.height(12.dp))
    Text(
        if (installedPreset.isEmpty()) "None of the usual social media apps are installed. You can pick apps in the Block tab."
        else "This blocks ${installedPreset.joinToString { it.label }}, and their websites in Chrome.",
        style = SealType.Body.copy(fontSize = 13.sp),
    )
    Spacer(Modifier.height(18.dp))
    if (added) Tag("BLOCKED · ${installedPreset.size} APPS", Lime)
    else BrutalButton("BLOCK SOCIAL MEDIA", { model.addPreset() }, fill = Vermilion)
    Spacer(Modifier.height(12.dp))
    Text("Or skip this and choose apps one by one in the Block tab.", style = SealType.Body.copy(fontSize = 12.sp), color = Ink.copy(alpha = 0.7f))
}

@Composable
private fun Ready() {
    OutlineTitle("READY", fill = Lime)
    Spacer(Modifier.height(16.dp))
    Text("That's all. Here's where things are:", style = SealType.Voice)
    Spacer(Modifier.height(18.dp))
    Column(Modifier.fillMaxWidth().brutal(Receipt).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TabHelp("01 TODAY", "Screen time, your daily goal, and focus mode.")
        TabHelp("02 HISTORY", "Your last 7 and 30 days, app by app.")
        TabHelp("03 BLOCK", "Choose apps and sites, and request an unlock.")
        TabHelp("04 SETTINGS", "Permissions, goal, warnings, timings, and this guide.")
    }
}

@Composable
private fun TabHelp(tab: String, what: String) {
    Column {
        Text(tab, style = SealType.Title.copy(fontSize = 15.sp))
        Text(what, style = SealType.Body.copy(fontSize = 12.sp), color = Ink.copy(alpha = 0.75f))
    }
}
