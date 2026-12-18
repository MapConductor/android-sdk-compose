package com.mapconductor.compose.info

import androidx.compose.runtime.Composable

/**
 * Moved to core ([com.mapconductor.core.info.InfoBubbleEntry]); this name stays
 * for code that imports it from here.
 */
typealias InfoBubbleEntry = com.mapconductor.core.info.InfoBubbleEntry

/**
 * The bubble's content as the Compose layer registered it. Core keeps it as
 * an opaque handle; every bubble registered from Compose holds a composable.
 */
@Suppress("UNCHECKED_CAST")
val InfoBubbleEntry.composableContent: @Composable () -> Unit
    get() = content as @Composable () -> Unit
