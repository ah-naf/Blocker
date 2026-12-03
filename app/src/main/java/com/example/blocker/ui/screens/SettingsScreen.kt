package com.example.blocker.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blocker.Alert
import com.example.blocker.AppModel
import com.example.blocker.BUDGET_CHOICES
import com.example.blocker.FOCUS_CHOICES
import com.example.blocker.KEY_FOCUS_MS
import com.example.blocker.KEY_IMAGE_SCAN
import com.example.blocker.KEY_IMAGE_SCAN_STRICT
import com.example.blocker.KEY_OPEN_MS
import com.example.blocker.KEY_RECEIPT_HOUR
import com.example.blocker.KEY_WAIT_MS
import com.example.blocker.KEY_WARN_FIRST
import com.example.blocker.KEY_WARN_SECOND
import com.example.blocker.NotifSpec
import com.example.blocker.Notify
import com.example.blocker.OPEN_CHOICES
import com.example.blocker.RECEIPT_HOUR_CHOICES
import com.example.blocker.focusDoneSpec
import com.example.blocker.imageScanSupported
import com.example.blocker.UNLOCK_LIMIT_CHOICES
import com.example.blocker.unlockLimitLabel
import com.example.blocker.WAIT_CHOICES
import com.example.blocker.WARN_FIRST_CHOICES
import com.example.blocker.WARN_SECOND_CHOICES
import com.example.blocker.durationLabel
import com.example.blocker.nudgeSpec
import com.example.blocker.receiptSpec
import com.example.blocker.sealedSpec
import com.example.blocker.ui.BrutalButton
import com.example.blocker.ui.BrutalChip
import com.example.blocker.ui.Cobalt
import com.example.blocker.ui.Ink
import com.example.blocker.ui.Lime
import com.example.blocker.ui.OutlineTitle
import com.example.blocker.ui.Receipt
import com.example.blocker.ui.SealType
import com.example.blocker.ui.SectionLabel
import com.example.blocker.ui.StampToggle
import com.example.blocker.ui.Tag
import com.example.blocker.ui.Vermilion
import com.example.blocker.ui.brutal

/** Each alert, filled in with today's real numbers (used for "Send a test"). */
private fun specFor(a: Alert, model: AppModel): NotifSpec {
    val u = model.usage
    return when (a) {
        Alert.NUDGE -> nudgeSpec(u.totalToday, model.budget, u.apps.firstOrNull { it.pkg !in model.blocked })
        Alert.SEALED -> sealedSpec(model.blocked.firstOrNull()?.let(model::label) ?: "Instagram", model.attempts.coerceAtLeast(1), model.focusMs, model.focusLength)
        Alert.RECEIPT -> receiptSpec(u.totalToday, u.yesterday, u.apps.firstOrNull(), model.budget)
        Alert.WINS -> focusDoneSpec((model.focusLength / 60_000).toInt())
    }
}

