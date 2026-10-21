package com.nuvio.app.core.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

// A swipe ends once its events (including the trackpad's momentum) pause this long.
private const val SwipeIdleMs = 300L

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun Modifier.trackpadSwipe(enabled: Boolean, onSwipe: (direction: Int) -> Unit): Modifier {
    if (!enabled) return this

    return pointerInput(onSwipe) {
        val threshold = 40.dp.toPx()
        val wheelStep = 10.dp.toPx() // what Compose scrolls per macOS wheel unit
        var distance = 0f
        var turned = false
        var lastEventAt = 0L
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull() ?: continue
                // How far forward the content would scroll. macOS trackpads send pans (finger movement, so negated),
                // mice send wheel steps.
                val forward = when (event.type) {
                    PointerEventType.PanStart -> {
                        distance = 0f
                        turned = false
                        continue
                    }
                    PointerEventType.PanMove -> -change.panOffset
                    PointerEventType.Scroll -> change.scrollDelta * wheelStep
                    else -> continue
                }
                if (abs(forward.x) <= abs(forward.y)) continue

                change.consume()
                if (change.uptimeMillis - lastEventAt > SwipeIdleMs) {
                    distance = 0f
                    turned = false
                }
                lastEventAt = change.uptimeMillis
                if (turned) continue

                distance += forward.x
                if (abs(distance) >= threshold) {
                    turned = true // one page per swipe, however long it runs
                    onSwipe(if (distance > 0f) 1 else -1)
                }
            }
        }
    }
}
