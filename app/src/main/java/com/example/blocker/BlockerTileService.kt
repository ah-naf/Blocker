package com.example.blocker

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile showing LOCKED / COOLDOWN mm:ss / OPEN mm:ss and letting OPEN re-lock in one tap. */
class BlockerTileService : TileService() {
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (updateTile()) h.postDelayed(this, 1000)
        }
    }

    override fun onTileAdded() {
        updateTile()
    }

    override fun onStartListening() {
        h.removeCallbacks(tick)
        if (updateTile()) h.postDelayed(tick, 1000)
    }

    override fun onStopListening() {
        h.removeCallbacks(tick)
    }

    override fun onClick() {
        when (unlock().phase) {
            Phase.LOCKED -> openScreen(MainActivity::class.java)
            Phase.WAITING -> openScreen(CooldownActivity::class.java)
            Phase.OPEN -> {
                clearUnlock()
                updateTile()
            }
        }
    }

    private fun updateTile(): Boolean {
        val tile = qsTile ?: return false
        val u = unlock()
        when (u.phase) {
            Phase.LOCKED -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = "LOCKED"
                tile.subtitle = getString(R.string.app_name)
            }
            Phase.WAITING -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = "COOLDOWN ${formatTime(u.msLeft)}"
                tile.subtitle = getString(R.string.app_name)
            }
            Phase.OPEN -> {
                tile.state = Tile.STATE_INACTIVE
                tile.label = "OPEN ${formatTime(u.msLeft)}"
                tile.subtitle = "Tap to lock"
            }
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_lock)
        tile.updateTile()
        return u.phase != Phase.LOCKED
    }

    private fun openScreen(cls: Class<*>) {
        val intent = Intent(this, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
