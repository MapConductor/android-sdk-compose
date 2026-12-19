package com.mapconductor.compose.circle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.LocalOverlayTileActivity
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.listVersions
import com.mapconductor.compose.rememberAddProgress
import com.mapconductor.core.OverlayStateList
import com.mapconductor.core.OwnedOverlays
import com.mapconductor.core.circle.CircleState
import com.mapconductor.core.circle.CircleTilingOptions
import com.mapconductor.core.circle.OnCircleEventHandler
import com.mapconductor.core.circle.syncCircleState
import com.mapconductor.core.controller.OverlayKind
import com.mapconductor.core.copyOverlayStates
import com.mapconductor.core.features.GeoPointInterface
import java.io.Serializable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

@Composable
fun MapViewScope.Circle(state: CircleState) {
    val collector = LocalCircleCollector.current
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
 * Efficiently add many circles without creating one Composable per circle.
 *
 * The same shape as [com.mapconductor.compose.polyline.Polylines] and
 * [com.mapconductor.compose.polygon.Polygons]: one effect diffs the list
 * against the ids this call added last time and publishes the result in a
 * single collector update. Several Circles()/Circle() can share one map.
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
fun MapViewScope.Circles(
    states: List<CircleState>,
    onAddStart: ((total: Int) -> Unit)? = null,
    onAddProgress: ((added: Int, total: Int) -> Unit)? = null,
    onAddEnd: ((total: Int) -> Unit)? = null,
) {
    val collector = LocalCircleCollector.current
    // The ids this Circles() put on the map, each with the object that first brought it.
    val owned = remember { OwnedOverlays<CircleState>(::syncCircleState) }
    // The membership this Circles() last published as its own list, while it is still the published one.
    val ownList = remember { arrayOfNulls<OverlayStateList<CircleState>>(1) }
    val activityOf = LocalOverlayTileActivity.current
    val tileActivity = remember(activityOf) { activityOf(OverlayKind.Circle) }
    val progress = rememberAddProgress(onAddStart, onAddProgress, onAddEnd, tileActivity)
    val tracking = onAddStart != null || onAddProgress != null || onAddEnd != null

    LaunchedEffect(states) {
        // Again after each add to a mutableStateListOf: see listVersions.
        listVersions(states).collect { list ->
            val wasEmpty = owned.size == 0
            // An id already on the map keeps its object and takes the new one's values.
            val change = withContext(Dispatchers.Default) { owned.set(list) }
            val handed = change.states
            // Before the hand-over, so that no arrival comes ahead of it.
            progress.track(handed, change.ids, if (tracking) change.added else emptyList())
            withContext(Dispatchers.Default) {
                // While this Circles() is the only writer -- the published membership
                // is still the list it published last, or there is nothing yet -- its
                // list is handed over as it is. Building a map of hundreds of
                // thousands of circles took seconds per hand-over, and so did walking it.
                val handOver = if (change.ids.size == handed.size) OverlayStateList(handed.toList()) else null
                collector.flow.update { current ->
                    val alone = current === ownList[0] || (current.isEmpty() && wasEmpty)
                    if (handOver != null && alone) {
                        handOver
                    } else {
                        // Merge only the ids this Circles() owns, so several
                        // Circles()/Circle() can share one map's collector.
                        val next = copyOverlayStates(current)
                        for (id in change.removedIds) next.remove(id)
                        for (state in handed) next[state.id] = state
                        next
                    }
                }
                ownList[0] = handOver?.takeIf { collector.flow.value === it }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Remove only the circles this Circles() owns on dispose.
            val ownIds = owned.clear()
            if (ownIds.isNotEmpty()) {
                collector.flow.update { current ->
                    if (current === ownList[0]) {
                        mutableMapOf()
                    } else {
                        val next = copyOverlayStates(current)
                        for (id in ownIds) next.remove(id)
                        next
                    }
                }
            }
            ownList[0] = null
        }
    }
}

/**
 * How this map draws many circles: as raster tiles once there are enough of
 * them ([CircleTilingOptions.Default]), never ([CircleTilingOptions.Disabled]),
 * or at another threshold. Without it the map uses [CircleTilingOptions.Default].
 *
 * Read when the circles are handed to the map, so put it in the map's content
 * before them; a change takes effect the next time they are handed over
 * (recreate the map to apply it to an unchanged list).
 */
@Composable
fun MapViewScope.CircleTiling(options: CircleTilingOptions) {
    val scope = this
    SideEffect {
        scope.circleTilingOptions.value = options
    }
}

@Composable
fun MapViewScope.Circle(
    center: GeoPointInterface,
    radiusMeters: Double,
    id: String? = null,
    geodesic: Boolean = true,
    clickable: Boolean = true,
    strokeColor: Color = Color.Red,
    strokeWidth: Dp = 1.dp,
    fillColor: Color = Color.White.copy(alpha = 0.5f),
    zIndex: Int? = null,
    extra: Serializable? = null,
    onClick: OnCircleEventHandler? = null,
) {
    val state =
        CircleState(
            id = id,
            center = center,
            radiusMeters = radiusMeters,
            geodesic = geodesic,
            clickable = clickable,
            strokeColor = strokeColor,
            strokeWidth = strokeWidth,
            fillColor = fillColor,
            zIndex = zIndex,
            extra = extra,
            onClick = onClick,
        )
    Circle(state)
}
