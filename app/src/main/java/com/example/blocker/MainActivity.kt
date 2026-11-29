package com.example.blocker

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            h.postDelayed(this, 1000)
        }
    }
    private lateinit var status: TextView
    private lateinit var domains: LinearLayout
    private lateinit var adapter: BaseAdapter
    private lateinit var apps: List<ResolveInfo>

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(R.layout.activity_main)
        val list = findViewById<ListView>(R.id.list)
        val header = layoutInflater.inflate(R.layout.header, list, false)
        list.addHeaderView(header, null, false)
        status = header.findViewById(R.id.status)
        domains = header.findViewById(R.id.domains)

        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        apps = packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
        adapter = object : BaseAdapter() {
            override fun getCount() = apps.size
            override fun getItem(i: Int) = apps[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, v: View?, p: ViewGroup): View {
                val row = v ?: LayoutInflater.from(p.context).inflate(R.layout.item_app, p, false)
                val a = apps[i]
                row.findViewById<ImageView>(R.id.icon).setImageDrawable(a.loadIcon(packageManager))
                row.findViewById<TextView>(R.id.label).text = a.loadLabel(packageManager)
                row.findViewById<CheckBox>(R.id.check).isChecked = a.activityInfo.packageName in prefs().strings(KEY_APPS)
                return row
            }
        }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ ->
            val pkg = apps[pos - list.headerViewsCount].activityInfo.packageName
            val s = prefs().strings(KEY_APPS)
            // Adding is always allowed; removing needs the unlock window.
            if (pkg in s && !canEdit()) return@setOnItemClickListener
            prefs().put(KEY_APPS, if (pkg in s) s - pkg else s + pkg)
            adapter.notifyDataSetChanged()
        }

        header.findViewById<Button>(R.id.dns).setOnClickListener {
            toast(if (applyDns(this)) "DNS filter enforced" else "Grant WRITE_SECURE_SETTINGS via adb first")
            refresh()
        }
        header.findViewById<Button>(R.id.admin).setOnClickListener {
            startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(this, AdminReceiver::class.java)))
        }
        header.findViewById<Button>(R.id.unlock).setOnClickListener {
            if (unlock().phase == Phase.LOCKED) prefs().edit().putLong(KEY_UNLOCK_REQ, System.currentTimeMillis()).apply()
            refresh()
        }
        header.findViewById<Button>(R.id.preset).setOnClickListener {
            prefs().put(KEY_APPS, prefs().strings(KEY_APPS) + PRESET_APPS)
            prefs().put(KEY_DOMAINS, prefs().strings(KEY_DOMAINS) + PRESET_DOMAINS)
            adapter.notifyDataSetChanged()
            renderDomains()
        }
        val input = header.findViewById<EditText>(R.id.domainInput)
        header.findViewById<Button>(R.id.domainAdd).setOnClickListener {
            val d = input.text.toString().trim().lowercase().substringAfter("://").substringBefore('/').removePrefix("www.")
            if (d.isNotEmpty()) prefs().put(KEY_DOMAINS, prefs().strings(KEY_DOMAINS) + d)
            input.text.clear()
            renderDomains()
        }
        renderDomains()
    }

    override fun onResume() {
        super.onResume()
        h.post(tick)
    }

    override fun onPause() {
        super.onPause()
        h.removeCallbacks(tick)
    }

    private fun canEdit() = (unlock().phase == Phase.OPEN).also { if (!it) toast("Locked. Request unlock first.") }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun renderDomains() {
        domains.removeAllViews()
        for (d in prefs().strings(KEY_DOMAINS).sorted()) {
            val row = LinearLayout(this)
            row.addView(TextView(this).apply { text = d }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Button(this).apply {
                text = "✕"
                setOnClickListener {
                    if (canEdit()) {
                        prefs().put(KEY_DOMAINS, prefs().strings(KEY_DOMAINS) - d)
                        renderDomains()
                    }
                }
            })
            domains.addView(row)
        }
    }

    private fun refresh() {
        val a11y = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains("$packageName/") == true
        val admin = getSystemService(DevicePolicyManager::class.java)
            .isAdminActive(ComponentName(this, AdminReceiver::class.java))
        val perm = checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED
        val u = unlock()
        val s = (u.msLeft / 1000).let { "%d:%02d".format(it / 60, it % 60) }
        status.text = buildString {
            appendLine("Accessibility service: ${if (a11y) "ON" else "OFF"}")
            appendLine("Device admin: ${if (admin) "ON" else "OFF"}")
            appendLine("WRITE_SECURE_SETTINGS: ${if (perm) "granted" else "MISSING"}")
            appendLine("Private DNS filter: ${if (dnsSet(this@MainActivity)) "ON" else "OFF"}")
            append("Unlock: " + when (u.phase) {
                Phase.LOCKED -> "locked"
                Phase.WAITING -> "waiting, $s left"
                Phase.OPEN -> "OPEN, $s left"
            })
            if (!perm) append("\n\nadb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS")
        }
    }
}
