// iOS の AddProgress.swift、React の AddProgress.ts と名前を揃えている。
@file:Suppress("ktlint:standard:filename")

package com.mapconductor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.mapconductor.core.InternalMapConductorApi
import com.mapconductor.core.OverlayAddedListeners
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Moved to core ([com.mapconductor.core.AddProgressTracker]), where every UI
 * layer finds it; this name stays for hosts that import it from here.
 */
@InternalMapConductorApi
typealias AddProgressTracker = com.mapconductor.core.AddProgressTracker

/**
 * The tracker for one collection, listening only while one of the callbacks
 * is set. [activity] says whether the map's tilers for this kind of overlay
 * are drawing (see `BaseMapViewController.tileActivity`).
 */
@InternalMapConductorApi
@Composable
internal fun rememberAddProgress(
    onAddStart: ((total: Int) -> Unit)?,
    onAddProgress: ((added: Int, total: Int) -> Unit)?,
    onAddEnd: ((total: Int) -> Unit)?,
    activity: List<StateFlow<Boolean>> = emptyList(),
): AddProgressTracker {
    val scope = rememberCoroutineScope()
    val tracker = remember { AddProgressTracker(scope) }
    SideEffect {
        tracker.onAddStart = onAddStart
        tracker.onAddProgress = onAddProgress
        tracker.onAddEnd = onAddEnd
    }
    val wanted = onAddStart != null || onAddProgress != null || onAddEnd != null
    DisposableEffect(tracker, wanted) {
        val remove = if (wanted) OverlayAddedListeners.add(tracker::arrived) else null
        onDispose { remove?.invoke() }
    }
    LaunchedEffect(tracker, wanted, activity) {
        if (!wanted || activity.isEmpty()) return@LaunchedEffect
        combine(activity) { busy -> busy.any { it } }
            .distinctUntilChanged()
            .collect { tracker.drawingChanged(it) }
    }
    DisposableEffect(tracker) { onDispose { tracker.dispose() } }
    return tracker
}
