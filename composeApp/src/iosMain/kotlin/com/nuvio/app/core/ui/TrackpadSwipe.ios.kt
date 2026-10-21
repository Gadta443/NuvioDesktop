package com.nuvio.app.core.ui

import androidx.compose.ui.Modifier

internal actual fun Modifier.trackpadSwipe(enabled: Boolean, onSwipe: (direction: Int) -> Unit): Modifier = this
