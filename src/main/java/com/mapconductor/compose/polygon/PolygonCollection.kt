package com.mapconductor.compose.polygon

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.mapconductor.compose.LocalOverlayTileActivity
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.listVersions
import com.mapconductor.compose.rememberAddProgress
import com.mapconductor.core.InternalMapConductorApi
import com.mapconductor.core.controller.OverlayKind
import com.mapconductor.core.polygon.PolygonState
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
    val prevIdsState = remember { mutableStateOf<Set<String>>(emptySet()) }
    val activityOf = LocalOverlayTileActivity.current
    val tileActivity = remember(activityOf) { activityOf(OverlayKind.Polygon) }
    val progress = rememberAddProgress(onAddStart, onAddProgress, onAddEnd, tileActivity)
    val tracking = onAddStart != null || onAddProgress != null || onAddEnd != null

    LaunchedEffect(states) {
        // Again after each add to a mutableStateListOf: see listVersions.
        listVersions(states).collect { items ->
            val prevIds = prevIdsState.value
            val (list, nextIds, added) =
                withContext(Dispatchers.Default) {
                    @Suppress("UNCHECKED_CAST")
                    val list = if (polygonOf === identity) items as List<PolygonState> else items.map(polygonOf)
                    // Union the holes once per newly added state, as Polygon(state) does.
                    for (state in list) {
                        if (state.id !in prevIds && state.holes.size > 1) {
                            state.unionHolesInPlace()
                        }
                    }
                    Triple(list, list.asSequence().map { it.id }.toSet(), progress.newStates(list, prevIds, tracking))
                }
            prevIdsState.value = nextIds
            // Before the hand-over, so that no arrival comes ahead of it.
            progress.track(list, nextIds, added)
            withContext(Dispatchers.Default) {
                val removedIds = prevIds - nextIds
                // Merge only the ids this Polygons() owns, so several
                // Polygons()/Polygon() can share one map's collector.
                collector.flow.update { current ->
                    val next = current.toMutableMap()
                    for (id in removedIds) next.remove(id)
                    for (state in list) next[state.id] = state
                    next
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Remove only the polygons this Polygons() owns on dispose.
            val ownIds = prevIdsState.value
            if (ownIds.isNotEmpty()) {
                collector.flow.update { current ->
                    val next = current.toMutableMap()
                    for (id in ownIds) next.remove(id)
                    next
                }
            }
            prevIdsState.value = emptySet()
        }
    }
}

/** Polygons hand their own list over as it is. */
internal val identity: (PolygonState) -> PolygonState = { it }
