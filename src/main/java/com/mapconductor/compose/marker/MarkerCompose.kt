package com.mapconductor.compose.marker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.listVersions
import com.mapconductor.compose.rememberAddProgress
import com.mapconductor.core.OwnedOverlays
import com.mapconductor.core.features.GeoPointInterface
import com.mapconductor.core.marker.MarkerAnimation
import com.mapconductor.core.marker.MarkerIconInterface
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.marker.OnMarkerEventHandler
import com.mapconductor.core.marker.syncMarkerState
import java.io.Serializable
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

@Composable
fun MapViewScope.Marker(state: MarkerState) {
    val collector = LocalMarkerCollector.current
    LaunchedEffect(state) {
        collector.add(state)
    }

    DisposableEffect(state.id) {
        onDispose {
            collector.remove(state.id)
        }
    }
}

/**
 * Efficiently add many markers without creating one Composable per marker.
 *
 * This avoids large composition overhead (thousands of LaunchedEffects/DisposableEffects)
 * by performing batched add/remove in a single effect.
 *
 * [onAddStart], [onAddProgress] and [onAddEnd] show that a long list is being
 * put on the map. `onAddStart(total)` comes when the list brings states the
 * map does not have yet, `onAddProgress(added, total)` at most every 100 ms,
 * and `onAddEnd(total)` once all of them are on the map, at the same moment as
 * their `onAdded` (for tiled states: their tiles were handed to the map). A
 * state removed before it got there no longer counts. A list that adds states
 * while an earlier one is still coming starts over without an `onAddEnd` for
 * the earlier one; a list that only updates or removes calls nothing. They run
 * on the main thread.
 */
@Composable
fun MapViewScope.Markers(
    states: List<MarkerState>,
    onAddStart: ((total: Int) -> Unit)? = null,
    onAddProgress: ((added: Int, total: Int) -> Unit)? = null,
    onAddEnd: ((total: Int) -> Unit)? = null,
) {
    val collector = LocalMarkerCollector.current
    // The ids this Markers() put on the map, each with the object that first brought it.
    val owned = remember { OwnedOverlays<MarkerState>(::syncMarkerState) }
    val progress = rememberAddProgress(onAddStart, onAddProgress, onAddEnd)
    val tracking = onAddStart != null || onAddProgress != null || onAddEnd != null

    LaunchedEffect(states) {
        // Again after each add to a mutableStateListOf: see listVersions.
        listVersions(states).collect { list ->
            val startedAt = SystemClock.elapsedRealtime()
            markerTrace("collector effect start count=${list.size}")
            // An id already on the map keeps its object and takes the new one's values.
            val change = withContext(Dispatchers.Default) { owned.set(list) }
            markerTrace("collector ids created count=${change.ids.size}")
            // Before the hand-over, so that no arrival comes ahead of it.
            progress.track(change.states, change.ids, if (tracking) change.added else emptyList())
            // For very large marker sets, avoid per-marker SharedFlow emits which can backpressure and
            // block rendering; instead publish the whole map in one StateFlow update.
            withContext(Dispatchers.Default) {
                // Merge only the ids this Markers() owns into the shared collector so
                // several Markers()/Marker() can share one map without clobbering each
                // other. Assigning the whole map (a full replace) dropped everyone
                // else's markers, so the last Markers() to run won and erased the rest.
                collector.flow.update { current ->
                    val next = current.toMutableMap()
                    for (id in change.removedIds) next.remove(id)
                    for (state in change.states) next[state.id] = state
                    next
                }
                markerTrace(
                    "collector flow assigned count=${list.size} " +
                        "elapsedMs=${SystemClock.elapsedRealtime() - startedAt}",
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Remove only the markers this Markers() owns on dispose, not the
            // whole collection.
            val ownIds = owned.clear()
            if (ownIds.isNotEmpty()) {
                collector.flow.update { current ->
                    val next = current.toMutableMap()
                    for (id in ownIds) next.remove(id)
                    next
                }
            }
        }
    }
}

private fun markerTrace(message: String) {
    Log.d(
        "MCMarkerTrace",
        "[ComposeSDK][t=${SystemClock.elapsedRealtime()}]" +
            "[thread=${Thread.currentThread().name}] $message",
    )
}

@Composable
fun MapViewScope.Marker(
    position: GeoPointInterface,
    id: String? = null,
    zIndex: Int? = null,
    clickable: Boolean = true,
    draggable: Boolean = false,
    icon: MarkerIconInterface? = null,
    animation: MarkerAnimation? = null,
    extra: Serializable? = null,
    onClick: OnMarkerEventHandler? = null,
    onDragStart: OnMarkerEventHandler? = null,
    onDrag: OnMarkerEventHandler? = null,
    onDragEnd: OnMarkerEventHandler? = null,
    onAnimateStart: OnMarkerEventHandler? = null,
    onAnimateEnd: OnMarkerEventHandler? = null,
) {
    val state =
        MarkerState(
            id = id,
            position = position,
            extra = extra,
            animation = animation,
            zIndex = zIndex,
            clickable = clickable,
            draggable = draggable,
            icon = icon,
            onClick = onClick,
            onDragStart = onDragStart,
            onDrag = onDrag,
            onDragEnd = onDragEnd,
            onAnimateStart = onAnimateStart,
            onAnimateEnd = onAnimateEnd,
        )
    Marker(state)
}
