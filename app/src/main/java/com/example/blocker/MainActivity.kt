package com.example.blocker

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blocker.ui.Ink
import com.example.blocker.ui.Lime
import com.example.blocker.ui.Paper
import com.example.blocker.ui.SealTheme
import com.example.blocker.ui.SealType
import com.example.blocker.ui.hardShadow
import com.example.blocker.ui.screens.AlertsScreen
import com.example.blocker.ui.screens.LedgerScreen
import com.example.blocker.ui.screens.SealsScreen
import com.example.blocker.ui.screens.TodayScreen
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private lateinit var model: AppModel
    private var tab by mutableIntStateOf(TAB_SEALS)
    private var resumes by mutableIntStateOf(0)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT),
        )
        model = AppModel(applicationContext)
        model.reload()
        // First run lands on SEALS (setup); after that on TODAY once usage access is on.
        tab = intent.getIntExtra(EXTRA_TAB, if (model.protection.usage) TAB_TODAY else TAB_SEALS)
        setContent { SealTheme { BlockerApp(model, tab, resumes) { tab = it } } }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        if (i.hasExtra(EXTRA_TAB)) tab = i.getIntExtra(EXTRA_TAB, tab)
    }

    override fun onResume() {
        super.onResume()
        model.reload()
        resumes++
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(code: Int, perms: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        model.reload()
    }
}

private val tabs = listOf("TODAY", "LEDGER", "SEALS", "ALERTS")

@Composable
private fun BlockerApp(model: AppModel, tab: Int, resumes: Int, onTab: (Int) -> Unit) {
    LaunchedEffect(Unit) {
        while (true) {
            model.tick()
            delay(1000)
        }
    }
    // Usage: on every resume, then once a minute while visible.
    LaunchedEffect(resumes) {
        while (true) {
            model.loadUsage()
            delay(60_000)
        }
    }

    Scaffold(
        containerColor = Paper,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { BottomBar(tab, onTab) },
    ) { pad ->
        Box(Modifier.padding(pad).statusBarsPadding()) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) },
                label = "tab",
            ) { t ->
                when (t) {
                    TAB_TODAY -> TodayScreen(model)
                    TAB_LEDGER -> LedgerScreen(model)
                    TAB_SEALS -> SealsScreen(model)
                    else -> AlertsScreen(model)
                }
            }
        }
    }
}

/** Numbered index tabs, like the tabs on a ledger book. */
@Composable
private fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Paper)
            .drawBehind { drawLine(Ink, Offset(0f, 0f), Offset(size.width, 0f), 2.5.dp.toPx()) }
            .navigationBarsPadding()
            .padding(start = 14.dp, end = 17.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        tabs.forEachIndexed { i, label ->
            val on = i == selected
            Column(
                Modifier
                    .weight(1f)
                    .then(if (on) Modifier.hardShadow(3.dp) else Modifier)
                    .background(if (on) Lime else Color.Transparent)
                    .border(2.dp, if (on) Ink else Ink.copy(alpha = 0.3f))
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("0${i + 1}", style = SealType.Label.copy(fontSize = 9.sp), color = Ink.copy(alpha = if (on) 0.8f else 0.5f))
                Text(
                    label,
                    style = SealType.Label.copy(fontSize = 10.sp, letterSpacing = 0.6.sp),
                    color = if (on) Ink else Ink.copy(alpha = 0.7f),
                    maxLines = 1,
                )
            }
        }
    }
}
