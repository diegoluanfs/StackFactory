package com.diegoluan.stackfactory.game

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.ceil
import androidx.compose.ui.unit.Dp
import kotlin.math.min

/** Immutable drawing resources created at cache invalidation, never on horizontal movement. */
private class CachedNeonBlock(
    private val width: Float, private val height: Float, density: Float,
    private val accent: Color, private val moving: Boolean, private val quality: SapeQuality,
    private val stableStyle: Boolean
) {
    private fun dp(v: Float) = v * densityValue
    private val densityValue = density
    private val radius = minOf(dp(10f), width * .18f, height * .22f)
    private val stroke = minOf(dp(2.5f), width * .13f, height * .12f)
    private val glow = minOf(dp(5f), width * .18f, height * .18f)
    private val bevel = minOf(dp(9f), width * .10f, height * .16f)
    private val faceHeight = minOf(height * .30f, dp(14f))
    private val valid = width > 0f && height > 0f
    private val narrow = width < dp(4f)
    private val bounds = Size(width.coerceAtLeast(0f),height.coerceAtLeast(0f))
    private val corner = CornerRadius(radius.coerceAtLeast(0f))
    // Opaque metallic enamel: a single cached shader encodes bevel, face and lower edge.
    // The same finish is used at every production quality tier; no blur or alpha layer.
    private val metal = if (stableStyle && valid && !narrow) Brush.verticalGradient(
        0f to lerp(accent, Color.White, .60f),
        .14f to lerp(accent, Color.White, .27f),
        .20f to accent,
        .76f to lerp(accent, Color(0xFF10233C), .28f),
        1f to lerp(accent, Color(0xFF10233C), .62f),
        startY = 0f, endY = height
    ) else null
    private val metalBorder = lerp(accent, Color.White, if (moving) .44f else .18f)
    private val metalStroke = Stroke(width = minOf(dp(1.25f), width * .10f, height * .08f).coerceAtLeast(0f))
    private val body = if (!stableStyle && valid && !narrow && quality != SapeQuality.ESSENTIAL) Brush.linearGradient(
        colors = listOf(accent.copy(alpha=if (moving) .94f else .84f),Color(0xFF12243D),accent.copy(alpha=.62f)),
        start=Offset.Zero,end=Offset(width,height)) else null
    private val shadow = if (!stableStyle && valid && !narrow && quality == SapeQuality.FULL) Brush.verticalGradient(
        colors=listOf(Color(0xFF071022).copy(alpha=.10f),Color(0xFF071022).copy(alpha=.52f)),startY=faceHeight,endY=height) else null
    private val topBrush = if (!stableStyle && valid && !narrow && quality != SapeQuality.ESSENTIAL) Brush.verticalGradient(
        colors=listOf(accent.copy(alpha=.76f),accent.copy(alpha=.16f)),startY=0f,endY=faceHeight) else null
    private val topPath = if (topBrush != null) Path().apply {
        moveTo(bevel,bevel); lineTo(width-bevel,bevel);lineTo(width-bevel*.7f,faceHeight);lineTo(bevel*.7f,faceHeight);close()
    } else null
    private val sidePath = if (!stableStyle && valid && !narrow && quality == SapeQuality.FULL && width > dp(18f)) Path().apply {
        val sw = minOf(dp(10f),width*.15f)
        moveTo(width-sw,faceHeight);lineTo(width-bevel*.5f,bevel);lineTo(width-bevel*.5f,height-bevel);lineTo(width-sw,height-bevel);close()
    } else null
    private val glowStroke = Stroke(width=glow.coerceAtLeast(0f))
    private val borderStroke = Stroke(width=stroke.coerceAtLeast(0f))
    fun draw(scope: DrawScope, x: Float, y: Float) = with(scope) {
        if (!valid) return@with
        translate(left=x,top=y) {
            if (narrow) {
                drawRect(color=accent,topLeft=Offset.Zero,size=bounds)
            } else if (metal != null) {
                drawRoundRect(brush = metal, topLeft = Offset.Zero, size = bounds, cornerRadius = corner)
                val w = metalStroke.width
                drawRoundRect(color = metalBorder, topLeft = Offset(w / 2f, w / 2f),
                    size = Size(width - w, height - w),
                    cornerRadius = CornerRadius((radius - w / 2f).coerceAtLeast(0f)), style = metalStroke)
            } else if (quality == SapeQuality.ESSENTIAL) {
                // Opaque fill and one highlight: no gradient, path, glow or alpha layer.
                drawRoundRect(color=accent, topLeft=Offset.Zero,size=bounds,cornerRadius=corner)
                if (width > dp(22f)) drawLine(color=Color(0xFF152438),
                    start=Offset(bevel, height * .75f), end=Offset(width-bevel,height * .75f),
                    strokeWidth=minOf(dp(1.4f),stroke))
            } else {
                if (body != null) drawRoundRect(brush=body,topLeft=Offset.Zero,size=bounds,cornerRadius=corner)
                else drawRoundRect(color=Color(0xFF12243D),topLeft=Offset.Zero,size=bounds,cornerRadius=corner)
                if (shadow != null) drawRect(brush=shadow,topLeft=Offset(bevel,faceHeight),
                    size=Size((width-2f*bevel).coerceAtLeast(0f),(height-faceHeight-bevel).coerceAtLeast(0f)))
                if (topPath != null && topBrush != null) drawPath(topPath,brush=topBrush)
                if (sidePath != null) drawPath(sidePath,color=Color(0xFF061125).copy(alpha=.33f))
                if (quality == SapeQuality.FULL) drawRoundRect(color=accent.copy(alpha=if(moving) .32f else .21f),
                    topLeft=Offset(glow/2f,glow/2f),size=Size((width-glow).coerceAtLeast(0f),(height-glow).coerceAtLeast(0f)),
                    cornerRadius=CornerRadius((radius-glow/2f).coerceAtLeast(0f)),style=glowStroke)
                drawRoundRect(color=accent.copy(alpha=if(moving) 1f else .93f),
                    topLeft=Offset(stroke/2f,stroke/2f),size=Size((width-stroke).coerceAtLeast(0f),(height-stroke).coerceAtLeast(0f)),
                    cornerRadius=CornerRadius((radius-stroke/2f).coerceAtLeast(0f)),style=borderStroke)
                if (quality == SapeQuality.FULL && width > dp(22f)) drawLine(color=Color.White.copy(alpha=if(moving) .90f else .64f),
                    start=Offset(bevel*1.6f,bevel),end=Offset(width-bevel*1.6f,bevel),strokeWidth=minOf(dp(1.4f),stroke))
            }
        }
    }
}
private data class CachedTowerEntry(val x: Float,val y: Float,val block: CachedNeonBlock)

