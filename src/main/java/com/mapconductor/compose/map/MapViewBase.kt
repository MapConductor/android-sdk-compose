package com.mapconductor.compose.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mapconductor.compose.CollectAndRenderOverlays
import com.mapconductor.compose.LocalOverlayTileActivity
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.circle.LocalCircleCollector
import com.mapconductor.compose.groundimage.LocalGroundImageCollector
import com.mapconductor.compose.info.LocalInfoBubbleCollector
import com.mapconductor.compose.info.composableContent
import com.mapconductor.compose.marker.LocalMarkerCollector
import com.mapconductor.compose.marker.MarkerAnimationOverlayLayer
import com.mapconductor.compose.polygon.LocalPolygonCollector
import com.mapconductor.compose.polyline.LocalPolylineCollector
import com.mapconductor.compose.raster.LocalRasterLayerCollector
import com.mapconductor.core.InternalMapConductorApi
import com.mapconductor.core.OnMapLoadedHandler
import com.mapconductor.core.ResourceProvider
import com.mapconductor.core.circle.CircleCapableInterface
import com.mapconductor.core.controller.BaseMapViewController
import com.mapconductor.core.controller.OverlayKind
import com.mapconductor.core.controller.overlayTileActivity
import com.mapconductor.core.groundimage.GroundImageCapableInterface
import com.mapconductor.core.info.InfoBubbleOverlay
import com.mapconductor.core.map.CameraRestriction
import com.mapconductor.core.map.InitState
import com.mapconductor.core.map.LocalMapOverlayRegistry
import com.mapconductor.core.map.LocalMapServiceRegistry
import com.mapconductor.core.map.LocalMapViewController
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.map.MapCameraPositionInterface
import com.mapconductor.core.map.MapDesignTypeInterface
import com.mapconductor.core.map.MapOverlayRegistry
import com.mapconductor.core.map.MapViewHolderInterface
import com.mapconductor.core.map.MapViewState
import com.mapconductor.core.map.MapViewStateInterface
import com.mapconductor.core.map.MapViewStyle
import com.mapconductor.core.map.MapViewStyleEffect
import com.mapconductor.core.map.ScreenProjectionRequirement
import com.mapconductor.core.map.VectorStyleMutationSupportKey
import com.mapconductor.core.map.VectorStyleSupportKey
import com.mapconductor.core.map.resolveMapAttributions
import com.mapconductor.core.marker.MarkerCapableInterface
import com.mapconductor.core.marker.MarkerIconExtent
import com.mapconductor.core.marker.MarkerRenderingSupportKey
import com.mapconductor.core.polygon.PolygonCapableInterface
import com.mapconductor.core.polyline.PolylineCapableInterface
import com.mapconductor.core.raster.RasterLayerCapableInterface
import com.mapconductor.error.UnimplementedInitStateException
import android.util.Log
import android.view.View
import android.view.ViewGroup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

@OptIn(InternalMapConductorApi::class)
@Composable
fun <
    SpecificState : MapViewStateInterface<*>,
    // Replace Any with a base MapViewControllerInterface if you have one
    // Generic type for the actual Android Map View (e.g., com.google.android.gms.maps.MapView)
    SpecificController : BaseMapViewController,
    ActualMapView : View,
    // Generic type for the actual Map SDK object (e.g., GoogleMap, HereMapSDK.MapController)
    ActualMap : Any,
    // SpecificViewHolder is now constrained by your MapViewHolderInterface interface
    // and uses the ActualMapView and ActualMap generic types.
    SpecificScope : MapViewScope,
    SpecificHolder : MapViewHolderInterface<ActualMapView, ActualMap>,
