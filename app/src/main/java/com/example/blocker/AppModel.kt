package com.example.blocker

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledApp(val pkg: String, val label: String, val category: Int)

/** ON/OFF for each setup step on the SEALS tab. */
data class Protection(
    val accessibility: Boolean = false,
    val admin: Boolean = false,
    val usage: Boolean = false,
    val notifications: Boolean = false,
    val dnsPermission: Boolean = false,
    val dns: Boolean = false,
) {
    /** Everything required is on, and the optional DNS filter is on or was never set up. */
    val complete get() = accessibility && admin && usage && notifications && (dns || !dnsPermission)
}

/** Screen state for the whole app. Reads prefs and usage; every write goes through prefs, so the service sees it too. */
class AppModel(private val c: Context) {
    val installed: List<InstalledApp> = c.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.packageName }
        .distinct()
        .filter { it != c.packageName }
        .map { InstalledApp(it, c.label(it), c.appCategory(it)) }
        .sortedBy { it.label.lowercase() }

    private val icons = HashMap<String, ImageBitmap?>()
    fun icon(pkg: String): ImageBitmap? = icons.getOrPut(pkg) { c.appIcon(pkg) }
    fun label(pkg: String): String = installed.firstOrNull { it.pkg == pkg }?.label ?: c.label(pkg)

    var blocked by mutableStateOf(c.prefs().strings(KEY_APPS)); private set
    var domains by mutableStateOf(c.prefs().strings(KEY_DOMAINS)); private set
    var budget by mutableIntStateOf(c.budgetMin()); private set
    var alerts by mutableStateOf(Alert.entries.associateWith { c.alertOn(it.key) }); private set
    var unlock by mutableStateOf(c.unlock()); private set
    var focusMs by mutableLongStateOf(c.focusLeft()); private set
    var attempts by mutableIntStateOf(c.attemptsToday()); private set
    var protection by mutableStateOf(Protection()); private set
    var usage by mutableStateOf(UsageReport.EMPTY); private set

    val open get() = unlock.phase == Phase.OPEN

    // Held in a field: SharedPreferences keeps only a weak reference to listeners.
    // Picks up writes from elsewhere, e.g. the nudge notification's "SEAL" button.
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> reloadPrefs() }
    init {
        c.prefs().registerOnSharedPreferenceChangeListener(prefListener)
    }

    /** Every second: timers. */
    fun tick() {
        unlock = c.unlock()
        focusMs = c.focusLeft()
        attempts = c.attemptsToday()
    }

    /** On resume: prefs and setup status (the person may have just changed a setting). */
    fun reload() {
        reloadPrefs()
        protection = Protection(
            accessibility = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.contains("${c.packageName}/") == true,
            admin = c.getSystemService(DevicePolicyManager::class.java).isAdminActive(ComponentName(c, AdminReceiver::class.java)),
            usage = c.hasUsageAccess(),
            notifications = Build.VERSION.SDK_INT < 33 ||
                c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            dnsPermission = c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED,
            dns = dnsSet(c),
        )
        tick()
    }

    private fun reloadPrefs() {
        val p = c.prefs()
        blocked = p.strings(KEY_APPS)
        domains = p.strings(KEY_DOMAINS)
        budget = c.budgetMin()
        alerts = Alert.entries.associateWith { c.alertOn(it.key) }
    }

    suspend fun loadUsage() {
        usage = withContext(Dispatchers.Default) { c.usageReport() }
    }

    // ---- actions ----

    /** Sealing is always allowed; unsealing needs the unlock window. */
    fun toggleApp(pkg: String) {
        if (pkg in blocked && !requireOpen()) return
        c.prefs().put(KEY_APPS, if (pkg in blocked) blocked - pkg else blocked + pkg)
    }

    fun addDomain(raw: String) {
        val d = raw.trim().lowercase().substringAfter("://").substringBefore('/').removePrefix("www.")
        if (d.isNotEmpty()) c.prefs().put(KEY_DOMAINS, domains + d)
    }

    fun removeDomains(ds: Set<String>) {
        if (!requireOpen()) return
        c.prefs().put(KEY_DOMAINS, domains - ds)
    }

    fun addPreset() {
        c.prefs().put(KEY_APPS, blocked + PRESET_APPS)
        c.prefs().put(KEY_DOMAINS, domains + PRESET_DOMAINS)
    }

    fun chooseBudget(min: Int) = c.prefs().edit().putInt(KEY_BUDGET, min).apply()

    fun setAlert(a: Alert, on: Boolean) = c.prefs().edit().putBoolean(a.key, on).apply()

    fun requestUnlock() {
        if (unlock.phase == Phase.LOCKED) c.requestUnlock()
        tick()
    }

    fun startFocus() {
        c.startFocus()
        tick()
    }

    /** Ending a focus session early needs the unlock window, like unsealing. */
    fun endFocus() {
        if (!requireOpen()) return
        c.endFocus()
        tick()
    }

    fun applyDns() {
        toast(if (applyDns(c)) "DNS filter enforced" else "Couldn't set Private DNS")
        reload()
    }

    /** True when the unlock window is open; otherwise says so and returns false. */
    private fun requireOpen(): Boolean = open.also { if (!it) toast("Locked. Request unlock first.") }

    fun toast(s: String) = Toast.makeText(c, s, Toast.LENGTH_SHORT).show()
}

fun categoryName(category: Int): String = when (category) {
    android.content.pm.ApplicationInfo.CATEGORY_GAME -> "GAME"
    android.content.pm.ApplicationInfo.CATEGORY_SOCIAL -> "SOCIAL"
    android.content.pm.ApplicationInfo.CATEGORY_VIDEO -> "VIDEO"
    android.content.pm.ApplicationInfo.CATEGORY_NEWS -> "NEWS"
    android.content.pm.ApplicationInfo.CATEGORY_AUDIO -> "AUDIO"
    android.content.pm.ApplicationInfo.CATEGORY_IMAGE -> "PHOTO"
    android.content.pm.ApplicationInfo.CATEGORY_MAPS -> "MAPS"
    android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY -> "WORK"
    else -> "APP"
}
