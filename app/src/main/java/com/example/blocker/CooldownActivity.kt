package com.example.blocker

import android.graphics.Color as AColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blocker.ui.BrutalButton
import com.example.blocker.ui.Ink
import com.example.blocker.ui.Lime
import com.example.blocker.ui.OutlineTitle
import com.example.blocker.ui.Paper
import com.example.blocker.ui.Receipt
import com.example.blocker.ui.Ruler
import com.example.blocker.ui.SealTheme
import com.example.blocker.ui.SealType
import com.example.blocker.ui.SectionLabel
import com.example.blocker.ui.SegmentBar
import com.example.blocker.ui.Tag
import com.example.blocker.ui.Vermilion
import kotlinx.coroutines.delay

/** Live view of the unlock cooldown / window. Opened from the notification, the tile and the Unlock card. */
class CooldownActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT),
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { SealTheme { CooldownScreen(onClose = ::finish) } }
    }
}

@Composable
private fun CooldownScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val u by produceState(ctx.unlock()) {
        while (true) {
            value = ctx.unlock()
            delay(250)
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Paper)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 26.dp, top = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("UNLOCK")
                when (u.phase) {
                    Phase.LOCKED -> Tag("LOCKED", Paper)
                    Phase.WAITING -> Tag("COOLDOWN", Lime)
                    Phase.OPEN -> Tag("OPEN", Vermilion)
                }
            }
            Spacer(Modifier.height(8.dp))
            Ruler()
            Spacer(Modifier.height(28.dp))
            OutlineTitle(
                when (u.phase) { Phase.LOCKED -> "SEALED"; Phase.WAITING -> "COOLDOWN"; Phase.OPEN -> "OPEN" },
                fill = when (u.phase) { Phase.LOCKED -> Receipt; Phase.WAITING -> Lime; Phase.OPEN -> Vermilion },
                fontSize = 52,
            )
        }

        Column {
            SectionLabel(when (u.phase) { Phase.LOCKED -> "NOTHING RUNNING"; Phase.WAITING -> "UNTIL THE WINDOW OPENS"; Phase.OPEN -> "LEFT IN THE WINDOW" })
            Text(
                if (u.phase == Phase.LOCKED) "--:--" else formatTime(u.msLeft),
                style = SealType.Numeral.copy(fontSize = 110.sp, lineHeight = 110.sp),
                maxLines = 1,
            )
            Spacer(Modifier.height(16.dp))
            SegmentBar(
                when (u.phase) {
                    Phase.WAITING -> 1f - u.msLeft.toFloat() / WAIT_MS
                    Phase.OPEN -> u.msLeft.toFloat() / OPEN_MS
                    Phase.LOCKED -> 0f
                },
            )
            Spacer(Modifier.height(18.dp))
            Text(
                when (u.phase) {
                    Phase.WAITING -> "Sit with it. Lists and Settings open at zero, for ${durationLabel(OPEN_MS)}."
                    Phase.OPEN -> "Do what you came to do. It seals itself at zero."
                    Phase.LOCKED -> "Request an unlock on the SEALS tab to start a ${durationLabel(WAIT_MS)} cooldown."
                },
                style = SealType.Voice,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (u.phase != Phase.LOCKED) {
                BrutalButton(
                    if (u.phase == Phase.OPEN) "SEAL IT NOW" else "CANCEL COOLDOWN",
                    { ctx.clearUnlock() },
                    fill = Receipt,
                    shadow = 4.dp,
                )
            }
            BrutalButton("CLOSE", onClose, fill = Ink, content = Lime, shadowColor = Vermilion)
        }
    }
}
