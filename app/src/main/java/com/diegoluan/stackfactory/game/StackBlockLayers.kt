package com.diegoluan.stackfactory.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

// A paleta segue o ícone do StackFactory (de baixo para cima).
// Apenas o desenho dos blocos utiliza estas cores; nenhuma regra do jogo depende delas.
internal val neonTowerColors = listOf(
    Color(0xFF22F5A1), // Verde neon
    Color(0xFF1DDCFF), // Ciano / azul
    Color(0xFFFFC12B), // Dourado / laranja
    Color(0xFFFF44D4)  // Magenta
)

/**
 * Renderizador de blocos com aparência de vidro/neon, sem alterar a hitbox.
 * Usa a mesma posição e largura calculadas pela mecânica já existente.
 * O brilho, os relevos e o topo pseudo-3D são desenhados DENTRO do retângulo.
 */
internal fun DrawScope.drawNeonStackBlock(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    accent: Color,
    isMoving: Boolean
) {
    if (width <= 0f || height <= 0f) return

    val topLeft = Offset(x, y)
    val bounds = Size(width, height)

    // Blocos extremamente finos não devem perder visibilidade por causa do chanfro.
    if (width < 4.dp.toPx()) {
        drawRect(color = accent, topLeft = topLeft, size = bounds)
        return
    }

    val radius = minOf(10.dp.toPx(), width * 0.18f, height * 0.22f)
    val corner = CornerRadius(radius, radius)
    val stroke = minOf(2.5.dp.toPx(), width * 0.13f, height * 0.12f)
    val glow = minOf(5.dp.toPx(), width * 0.18f, height * 0.18f)
    val bevel = minOf(9.dp.toPx(), width * 0.10f, height * 0.16f)
    val topFaceHeight = minOf(height * 0.30f, 14.dp.toPx())

    // Camada principal: corpo escuro com reflexo da cor neon.
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                accent.copy(alpha = if (isMoving) 0.94f else 0.84f),
                Color(0xFF12243D),
                accent.copy(alpha = 0.62f)
            ),
            start = Offset(x, y),
            end = Offset(x + width, y + height)
        ),
        topLeft = topLeft,
        size = bounds,
        cornerRadius = corner
    )

    // Volume e profundidade: área frontal inferior com leve sombra.
    val frontTop = y + topFaceHeight
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF071022).copy(alpha = 0.10f), Color(0xFF071022).copy(alpha = 0.52f)),
            startY = frontTop,
            endY = y + height
        ),
        topLeft = Offset(x + bevel, frontTop),
        size = Size((width - 2f * bevel).coerceAtLeast(0f), (height - topFaceHeight - bevel).coerceAtLeast(0f))
    )

    // Faceta superior semelhante aos quatro blocos da arte do aplicativo.
    val topFacet = Path().apply {
        moveTo(x + bevel, y + bevel)
        lineTo(x + width - bevel, y + bevel)
        lineTo(x + width - bevel * 0.7f, y + topFaceHeight)
        lineTo(x + bevel * 0.7f, y + topFaceHeight)
        close()
    }
    drawPath(
        path = topFacet,
        brush = Brush.verticalGradient(
            colors = listOf(accent.copy(alpha = 0.76f), accent.copy(alpha = 0.16f)),
            startY = y,
            endY = y + topFaceHeight
        )
    )

    // Faceta lateral que dá leitura de bloco tridimensional.
    if (width > 18.dp.toPx()) {
        val sideWidth = minOf(10.dp.toPx(), width * 0.15f)
        val sideFace = Path().apply {
            moveTo(x + width - sideWidth, y + topFaceHeight)
            lineTo(x + width - bevel * 0.5f, y + bevel)
            lineTo(x + width - bevel * 0.5f, y + height - bevel)
            lineTo(x + width - sideWidth, y + height - bevel)
            close()
        }
        drawPath(sideFace, color = Color(0xFF061125).copy(alpha = 0.33f))
    }

    // Mantém o contorno inteiro DENTRO da hitbox: nas bordas do Canvas,
    // nenhum lado perde metade do neon por recorte visual.
    val glowCornerRadius = (radius - glow / 2f).coerceAtLeast(0f)
    val strokeCornerRadius = (radius - stroke / 2f).coerceAtLeast(0f)
    drawRoundRect(
        color = accent.copy(alpha = if (isMoving) 0.32f else 0.21f),
        topLeft = Offset(x + glow / 2f, y + glow / 2f),
        size = Size((width - glow).coerceAtLeast(0f), (height - glow).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(glowCornerRadius, glowCornerRadius),
        style = Stroke(width = glow)
    )
    drawRoundRect(
        color = accent.copy(alpha = if (isMoving) 1f else 0.93f),
        topLeft = Offset(x + stroke / 2f, y + stroke / 2f),
        size = Size((width - stroke).coerceAtLeast(0f), (height - stroke).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(strokeCornerRadius, strokeCornerRadius),
        style = Stroke(width = stroke)
    )

    // Friso luminoso no topo e detalhe de luz no canto, sem ampliar a geometria.
    if (width > 22.dp.toPx()) {
        drawLine(
            color = Color.White.copy(alpha = if (isMoving) 0.90f else 0.64f),
            start = Offset(x + bevel * 1.6f, y + bevel),
            end = Offset(x + width - bevel * 1.6f, y + bevel),
            strokeWidth = minOf(1.4.dp.toPx(), stroke)
        )
    }
}

internal data class TowerBlock(val x: Float, val width: Float)

/**
 * Separate display lists for the stationary tower and the moving block.
 * Horizontal position is observed only by the layer transform, not composition
 * or the draw lambda. Geometry, color, order, and the parent clip are unchanged.
 * No forced offscreen buffers; Compose/Android manages layer lifetime.
 */
@Composable
internal fun StackBlockLayers(
    towerBlocks: List<TowerBlock>,
    cameraOffset: Float,
    blockHeightPx: Float,
    movingBlockWidth: Float,
    movingBlockX: () -> Float,
    preferredMovingBlockY: Dp,
    movingBlockTowerGap: Dp,
    movingBlockTopMargin: Dp,
    onWidthChanged: (Float) -> Unit,
    cached: Boolean = false,
    quality: SapeQuality = SapeQuality.FULL,
    compact: Boolean = false,
    stableStyle: Boolean = false
) {
    val context = LocalContext.current
    val preloaded = remember(context) { SpritePreloader.enabled(context) } && !cached
    if (cached) {
        CachedStackBlockLayers(towerBlocks, cameraOffset, blockHeightPx, movingBlockWidth,
            movingBlockX, preferredMovingBlockY, movingBlockTowerGap, movingBlockTopMargin,
            onWidthChanged, quality, compact, stableStyle)
        return
    }
    Canvas(
        modifier = Modifier.fillMaxSize()
            .onSizeChanged { onWidthChanged(it.width.toFloat()) }
            .graphicsLayer()
    ) {
        val centerX = size.width / 2f
        // Binary-search the visible interval; retain the exact old boundary checks.
        for (index in visibleTowerIndices(towerBlocks.size, size.height, blockHeightPx, cameraOffset)) {
            val block = towerBlocks[index]
            val y = size.height - blockHeightPx - (index * blockHeightPx) + cameraOffset
            if (y + blockHeightPx < 0f || y > size.height) continue
            val x = centerX + block.x
            drawPreloadedOrVector(
                enabled = preloaded,
                x = x - block.width / 2f,
                y = y,
                width = block.width,
                height = blockHeightPx,
                accent = neonTowerColors[index % neonTowerColors.size],
                isMoving = false
            )
        }
    }

    // Translation preserves the original local gradient and facet geometry.
    // The rounded parent clip still clips both layers at the game boundaries.
    Canvas(
        modifier = Modifier.fillMaxSize()
            .graphicsLayer { translationX = movingBlockX() }
    ) {
        val towerTopY = size.height - towerBlocks.size * blockHeightPx + cameraOffset
        val movingBlockY = min(
            preferredMovingBlockY.toPx(),
            towerTopY - blockHeightPx - movingBlockTowerGap.toPx()
        ).coerceAtLeast(movingBlockTopMargin.toPx())
        drawPreloadedOrVector(
                enabled = preloaded,
            x = 0f,
            y = movingBlockY,
            width = movingBlockWidth,
            height = blockHeightPx,
            accent = neonTowerColors[towerBlocks.size % neonTowerColors.size],
            isMoving = true
        )
    }
}