@Composable
internal fun CachedStackBlockLayers(
    towerBlocks: List<TowerBlock>, cameraOffset: Float, blockHeightPx: Float,
    movingBlockWidth: Float, movingBlockX: () -> Float, preferredMovingBlockY: Dp,
    movingBlockTowerGap: Dp, movingBlockTopMargin: Dp, onWidthChanged: (Float) -> Unit,
    quality: SapeQuality, compact: Boolean = false, stableStyle: Boolean = false
) {
    Spacer(Modifier.fillMaxSize().onSizeChanged { onWidthChanged(it.width.toFloat()) }.graphicsLayer()
        .drawWithCache {
            val center = size.width/2f
            val entries = ArrayList<CachedTowerEntry>()
            for (index in visibleTowerIndices(towerBlocks.size,size.height,blockHeightPx,cameraOffset)) {
                val b=towerBlocks[index]
                val y=size.height-blockHeightPx-index*blockHeightPx+cameraOffset
                if (y+blockHeightPx<0f || y>size.height) continue
                entries.add(CachedTowerEntry(center+b.x-b.width/2f,y,
                    CachedNeonBlock(b.width,blockHeightPx,density,neonTowerColors[index%neonTowerColors.size],false,quality,stableStyle)))
            }
            onDrawBehind { for (entry in entries) entry.block.draw(this,entry.x,entry.y) }
        })
    if (compact) {
        // A layer the size of the moving block, not a translated full-screen render node.
        // Parent keeps its original board dimensions; only the child layer moves.
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                Spacer(Modifier.drawWithCache {
                    val block = CachedNeonBlock(movingBlockWidth, blockHeightPx, density,
                        neonTowerColors[towerBlocks.size % neonTowerColors.size], true, quality, stableStyle)
                    onDrawBehind { block.draw(this, 0f, 0f) }
                })
            }
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val child = measurables.single().measure(Constraints.fixed(
                ceil(movingBlockWidth.coerceAtLeast(0f)).toInt(),
                ceil(blockHeightPx.coerceAtLeast(0f)).toInt()))
            val y = min(preferredMovingBlockY.toPx(), height - towerBlocks.size * blockHeightPx +
                cameraOffset - blockHeightPx - movingBlockTowerGap.toPx())
                .coerceAtLeast(movingBlockTopMargin.toPx())
            layout(width, height) {
                child.placeWithLayer(0, 0) { translationX = movingBlockX(); translationY = y }
            }
        }
        return
    }
    Spacer(Modifier.fillMaxSize().graphicsLayer { translationX=movingBlockX() }
        .drawWithCache {
            val towerTopY=size.height-towerBlocks.size*blockHeightPx+cameraOffset
            val y=min(preferredMovingBlockY.toPx(),towerTopY-blockHeightPx-movingBlockTowerGap.toPx())
                .coerceAtLeast(movingBlockTopMargin.toPx())
            val block=CachedNeonBlock(movingBlockWidth,blockHeightPx,density,
                neonTowerColors[towerBlocks.size%neonTowerColors.size],true,quality,stableStyle)
            onDrawBehind { block.draw(this,0f,y) }
        })
}
