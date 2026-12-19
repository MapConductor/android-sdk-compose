package com.mapconductor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import com.mapconductor.core.controller.MapViewControllerInterface
import com.mapconductor.core.map.MapOverlayInterface
import com.mapconductor.core.map.MapOverlayRegistry
import kotlinx.coroutines.FlowPreview

/**
 * Moved to core ([com.mapconductor.core.map.MapViewScope]); this name stays so
 * providers and apps that import it from here keep compiling.
 */
typealias MapViewScope = com.mapconductor.core.map.MapViewScope

@OptIn(FlowPreview::class)
@Composable
fun CollectAndRenderOverlays(
    registry: MapOverlayRegistry,
    controller: MapViewControllerInterface,
) {
    registry.getAll().forEach { overlay ->
        @Suppress("UNCHECKED_CAST")
        val typedOverlay = overlay as MapOverlayInterface<Any>
        val flowState = typedOverlay.flow.collectAsState()

        LaunchedEffect(flowState.value) {
            typedOverlay.render(flowState.value, controller)
        }
    }
}
