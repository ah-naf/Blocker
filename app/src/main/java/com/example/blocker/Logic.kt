package com.example.blocker

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings

const val DNS_HOST = "adult-filter-dns.cleanbrowsing.org"
const val KEY_APPS = "apps"
const val KEY_DOMAINS = "domains"
const val KEY_UNLOCK_REQ = "unlockReq"

const val WAIT_MS = 10 * 60_000L
const val OPEN_MS = 5 * 60_000L

val ALWAYS_BLOCKED = setOf(
    // installers: no replacement apps
    "com.android.vending", "com.google.android.packageinstaller", "com.android.packageinstaller",
    "com.miui.global.packageinstaller", "com.miui.packageinstaller",
    // browsers with their own DNS / no URL-bar hook
    "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.focus",
    "com.brave.browser", "com.opera.browser", "com.opera.mini.native", "com.opera.gx",
    "org.torproject.torbrowser", "org.torproject.android",
    // VPNs
    "com.wireguard.android", "de.blinkt.openvpn", "net.openvpn.openvpn", "com.nordvpn.android",
    "com.expressvpn.vpn", "ch.protonvpn.android", "com.surfshark.vpnclient.android",
    "com.windscribe.vpn", "com.privateinternetaccess.android", "com.tunnelbear.android",
    "com.psiphon3", "com.psiphon3.subscription", "org.outline.android.client",
    "com.cloudflare.onedotonedotonedotone", "free.vpn.unblock.proxy.turbovpn", "hotspotshield.android.vpn",
)

/** Archive, cache, translate and web-proxy sites: they re-serve blocked pages under an innocent host. */
val ALWAYS_BLOCKED_DOMAINS = setOf(
    "web.archive.org", "archive.ph", "archive.is", "archive.today", "archive.li", "archive.vn", "archive.md",
    "webcache.googleusercontent.com", "translate.google.com", "translate.goog",
    "proxysite.com", "croxyproxy.com", "hide.me", "kproxy.com", "hidemyass.com", "4everproxy.com", "proxyium.com",
)

val PRESET_APPS = setOf(
    "com.instagram.android", "com.facebook.katana", "com.facebook.orca", "com.snapchat.android",
    "com.twitter.android", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
    "com.reddit.frontpage", "com.google.android.youtube", "com.pinterest", "com.linkedin.android",
)

val PRESET_DOMAINS = setOf(
    "instagram.com", "facebook.com", "x.com", "twitter.com", "tiktok.com",
    "snapchat.com", "reddit.com", "youtube.com", "pinterest.com",
)

val PORN_KEYWORDS = listOf("porn", "xxx", "xvideos", "pornhub", "xnxx", "xhamster", "redtube", "youporn")

/** Host-suffix match for domains (so "x.com" doesn't hit "netflix.com"); substring match for keywords. */
fun isBlockedUrl(text: String, domains: Set<String>, keywords: List<String> = PORN_KEYWORDS): Boolean {
    val t = text.trim().lowercase()
    if (t.isEmpty()) return false
    val host = t.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':')
    return domains.any { host == it || host.endsWith(".$it") } || keywords.any { it in t }
}

enum class Phase { LOCKED, WAITING, OPEN }
data class Unlock(val phase: Phase, val msLeft: Long)

// ponytail: timestamps live in SharedPreferences and use the wall clock, so clearing app data (or
// changing the clock) bypasses this. Settings is blocked, so only adb can do it. Move the state
// somewhere you can't reach if that ever matters.
fun unlockState(now: Long, requestedAt: Long): Unlock {
    if (requestedAt <= 0 || now < requestedAt) return Unlock(Phase.LOCKED, 0)
    val e = now - requestedAt
    return when {
        e < WAIT_MS -> Unlock(Phase.WAITING, WAIT_MS - e)
        e < WAIT_MS + OPEN_MS -> Unlock(Phase.OPEN, WAIT_MS + OPEN_MS - e)
        else -> Unlock(Phase.LOCKED, 0)
    }
}

fun Context.prefs(): SharedPreferences = getSharedPreferences("blocker", Context.MODE_PRIVATE)
fun SharedPreferences.strings(k: String): Set<String> = getStringSet(k, emptySet()) ?: emptySet()
fun SharedPreferences.put(k: String, v: Set<String>) = edit().putStringSet(k, v).apply()
fun Context.unlock() = unlockState(System.currentTimeMillis(), prefs().getLong(KEY_UNLOCK_REQ, 0))

fun dnsSet(c: Context): Boolean =
    Settings.Global.getString(c.contentResolver, "private_dns_mode") == "hostname" &&
        Settings.Global.getString(c.contentResolver, "private_dns_specifier") == DNS_HOST

/** Re-applies the filter if changed. False if WRITE_SECURE_SETTINGS is missing. */
fun applyDns(c: Context): Boolean = try {
    if (!dnsSet(c)) {
        Settings.Global.putString(c.contentResolver, "private_dns_specifier", DNS_HOST)
        Settings.Global.putString(c.contentResolver, "private_dns_mode", "hostname")
    }
    true
} catch (e: SecurityException) {
    false
}
