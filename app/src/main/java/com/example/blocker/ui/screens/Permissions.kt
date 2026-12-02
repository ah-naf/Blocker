package com.example.blocker.ui.screens

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blocker.AdminReceiver
import com.example.blocker.AppModel
import com.example.blocker.BlockerService
import com.example.blocker.DNS_HOST
import com.example.blocker.NotificationBlocker
import com.example.blocker.isXiaomi
import com.example.blocker.openAutostart
import com.example.blocker.ui.Ink
import com.example.blocker.ui.Lime
import com.example.blocker.ui.Paper
import com.example.blocker.ui.SealType
import com.example.blocker.ui.Tag
import com.example.blocker.ui.Vermilion

enum class Perm { ADMIN, AUTOSTART, NOTIFICATIONS, NOTIF_BLOCK, USAGE, ACCESSIBILITY, DNS }

private data class PermRow(val perm: Perm, val name: String, val why: String, val on: Boolean?)

/**
 * Permission rows in the order to grant them. Accessibility goes last: once it runs, it blocks
 * Blocker's own App info page, where Xiaomi's Autostart and "Allow restricted settings" live.
 */
private fun rows(model: AppModel, includeOptional: Boolean): List<PermRow> {
    val p = model.protection
    return buildList {
        add(PermRow(Perm.ADMIN, "Stop uninstalling", "Device admin. Blocker can't be removed in a weak moment.", p.admin))
        if (isXiaomi) add(PermRow(Perm.AUTOSTART, "Autostart (Xiaomi)", "Without it, Xiaomi phones stop Blocker from seeing apps open.", p.autostart))
        add(PermRow(Perm.NOTIFICATIONS, "Notifications", "Warnings, the daily summary and the unlock countdown.", p.notifications))
        add(PermRow(Perm.NOTIF_BLOCK, "Notification access", "Hides notifications from blocked apps and counts them." +
            if (Build.VERSION.SDK_INT >= 33) "\nGreyed out? Long-press here → ⋮ → Allow restricted settings." else "", p.notifBlock))
        add(PermRow(Perm.USAGE, "Usage access", "Lets Blocker show your screen time.", p.usage))
        add(PermRow(Perm.ACCESSIBILITY, "Accessibility", "Required. Lets Blocker see which app opens, so it can block it." +
            if (Build.VERSION.SDK_INT >= 33) "\nGreyed out? Long-press here → ⋮ → Allow restricted settings." else "", p.accessibility))
        if (includeOptional) add(PermRow(Perm.DNS, "Adult-site filter (optional)",
            when {
                p.dns -> "On: $DNS_HOST"
                p.dnsPermission -> "Tap to turn on."
                else -> "Needs a computer once. Tap to copy the command."
            }, p.dns))
    }
}

/** List of permission rows: name, why it's needed, ON/OFF, tap to turn on. [onlyMissing] hides the ones already on. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PermissionList(model: AppModel, includeOptional: Boolean = false, onlyMissing: Boolean = false) {
    val ctx = LocalContext.current
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.reload() }
    val list = rows(model, includeOptional).filter { !onlyMissing || it.on == false }
    Column {
        list.forEachIndexed { i, row ->
            if (i > 0) HorizontalDivider(thickness = 1.5.dp, color = Ink.copy(alpha = 0.2f))
            Row(
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            if (row.perm == Perm.NOTIFICATIONS && !row.on!! && Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else grant(ctx, model, row.perm)
                        },
                        onLongClick = if (row.perm == Perm.ACCESSIBILITY || row.perm == Perm.NOTIF_BLOCK) ({ openAppInfo(ctx) }) else null,
                    )
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(row.name.uppercase(), style = SealType.Title.copy(fontSize = 15.sp))
                    Text(row.why, style = SealType.Body.copy(fontSize = 11.sp, lineHeight = 15.sp), color = Ink.copy(alpha = 0.7f))
                }
                when (row.on) {
                    true -> Tag("ON", Lime)
                    false -> Tag("TURN ON", Vermilion)
                    null -> Tag("CHECK", Paper)
                }
            }
        }
    }
}

private fun openAppInfo(ctx: Context) =
    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

fun grant(ctx: Context, model: AppModel, perm: Perm) {
    fun open(i: Intent) = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        model.toast("Can't open that screen on this phone")
    }
    when (perm) {
        Perm.ADMIN -> if (model.protection.admin) open(Intent(Settings.ACTION_SECURITY_SETTINGS)) else open(
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(ctx, AdminReceiver::class.java))
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Stops Blocker being uninstalled while it's protecting you."),
        )
        Perm.AUTOSTART -> ctx.openAutostart()
        Perm.NOTIFICATIONS -> open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        // Straight to Blocker's own notification access page (Android 11+), else the list.
        Perm.NOTIF_BLOCK -> try {
            if (Build.VERSION.SDK_INT < 30) throw ActivityNotFoundException()
            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(ctx, NotificationBlocker::class.java).flattenToString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        Perm.USAGE -> open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        // Straight to Blocker's own accessibility page (Android 14+), else the accessibility list.
        Perm.ACCESSIBILITY -> try {
            if (Build.VERSION.SDK_INT < 34) throw ActivityNotFoundException()
            ctx.startActivity(Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                .putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(ctx, BlockerService::class.java).flattenToString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        Perm.DNS -> if (model.protection.dnsPermission) model.applyDns() else {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                ClipData.newPlainText("adb", "adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS"),
            )
            model.toast("Command copied. Run it from a computer with USB debugging on.")
        }
    }
}
