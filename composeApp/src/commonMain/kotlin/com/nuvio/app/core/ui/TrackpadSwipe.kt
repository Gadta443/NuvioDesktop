package com.nuvio.app.core.ui

import androidx.compose.ui.Modifier

/**
 * Calls [onSwipe] once per sideways two-finger trackpad swipe (or sideways wheel scroll) over this element: 1 to go
 * forward, -1 to go back. Up-and-down scrolling passes through untouched. Does nothing where there is no trackpad.
 */
internal expect fun Modifier.trackpadSwipe(enabled: Boolean, onSwipe: (direction: Int) -> Unit): Modifier
