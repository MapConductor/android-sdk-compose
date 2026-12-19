package com.mapconductor.core.info

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

@Composable
internal fun InfoBubbleOverlay(
    positionOffset: Offset, // マーカーのposition
    iconSize: Size, // アイコンのサイズ
    iconOffset: Offset, // アイコンと地図が接続するポイント (0.0 - 1.0)
    infoAnchorOffset: Offset, // アイコンと吹き出しが接続するポイント
    tailOffset: Offset, // 吹き出し側で、アイコンと接続するポイント (0.0 - 1.0)
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var infoWndSize by remember { mutableStateOf(IntSize.Zero) }

    val offset =
        infoBubbleOffset(
            position = positionOffset,
            iconSize = iconSize,
            iconAnchor = iconOffset,
            infoAnchor = infoAnchorOffset,
            tailOffset = tailOffset,
            bubbleSize = Size(infoWndSize.width.toFloat(), infoWndSize.height.toFloat()),
        )

    // 大きさを測るまでは出さない。測る前は幅・高さ 0 で位置を計算するので、
    // 一度ずれた位置に描かれてから本来の位置へ動いて見える。alpha 0 でも
    // レイアウトはされるので、測ること自体はできる。
    val measured = infoWndSize != IntSize.Zero

    Box(
        modifier =
            modifier
                .onGloballyPositioned {
                    infoWndSize = it.size
                }.offset {
                    IntOffset(offset.x.toInt(), offset.y.toInt())
                }.graphicsLayer {
                    alpha = if (measured) 1f else 0f
                },
    ) {
        content()
    }
}
