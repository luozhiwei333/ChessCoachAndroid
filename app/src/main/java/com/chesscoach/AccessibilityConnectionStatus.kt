package com.chesscoach

/** Pure status mapping so UI/diagnostics cannot conflate a system toggle with a live binding. */
internal fun accessibilityConnectionStatus(systemEnabled: Boolean, connected: Boolean): String = when {
    connected -> "connected"
    systemEnabled -> "enabled_but_disconnected"
    else -> "system_disabled"
}
