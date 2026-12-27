package dev.shelt33r.fluxcharge.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/**
 * Spring physics tuned for smooth 120 FPS LTPO/Adaptive displays.
 */
object TemplateSprings {
    val Interactive: SpringSpec<Float> = spring(
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessMediumLow
    )

    val SnappyFloat: SpringSpec<Float> = spring(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMedium
    )

    val PillDp: SpringSpec<Dp> = spring(
        dampingRatio = 0.80f,
        stiffness = Spring.StiffnessMediumLow
    )
}

/**
 * Energy-efficient UI ticker that automatically stops when:
 * 1. The Activity lifecycle drops below `STARTED` (app goes to background).
 * 2. `Intent.ACTION_SCREEN_OFF` is received.
 * 3. [enabled] is false.
 */
@Composable
fun rememberScreenAwareTick(
    enabled: Boolean = true,
    intervalMs: Long = 1000L
): Long {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var screenOn by remember { mutableStateOf(true) }
    var tickCount by remember { mutableLongStateOf(0L) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> screenOn = false
                    Intent.ACTION_SCREEN_ON -> screenOn = true
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        context.applicationContext.registerReceiver(receiver, filter)
        onDispose {
            runCatching { context.applicationContext.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(lifecycleOwner, enabled, screenOn, intervalMs) {
        if (!enabled || !screenOn) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(intervalMs)
                tickCount += 1L
            }
        }
    }

    return tickCount
}
