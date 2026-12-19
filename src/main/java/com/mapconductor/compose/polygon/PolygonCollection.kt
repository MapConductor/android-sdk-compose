package com.mapconductor.compose.polygon

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.mapconductor.compose.LocalOverlayTileActivity
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.listVersions
import com.mapconductor.compose.rememberAddProgress
import com.mapconductor.core.InternalMapConductorApi
import com.mapconductor.core.OwnedOverlays
import com.mapconductor.core.controller.OverlayKind
import com.mapconductor.core.polygon.PolygonState
import com.mapconductor.core.polygon.syncPolygonState
import com.mapconductor.core.polygon.unionHolesInPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * [Polygons], for any list whose items are drawn by a polygon each:
 * `Rectangles` hands over the polygon of each rectangle through it.
 */
@InternalMapConductorApi
@Composable
fun <T> MapViewScope.PolygonCollection(
    states: List<T>,
    polygonOf: (T) -> PolygonState,
    onAddStart: ((total: Int) -> Unit)?,
    onAddProgress: ((added: Int, total: Int) -> Unit)?,
    onAddEnd: ((total: Int) -> Unit)?,
) {
    val collector = LocalPolygonCollector.current
    // The ids this Polygons() put on the map, each with the object that first brought it.
    val owned = remember { OwnedOverlays<PolygonState>(::syncPolygonUnioningHoles) }
    val activityOf = LocalOverlayTileActivity.current
    val tileActivity = remember(activityOf) { activityOf(OverlayKind.Polygon) }
    val progress = rememberAddProgress(onAddStart, onAddProgress, onAddEnd, tileActivity)
    val tracking = onAddStart != null || onAddProgress != null || onAddEnd != null

    LaunchedEffect(states) {
        // Again after each add to a mutableStateListOf: see listVersions.
        listVersions(states).collect { items ->
            val (list, change) =
                withContext(Dispatchers.Default) {
                    @Suppress("UNCHECKED_CAST")
                    val list = if (polygonOf === identity) items as List<PolygonState> else items.map(polygonOf)
                    val prevIds = owned.ids
                    // Union the holes once per newly added state, as Polygon(state) does.
                    for (state in list) {
                        if (state.id !in prevIds && state.holes.size > 1) {
                            state.unionHolesInPlace()
                        }
                    }
                    // An id already on the map keeps its object and takes the new one's values.
                    list to owned.set(list)
                }
            // Before the hand-over, so that no arrival comes ahead of it.
            progress.track(change.states, change.ids, if (tracking) change.added else emptyList())
            withContext(Dispatchers.Default) {
                // Merge only the ids this Polygons() owns, so several
                // Polygons()/Polygon() can share one map's collector.
                collector.flow.update { current ->
                    val next = current.toMutableMap()
                    for (id in change.removedIds) next.remove(id)
                    for (state in change.states) next[state.id] = state
                    next
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Remove only the polygons this Polygons() owns on dispose.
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

/**
 * [syncPolygonState], then the holes unioned as for a new polygon -- only when
 * the copy changed them: unioning is not cheap and the result is kept.
 */
private fun syncPolygonUnioningHoles(
    target: PolygonState,
    source: PolygonState,
) {
    val holes = target.holes
    syncPolygonState(target, source)
    if (target.holes !== holes && target.holes.size > 1) target.unionHolesInPlace()
}

/** Polygons hand their own list over as it is. */
internal val identity: (PolygonState) -> PolygonState = { it }