> MapViewBase(
    state: SpecificState,
    cameraState: MutableState<MapCameraPositionInterface?>,
    modifier: Modifier = Modifier,
    viewProvider: @Composable () -> ActualMapView, // Function to get the Android View from ViewHolder
    scope: SpecificScope,
    registry: MapOverlayRegistry, // Replace with your actual registry type from scope.buildRegistry()
    sdkInitialize: suspend () -> Boolean = { true },
    holderProvider: suspend (mapView: ActualMapView) -> SpecificHolder,
    controllerProvider: suspend (holder: SpecificHolder) -> SpecificController,
    onMapLoaded: OnMapLoadedHandler? = null,
    customDisposableEffect: (@Composable (InitState, Ref<SpecificHolder>) -> Unit)? = null,
    style: MapViewStyle? = null,
    onStyleDiagnostics: ((List<String>) -> Unit)? = null,
    /**
     * Releases the SDK's map view after the map has left the composition.
     *
     * Called once, on the main thread, after the controller has been destroyed
     * and the view has been taken out of its parent. Every provider has to pass
     * this: a map view nobody destroys keeps its render thread (and through its
     * listeners the controller with every overlay) alive until the process runs
     * out of memory. It runs for a configuration change too -- the old Activity's
     * view is never shown again; what survives a rotation is the state.
     */
    onDestroyMapView: ((ActualMapView) -> Unit)? = null,
    /** Pushed to the controller whenever it changes; null lifts the restriction. */
    cameraRestriction: CameraRestriction? = null,
    content: (@Composable SpecificScope.() -> Unit)? = null,
) {
    ResourceProvider.init(LocalContext.current)
    val mapViewRef = remember { Ref<ActualMapView>() }
    val controllerRef = remember { Ref<SpecificController>() }
    val controllerStateRef = remember { Ref<SpecificState>() }
    val holderRef = remember { Ref<SpecificHolder>() }
    var initState by remember { mutableStateOf<InitState>(InitState.NotStarted) }
    val bubbles by scope.bubbleFlow.collectAsState()
    val markerAnimations by scope.markerAnimationFlow.collectAsState()
    val rasterLayers by scope.rasterLayerCollector.flow.collectAsState()
    val cameraTick = remember { mutableIntStateOf(0) }
    val controller = controllerRef.value

    // レジストリは state のものなので composable より長生きする（アプリが hoist する）。
    // ビューが消えたら、死んだコントローラを掴んだままの capability を取り下げる。
    // react の `useMarkerRenderingSupport` のクリーンアップと同じ位置づけで、
    // `clear()` ではなく `remove()` なのは他の capability を巻き添えにしないため。
    // 登録側は各プロバイダ（コントローラ生成時）。content の合成より前に登録される必要があり、
    // `MarkerClusterGroup` は登録が無ければその場で return するため、ここで put はしない。
    DisposableEffect(state) {
        onDispose {
            state.serviceRegistry.remove(MarkerRenderingSupportKey)
            state.serviceRegistry.remove(VectorStyleSupportKey)
            // Mapbox / MapLibre register a store whose callback holds the map's
            // holder and controller; left here it keeps the whole old map.
            state.serviceRegistry.remove(VectorStyleMutationSupportKey)
        }
    }

    // How the map looks, as a property of the map. One call, every provider:
    // what a style does to this particular backend is decided by what the
    // backend registered it can do, not here. See `MapViewStyleEffect`.
    MapViewStyleEffect(
        state = state,
        style = style,
        controller = controller,
        onDiagnostics = onStyleDiagnostics,
    )

    controller?.also {
        controller.setMapInitializedListener {
            initState = InitState.MapLoaded
            onMapLoaded?.invoke(state)
        }

        if (initState == InitState.MapLoaded) {
            // 5. 収集した子コンポーネントを描画する
            DisposableEffect(controller) {
                scope.groundImageCollector.setUpdateHandler { groundImageState ->
                    (controller as? GroundImageCapableInterface)?.let { groundImageCapable ->
                        if (groundImageCapable.hasGroundImage(groundImageState)) {
                            groundImageCapable.updateGroundImage(groundImageState)
                        }
                    }
                }
                scope.rasterLayerCollector.setUpdateHandler { rasterLayerState ->
                    (controller as? RasterLayerCapableInterface)?.let { rasterLayerCapable ->
                        if (rasterLayerCapable.hasRasterLayer(rasterLayerState)) {
                            rasterLayerCapable.updateRasterLayer(rasterLayerState)
                        }
                    }
                }
                scope.polygonCollector.setUpdateHandler { polygonState ->
                    (controller as? PolygonCapableInterface)?.let { polygonCapable ->
                        if (polygonCapable.hasPolygon(polygonState)) {
                            polygonCapable.updatePolygon(polygonState)
                        }
                    }
                }
                scope.polylineCollector.setUpdateHandler { polylineState ->
                    (controller as? PolylineCapableInterface)?.let { polylineCapable ->
                        if (polylineCapable.hasPolyline(polylineState)) {
                            polylineCapable.updatePolyline(polylineState)
                        }
                    }
                }
                scope.circleCollector.setUpdateHandler { circleState ->
                    (controller as? CircleCapableInterface)?.let { circleCapable ->
                        if (circleCapable.hasCircle(circleState)) {
                            circleCapable.updateCircle(circleState)
                        }
                    }
                }
                scope.markerCollector.setUpdateHandler { markerState ->
                    (controller as? MarkerCapableInterface)?.let { markerCapable ->
                        if (markerCapable.hasMarker(markerState)) {
                            markerCapable.updateMarker(markerState)
                        }
                    }
                }
                (controller as? MarkerCapableInterface)?.setMarkerAnimationOverlayHost { entry ->
                    scope.markerAnimationFlow.update { it + (entry.id to entry) }
                }

                onDispose {
                    (controller as? MarkerCapableInterface)?.setMarkerAnimationOverlayHost(null)
                    scope.markerAnimationFlow.value = emptyMap()
                    scope.groundImageCollector.setUpdateHandler(null)
                    scope.rasterLayerCollector.setUpdateHandler(null)
                    scope.polygonCollector.setUpdateHandler(null)
                    scope.polylineCollector.setUpdateHandler(null)
                    scope.circleCollector.setUpdateHandler(null)
                    scope.markerCollector.setUpdateHandler(null)
                }
            }

            CollectAndRenderOverlays(
                registry = registry, // This should come from the specific scope or be passed
                controller = controller,
            )
        }
    }

    LaunchedEffect(Unit) {
        snapshotFlow { state.cameraPosition }
            .map { camera ->
                // 丸めて比較キーに
                cameraInvalidationKey(camera)
            }.distinctUntilChanged()
            .collect { cameraTick.intValue = (cameraTick.intValue + 1) % 2 } // 変化時のみ
    }

    SubcomposeLayout(
        modifier = modifier.fillMaxSize().clipToBounds().background(Color.LightGray),
    ) { constraints ->
        // 2. Map フェーズ：先に Map の AndroidView をレイアウト
        val mapPlaceables =
            subcompose("map") {
                when (initState) {
                    InitState.NotStarted -> BasicMessage("Not initialized yet")
                    InitState.Failed -> BasicMessage("Failed to initialize")
                    InitState.Initializing -> BasicMessage("SDK Initializing")
                    InitState.SdkInitialized -> {
                        // 3. Create a map view
                        viewProvider().also { mapView ->
                            (mapView as ViewGroup).layoutParams =
                                ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                            mapViewRef.value = mapView
                            initState = InitState.MapViewCreated
                        }
                        BasicMessage("Loading.")
                    }

                    InitState.MapLoaded,
                    InitState.MapViewCreated,
                    InitState.MapCreating,
                    InitState.MapCreated,
                    -> {
                        mapViewRef.value?.also {
                            AndroidView(factory = { _ -> it })
                        }
                    }

                    else -> throw UnimplementedInitStateException()
                }
            }.map { it.measure(constraints) }

        val width = mapPlaceables.maxOfOrNull { it.width } ?: constraints.minWidth
        val height = mapPlaceables.maxOfOrNull { it.height } ?: constraints.minHeight
        val mapSize = IntSize(width, height)

        // 2) Overlay フェーズ：Map のサイズが確定し、かつ controller などが揃っているときだけ合成
        val canOverlay =
            initState >= InitState.MapCreating

        val overlayPlaceables =
            if (canOverlay) {
                subcompose("slotid") {
                    @Suppress("UNUSED_VARIABLE") // KtLint: backing property rule workaround
                    val localController = controllerRef.value ?: return@subcompose
                    val tileActivityOf =
                        remember(localController) {
                            { kind: OverlayKind ->
                                (localController as? BaseMapViewController)?.overlayTileActivity(kind).orEmpty()
                            }
                        }

                    // 子コンポーネントを収集する
                    // **ここで初めて CompositionLocalProvider を差し込む**
                    CompositionLocalProvider(
                        LocalMapOverlayRegistry provides registry,
                        LocalMapServiceRegistry provides state.serviceRegistry,
                        LocalMapViewController provides localController,
                        LocalOverlayTileActivity provides tileActivityOf,
                        LocalMarkerCollector provides scope.markerCollector,
                        LocalInfoBubbleCollector provides scope.bubbleFlow,
                        LocalCircleCollector provides scope.circleCollector,
                        LocalPolylineCollector provides scope.polylineCollector,
                        LocalPolygonCollector provides scope.polygonCollector,
                        LocalGroundImageCollector provides scope.groundImageCollector,
                        LocalRasterLayerCollector provides scope.rasterLayerCollector,
                    ) {
                        // 子（Marker など）の収集＆描画
                        with(scope) { content?.invoke(this) }
                    }

                    // マーカーアニメーションレイヤー：マーカー画像をスクリーン座標で
                    // アニメーションさせる（3D/回転/グローブ表示でも画面上部から落ちる）。
                    // InfoBubble より下に重ねる。
                    if (markerAnimations.isNotEmpty()) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .clipToBounds(),
                        ) {
                            MarkerAnimationOverlayLayer(
                                entries = markerAnimations.values,
                                resolveScreenOffset = { position ->
                                    // 同期投影を持たないプロバイダではアニメーションを出せない。
                                    if (ScreenProjectionRequirement.check(
                                            registry = state.serviceRegistry,
                                            provider = state::class.java.simpleName,
                                            feature = "marker animation overlay",
                                        )
                                    ) {
                                        holderRef.value?.toScreenOffset(position)
                                    } else {
                                        null
                                    }
                                },
                                onFinished = { entry ->
                                    scope.markerAnimationFlow.update { it - entry.id }
                                    entry.onFinished()
                                },
                            )
                        }
                    }

                    val mapDesignRules =
                        (state.mapDesignType as? MapDesignTypeInterface<*>)
                            ?.attributionRules
                            .orEmpty()
                    val attributions =
                        resolveMapAttributions(
                            designRules = mapDesignRules,
                            rasterLayers = rasterLayers.values,
                            camera = cameraState.value ?: state.cameraPosition,
                        )
                    if (attributions.isNotEmpty()) {
                        MapAttributionOverlay(attributions)
                    }

                    // InfoBubble など、Map の座標→スクリーン座標変換が必要なもの
                    // を mapSize 確定後に描画
                    if (bubbles.isNotEmpty() && cameraState.value != null) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .clipToBounds(),
                        ) {
                            // 同期投影を持たないプロバイダでは InfoBubble が出せない。
                            // null からは「画面外」と区別できないので、宣言を見て
                            // 1 回だけ理由を報告する。
                            val canProject =
                                ScreenProjectionRequirement.check(
                                    registry = state.serviceRegistry,
                                    provider = state::class.java.simpleName,
                                    feature = "InfoBubble",
                                )
                            bubbles.forEach { mapEntry ->
                                val entry = mapEntry.value
                                val position = entry.positionProvider()
                                val posOffset = if (canProject) holderRef.value?.toScreenOffset(position) else null
                                if (posOffset != null) {
                                    // Keep a stable key per entry id; avoid using Flow as a key.
                                    key(entry.id) {
                                        val icon = entry.icon
                                        val resolvedIconSize: Size
                                        val iconOffset: Offset
                                        val infoAnchorOffset: Offset
                                        if (icon != null) {
                                            val px =
                                                ResourceProvider.dpToPx(icon.iconSize.value) * icon.scale
                                            // anchor / infoAnchor はアイコンの実寸に対する割合（既定アイコンは
                                            // ラベルの分だけピン本体より広いことがある）。
                                            val extent = MarkerIconExtent.ratio(icon)
                                            resolvedIconSize =
                                                Size(px.toFloat() * extent.width, px.toFloat() * extent.height)
                                            iconOffset = icon.anchor
                                            infoAnchorOffset = icon.infoAnchor
                                        } else {
                                            // No icon: collapse icon-size terms so the tail points
                                            // exactly to posOffset (the tapped / anchor GeoPoint).
                                            resolvedIconSize = Size.Zero
                                            iconOffset = Offset(0.5f, 0.5f)
                                            infoAnchorOffset = Offset(0.5f, 0.5f)
                                        }
                                        InfoBubbleOverlay(
                                            positionOffset = posOffset,
                                            tailOffset = entry.tailOffset,
                                            content = entry.composableContent,
                                            iconSize = resolvedIconSize,
                                            iconOffset = iconOffset,
                                            infoAnchorOffset = infoAnchorOffset,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }.map {
                    // Map と同サイズで測定（全面オーバーレイ）
                    it.measure(Constraints.fixed(mapSize.width, mapSize.height))
                }
            } else {
                emptyList()
            }

        layout(mapSize.width, mapSize.height) {
            mapPlaceables.forEach { it.place(0, 0) }
            overlayPlaceables.forEach { it.place(0, 0) }
        }
    }

    // 1. Start initialization
    // Use a stable key so changing initState inside doesn't cancel this effect
    LaunchedEffect(Unit) {
        if (initState != InitState.NotStarted) return@LaunchedEffect
        initState = InitState.Initializing
        try {
            val success = sdkInitialize()
            initState = if (success) InitState.SdkInitialized else InitState.Failed
        } catch (_: CancellationException) {
            // Composition left; don't mark as failure or log error
            return@LaunchedEffect
        } catch (e: Exception) {
            initState = InitState.Failed
            Log.e("MapConductor", "Failed to initialize the Map view", e)
        }
    }

    // 4. Create a map instance, then returns as a holder
    LaunchedEffect(initState) {
        if (initState != InitState.MapViewCreated) return@LaunchedEffect
        mapViewRef.value?.let { mapView ->
            val holder = holderProvider(mapView)
            holderRef.value = holder
            // The provider attaches the controller to the state it was composed
            // with now, which need not be the one this effect first saw: an app
            // can hand the same MapViewBase another state (the example does, for
            // a frame, between ArcGIS 3D and 2D).
            controllerStateRef.value = state
            controllerRef.value = controllerProvider(holder)
            initState = InitState.MapCreating
        }
    }
    // Gesture flags are pushed from one place for every provider: re-run whenever
    // the app flips a flag, and once more when the controller first appears.
    LaunchedEffect(state.uiSettings, initState) {
        controllerRef.value?.applyUISettings(state.uiSettings)
    }
    // The camera restriction the same way. Applying it only when the controller
    // was created left it in force after the app turned it off.
    LaunchedEffect(cameraRestriction, initState) {
        controllerRef.value?.setCameraRestriction(cameraRestriction)
    }
    val currentOnDestroyMapView by rememberUpdatedState(onDestroyMapView)
    val currentState by rememberUpdatedState(state)
    DisposableEffect(Unit) {
        onDispose {
            // Overlays first, while the map they live on is still alive.
            controllerRef.value?.let { controller ->
                controller.destroy()
                // The state outlives the map (apps keep it, e.g. one per provider
                // while switching); without this it holds the destroyed controller
                // and with it every overlay of the old map. Each state lets go only
                // if this controller is the one attached to it.
                setOf(controllerStateRef.value, currentState, state).forEach {
                    (it as? MapViewState<*>)?.detachController(controller)
                }
            }
            controllerStateRef.value = null
            controllerRef.value = null
            holderRef.value = null
            val mapView = mapViewRef.value ?: return@onDispose
            mapViewRef.value = null
            destroyMapView(
                mapView = mapView,
                provider = state::class.java.simpleName,
                onDestroyMapView = currentOnDestroyMapView,
            )
        }
    }
    customDisposableEffect?.invoke(initState, holderRef)
}

private fun <ActualMapView : View> destroyMapView(
    mapView: ActualMapView,
    provider: String,
    onDestroyMapView: ((ActualMapView) -> Unit)?,
) {
    if (onDestroyMapView == null) {
        // Not passing it compiles and the map still draws; only the memory goes.
        Log.w(
            "MapConductor",
            "$provider does not release its map view (MapViewBase onDestroyMapView is null); " +
                "the old map view and its controller stay in memory",
        )
        return
    }
    // Detach before destroying, so the view's surface goes away while the SDK
    // renderer is still there to handle it.
    (mapView.parent as? ViewGroup)?.removeView(mapView)
    try {
        onDestroyMapView(mapView)
    } catch (e: Exception) {
        Log.w("MapConductor", "$provider: releasing the map view failed", e)
    }
}

@Composable
private fun BasicMessage(text: String) {
    Box(
        modifier =
            Modifier
                .background(Color.LightGray)
                .fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            modifier = Modifier.fillMaxWidth(),
            style = TextStyle.Default.merge(fontSize = 13.sp, textAlign = TextAlign.Center),
        )
    }
}

private fun cameraInvalidationKey(camera: MapCameraPosition?): Long {
    if (camera == null) return 0L
    val latE5 = (camera.position.latitude * 1e5).toInt()
    val lonE5 = (camera.position.longitude * 1e5).toInt()
    val zoom100 = (camera.zoom * 100).toInt() // 小数2桁まで
    val bearing10 = (camera.bearing * 10).toInt() // 小数1桁まで
    // 適当なハッシュ化
    return (((latE5 * 31 + lonE5) * 31 + zoom100) * 31 + bearing10).toLong()
}
