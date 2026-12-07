package com.mapconductor.compose.rectangle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.polygon.Polygon
import com.mapconductor.compose.polygon.PolygonCollection
import com.mapconductor.core.features.GeoRectBounds
import com.mapconductor.core.rectangle.OnRectangleEventHandler
import com.mapconductor.core.rectangle.RectangleState
import com.mapconductor.core.rectangle.polygonOf
import java.io.Serializable

/** Puts [state] on the map. Assigning its properties changes it in place. */
@Composable
fun MapViewScope.Rectangle(state: RectangleState) {
    Polygon(polygonOf(state))
}

/**
 * Efficiently add many rectangles without creating one Composable per
 * rectangle, as `Polygons(states)` does for polygons; [onAddStart],
 * [onAddProgress] and [onAddEnd] mean what they mean there.
 */
@Composable
fun MapViewScope.Rectangles(
    states: List<RectangleState>,
    onAddStart: ((total: Int) -> Unit)? = null,
    onAddProgress: ((added: Int, total: Int) -> Unit)? = null,
    onAddEnd: ((total: Int) -> Unit)? = null,
) {
    PolygonCollection(states, ::polygonOf, onAddStart, onAddProgress, onAddEnd)
}

/**
 * A rectangle from its properties. The state is made again when any of them
 * changes; keep a [RectangleState] to move one around instead.
 */
@Composable
fun MapViewScope.Rectangle(
    bounds: GeoRectBounds,
    id: String? = null,
    strokeColor: Color = Color.Black,
    strokeWidth: Dp = 1.dp,
    fillColor: Color = Color.Transparent,
    zIndex: Int = 0,
    extra: Serializable? = null,
    onClick: OnRectangleEventHandler? = null,
) {
    val state =
        remember(bounds.southWest, bounds.northEast, id, strokeColor, strokeWidth, fillColor, zIndex, extra) {
            RectangleState(
                bounds = bounds,
                id = id,
                strokeColor = strokeColor,
                strokeWidth = strokeWidth,
                fillColor = fillColor,
                zIndex = zIndex,
                extra = extra,
            )
        }
    state.onClick = onClick
    Rectangle(state)
}
