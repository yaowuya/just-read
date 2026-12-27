package app.justread.ui.reader

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.justread.ui.LibraryViewModel
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay

/** 弹窗、切章、退后台均结算一次，重排和翻页不会生成额外足迹。 */
@Composable
internal fun ReadingSession(
    model: LibraryViewModel,
    visit: Deferred<String?>?,
    active: Boolean,
    keepScreenOn: Boolean,
) {
    val view = LocalView.current
    if (active && keepScreenOn) {
        DisposableEffect(view) {
            val previous = view.keepScreenOn
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = previous }
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(visit, active, lifecycle) {
        if (!active || visit == null) return@LaunchedEffect
        // 生命周期事件直接停止计时，不能依赖锁屏后可能不再到来的重组帧。
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var since = SystemClock.elapsedRealtime()
            fun settle() {
                val now = SystemClock.elapsedRealtime()
                model.addReadingTime(visit, now - since)
                since = now
            }
            try {
                while (true) {
                    delay(30_000L)
                    settle()
                }
            } finally {
                settle()
            }
        }
    }
}
