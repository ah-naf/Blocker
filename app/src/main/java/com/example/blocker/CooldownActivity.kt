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
                    Phase.WAITING -> Tag("WAITING", Lime)
                    Phase.OPEN -> Tag("UNLOCKED", Vermilion)
                }
            }
            Spacer(Modifier.height(8.dp))
            Ruler()
            Spacer(Modifier.height(28.dp))
            OutlineTitle(
                when (u.phase) { Phase.LOCKED -> "LOCKED"; Phase.WAITING -> "WAITING"; Phase.OPEN -> "UNLOCKED" },
                fill = when (u.phase) { Phase.LOCKED -> Receipt; Phase.WAITING -> Lime; Phase.OPEN -> Vermilion },
                fontSize = 52,
            )
        }

        Column {
            SectionLabel(when (u.phase) { Phase.LOCKED -> "NO UNLOCK REQUESTED"; Phase.WAITING -> "UNTIL UNLOCKED"; Phase.OPEN -> "LEFT TO MAKE CHANGES" })
            Text(
                if (u.phase == Phase.LOCKED) "--:--" else formatTime(u.msLeft),
                style = SealType.Numeral.copy(fontSize = 110.sp, lineHeight = 110.sp),
                maxLines = 1,
            )
            Spacer(Modifier.height(16.dp))
            SegmentBar(
                when (u.phase) {
                    Phase.WAITING -> 1f - u.msLeft.toFloat() / ctx.waitMs()
                    Phase.OPEN -> u.msLeft.toFloat() / ctx.openMs()
                    Phase.LOCKED -> 0f
                },
            )
            Spacer(Modifier.height(18.dp))
            Text(
                when (u.phase) {
                    Phase.WAITING -> "Still want it? At zero you get ${durationLabel(ctx.openMs())} to unblock apps or change settings."
                    Phase.OPEN -> "Make your changes now. Everything locks again at zero."
                    Phase.LOCKED -> "Request an unlock in the Block tab. You'll wait ${durationLabel(ctx.waitMs())} first."
                },
                style = SealType.Voice,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (u.phase != Phase.LOCKED) {
                BrutalButton(
                    if (u.phase == Phase.OPEN) "LOCK NOW" else "CANCEL UNLOCK",
                    // Nothing left to show once locked, so go back to where the person came from.
                    { ctx.clearUnlock(byUser = true); onClose() },
                    fill = Receipt,
                    shadow = 4.dp,
                )
            }
            BrutalButton("CLOSE", onClose, fill = Ink, content = Lime, shadowColor = Vermilion)
        }
    }
}