@Composable
fun SettingsScreen(model: AppModel, onReplayTutorial: () -> Unit) {
    val ctx = LocalContext.current
    fun test(a: Alert) {
        if (!model.protection.notifications) model.toast("Turn on Notifications first (Permissions, above)")
        else Notify.test(ctx, a, specFor(a, model))
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item { OutlineTitle("SETTINGS", fill = Cobalt) }
        item {
            Text(
                "Stricter changes apply right away. Changes that make blocking easier need an unlock first.",
                style = SealType.Body.copy(fontSize = 12.sp),
                color = Ink.copy(alpha = 0.75f),
            )
        }

        item {
            Card("PERMISSIONS", if (model.protection.complete) "ALL ON" else "${model.protection.missing} TO TURN ON",
                if (model.protection.complete) Lime else Vermilion) {
                PermissionList(model, includeOptional = true)
            }
        }

        item {
            Card("DAILY SCREEN-TIME GOAL") {
                Hint("How much phone time is okay for you each day. Used for the meter on Today and for warnings.")
                Chips(BUDGET_CHOICES, model.budget, { "${it / 60}H" }) { model.chooseBudget(it) }
            }
        }

        item {
            Card("WARNINGS") {
                ToggleRow(Alert.NUDGE.title, "A notification as you get close to your goal.", model.alerts[Alert.NUDGE] == true) { model.setAlert(Alert.NUDGE, it) }
                if (!model.protection.usage) Hint("Needs Usage access.")
                Spacer(Modifier.height(12.dp))
                Label("FIRST WARNING AT")
                Chips(WARN_FIRST_CHOICES, model.warnFirst, { "$it%" }) { model.setInt(KEY_WARN_FIRST, it) }
                Spacer(Modifier.height(12.dp))
                Label("SECOND WARNING AT")
                Chips(WARN_SECOND_CHOICES, model.warnSecond, { "$it%" }) { model.setInt(KEY_WARN_SECOND, it) }
                Spacer(Modifier.height(12.dp))
                TestButton { test(Alert.NUDGE) }
            }
        }

        item {
            Card("ALERTS") {
                ToggleRow(Alert.SEALED.title, "A notification when you open a blocked app.", model.alerts[Alert.SEALED] == true) { model.setAlert(Alert.SEALED, it) }
                TestButton { test(Alert.SEALED) }
                HorizontalDivider(Modifier.padding(vertical = 12.dp), thickness = 1.5.dp, color = Ink.copy(alpha = 0.2f))
                ToggleRow(Alert.RECEIPT.title, "Your screen time, once a night.", model.alerts[Alert.RECEIPT] == true) { model.setAlert(Alert.RECEIPT, it) }
                Spacer(Modifier.height(10.dp))
                Label("SEND IT AT")
                Chips(RECEIPT_HOUR_CHOICES, model.receiptHour, { "$it:00" }) { model.setInt(KEY_RECEIPT_HOUR, it) }
                Spacer(Modifier.height(12.dp))
                TestButton { test(Alert.RECEIPT) }
                HorizontalDivider(Modifier.padding(vertical = 12.dp), thickness = 1.5.dp, color = Ink.copy(alpha = 0.2f))
                ToggleRow(Alert.WINS.title, "A notification when you finish focus mode or keep a streak.", model.alerts[Alert.WINS] == true) { model.setAlert(Alert.WINS, it) }
                TestButton { test(Alert.WINS) }
            }
        }

        if (imageScanSupported(Build.VERSION.SDK_INT)) item {
            Card("IMAGE SCAN") {
                ToggleRow("Image scan", "Blocks adult pictures on screen, even on sites that don't say what they are. Android 11+.", model.imageScan) { model.setImageScan(KEY_IMAGE_SCAN, it) }
                if (model.imageScan) {
                    HorizontalDivider(Modifier.padding(vertical = 12.dp), thickness = 1.5.dp, color = Ink.copy(alpha = 0.2f))
                    ToggleRow("Strict", "Also block suggestive pictures.", model.imageScanStrict) { model.setImageScan(KEY_IMAGE_SCAN_STRICT, it) }
                }
                Spacer(Modifier.height(10.dp))
                Hint("Turning these off needs an unlock.")
            }
        }

        item {
            Card("UNLOCK") {
                Label("WAIT BEFORE UNLOCKING")
                Chips(WAIT_CHOICES, model.waitMs, ::durationLabel) { model.setTiming(KEY_WAIT_MS, it) }
                Spacer(Modifier.height(12.dp))
                Label("TIME TO MAKE CHANGES")
                Chips(OPEN_CHOICES, model.openMs, ::durationLabel) { model.setTiming(KEY_OPEN_MS, it) }
                Spacer(Modifier.height(12.dp))
                Label("UNLOCKS PER DAY")
                Chips(UNLOCK_LIMIT_CHOICES, model.unlockLimit, ::unlockLimitLabel) { model.chooseUnlockLimit(it) }
                Spacer(Modifier.height(10.dp))
                Hint("A longer wait, a shorter window or fewer unlocks applies now. The other way needs an unlock.")
            }
        }

        item {
            Card("FOCUS MODE") {
                Label("LENGTH")
                Chips(FOCUS_CHOICES, model.focusLength, ::durationLabel) { model.setTiming(KEY_FOCUS_MS, it) }
                Spacer(Modifier.height(10.dp))
                Hint("Focus mode blocks your block list plus ${model.installed.count(model::blockedByFocus)} game, social, video and news apps. See and change which on the Today tab.")
            }
        }

        item {
            Card("WIDGET") {
                Hint("Screen time, streaks, what was blocked today and a focus button, on your home screen.")
                Spacer(Modifier.height(10.dp))
                BrutalButton("ADD TO HOME SCREEN", {
                    val mgr = ctx.getSystemService(android.appwidget.AppWidgetManager::class.java)
                    if (!mgr.isRequestPinAppWidgetSupported ||
                        !mgr.requestPinAppWidget(android.content.ComponentName(ctx, com.example.blocker.BlockerWidget::class.java), null, null)
                    ) model.toast("Long-press your home screen → Widgets → Blocker")
                }, fill = Lime, shadow = 4.dp)
            }
        }

        item {
            Card("HELP") {
                Hint("New here, or forgot how something works?")
                Spacer(Modifier.height(10.dp))
                BrutalButton("SHOW THE GUIDE AGAIN", { model.replayTutorial(); onReplayTutorial() }, fill = Lime, shadow = 4.dp)
            }
        }
    }
}

@Composable
private fun Card(title: String, tag: String? = null, tagFill: androidx.compose.ui.graphics.Color = Lime, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().brutal(Receipt).padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = SealType.Title, modifier = Modifier.weight(1f))
            tag?.let { Tag(it, tagFill) }
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = SealType.Body.copy(fontSize = 12.sp, lineHeight = 17.sp), color = Ink.copy(alpha = 0.75f))

@Composable
private fun Label(text: String) {
    SectionLabel(text)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun <T> Chips(choices: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.forEach { c -> BrutalChip(label(c), c == selected, { onPick(c) }, Modifier.weight(1f)) }
    }
}

@Composable
private fun ToggleRow(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title.uppercase(), style = SealType.Title.copy(fontSize = 15.sp))
            Text(sub, style = SealType.Body.copy(fontSize = 12.sp), color = Ink.copy(alpha = 0.7f))
        }
        StampToggle(on, { onChange(!on) }, onLabel = "ON", offLabel = "OFF")
    }
}

@Composable
private fun TestButton(onClick: () -> Unit) {
    Spacer(Modifier.height(8.dp))
    BrutalButton("SEND A TEST", onClick, fill = Receipt, shadow = 3.dp, style = SealType.Label)
}
