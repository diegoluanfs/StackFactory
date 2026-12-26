package com.diegoluan.stackfactory.game

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.isActive
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegoluan.stackfactory.R
import com.diegoluan.stackfactory.daily.DailyMissionManager
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min
import com.diegoluan.stackfactory.game.skills.SkillCard
import com.diegoluan.stackfactory.game.skills.SkillDeck
import com.diegoluan.stackfactory.game.skills.SkillType

/**
 * Cenários progressivos — apenas visuais.
 * A pontuação continua sendo calculada exclusivamente pela mecânica do jogo.
 * Cada encaixe bem-sucedido vale um ponto e um novo bloco na torre.
 */
private enum class BackdropStage {
    DEFAULT,
    BRONZE,
    SILVER,
    GOLD;

    companion object {
        fun fromScore(score: Int): BackdropStage = when {
            score >= 100 -> GOLD
            score >= 75 -> SILVER
            score >= 40 -> BRONZE
            else -> DEFAULT
        }
    }
}

private data class BackdropPalette(
    val top: Color,
    val middle: Color,
    val bottom: Color,
    val glow: Color
)

/** Paletas escuras para preservar a leitura do HUD branco sobre o cenário. */
private fun backdropPalette(stage: BackdropStage): BackdropPalette = when (stage) {
    BackdropStage.DEFAULT -> BackdropPalette(
        Color.Transparent,
        Color.Transparent,
        Color.Transparent,
        Color.Transparent
    )
    BackdropStage.BRONZE -> BackdropPalette(
        Color(0xFFA35B30).copy(alpha = 0.71f),
        Color(0xFF5A331F).copy(alpha = 0.63f),
        Color(0xFF2D1D19).copy(alpha = 0.83f),
        Color(0xFFF7A65B).copy(alpha = 0.33f)
    )
    BackdropStage.SILVER -> BackdropPalette(
        Color(0xFF9BB6CE).copy(alpha = 0.57f),
        Color(0xFF58738E).copy(alpha = 0.64f),
        Color(0xFF1C2F46).copy(alpha = 0.83f),
        Color(0xFFD9EBFF).copy(alpha = 0.29f)
    )
    BackdropStage.GOLD -> BackdropPalette(
        Color(0xFFE3A83D).copy(alpha = 0.72f),
        Color(0xFF997022).copy(alpha = 0.69f),
        Color(0xFF392609).copy(alpha = 0.87f),
        Color(0xFFFFE18A).copy(alpha = 0.38f)
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GameScreen(
    onMissionUpdated: () -> Unit = {},
    onBackToMenu: () -> Unit,
    onGameFinished: (Int) -> Unit = {},
    onScoreChanged: (Int) -> Unit = {},
    onProceedAfterGameOver: (() -> Unit) -> Unit = { proceed -> proceed() },
    onRewardedRecovery: (onEarned: () -> Unit) -> Unit = {},
    onBlockPlaced: () -> Unit = {},
    onGameRestarted: () -> Unit = {},
    onSkillSelected: (String) -> Unit = {}
) {

    val context = LocalContext.current
    val density = LocalDensity.current
    val sapeMode = remember(context) { SapeMode.read(context) }
    // Dedicated board is the normal production path. Debug reference keeps exact 9.4.2 rendering.
    val boardExchange = remember { RenderExchange() }
    var dedicatedFailed by remember { mutableStateOf(false) }
    val dedicated = (sapeMode == SapeMode.PRODUCTION || sapeMode == SapeMode.REFERENCE95) && !dedicatedFailed
    val missionManager = remember(context, sapeMode) {
        DailyMissionManager(context, skipRedundantWrites = sapeMode.synchronized)
    }
    val foreground = if (sapeMode.monitorsFrames) rememberSapeForeground(context) else true
    var movementEpoch by remember { mutableIntStateOf(0) }
    var sapeQuality by remember(context, sapeMode) {
        mutableStateOf(if (sapeMode.productionGraphics) initialPerformanceQuality(context) else SapeQuality.FULL)
    }
    // A largura real do Canvas é a referência única para as bordas e colisões.
    // O cálculo por padding serve apenas até a primeira medição do layout.
    var measuredCanvasWidthPx by remember { mutableFloatStateOf(0f) }

    /*
     * =========================================================
     * CONFIGURAÇÕES
     * =========================================================
     */

    val blockWidthDp = 180.dp
    val blockHeightDp = 50.dp

    // Posição intermediária: mais baixa que a versão anterior (150.dp),
    // porém ainda acima da posição original (350.dp).
    // Em telas compactas, mantém distância da torre quando há espaço.
    val preferredMovingBlockYDp = 250.dp
    val movingBlockTowerGapDp = 24.dp
    val movingBlockTopMarginDp = 12.dp

    val cameraStartBlock = 5
    val cameraStepDp = 50.dp

    /*
     * =========================================================
     * PREFERÊNCIAS
     * =========================================================
     */

    val preferences = remember {
        context.getSharedPreferences(
            "stack_factory",
            Context.MODE_PRIVATE
        )
    }

    var highScore by remember {
        mutableIntStateOf(
            preferences.getInt(
                "high_score",
                0
            )
        )
    }

    /*
     * =========================================================
     * ESTADO DO JOGO
     * =========================================================
     */

    var score by remember {
        mutableIntStateOf(0)
    }

    // Velocidade inicial reduzida para permitir escolhas de cartas e progressão.
    // A cada ponto, aumenta 0,06 dp/frame até o máximo de 5,8 dp/frame.
    val movementSpeedDp = (2.2f + score.coerceAtMost(60) * 0.06f).dp

    var gameOver by remember {
        mutableStateOf(false)
    }

    // O fim temporário com opção de anúncio premiado NÃO conclui uma partida.
    // A contagem ocorre somente na transição definitiva para menu/reinício.
    val gameSessionCompletion = remember { GameSessionCompletion() }
    var exitPending by remember { mutableStateOf(false) }
    var exitConfirmation by remember { mutableStateOf(ExitConfirmation.CLOSED) }

    var isPaused by remember {
        mutableStateOf(false)
    }

    // Progressão e poderes: sempre zerados quando uma nova partida começa.
    var lives by remember { mutableIntStateOf(3) }
    var shield by remember { mutableIntStateOf(0) }
    var xp by remember { mutableIntStateOf(0) }
    var level by remember { mutableIntStateOf(1) }
    var xpBonus by remember { mutableIntStateOf(0) }
    var slowBlocks by remember { mutableIntStateOf(0) }
    var widthRecoveryCharges by remember { mutableIntStateOf(0) }
    var rewardedContinueUsed by remember { mutableStateOf(false) }
    var pickingSkill by remember { mutableStateOf(false) }
    var cardChoices by remember { mutableStateOf<List<SkillCard>>(emptyList()) }
    val xpGoal = 80 + (level - 1) * 35
    // Window FrameMetrics no longer measures the moving surface. Retain only on Compose reference/fallback.
    if (!dedicated) SapeMonitor(context, sapeMode, !gameOver && !isPaused && !pickingSkill && !exitPending && foreground) {
        sapeQuality = it
    }

    /*
     * =========================================================
     * BLOCO MÓVEL
     * =========================================================
     *
     * movingBlockX:
     *
     * posição do lado esquerdo do bloco
     * dentro da área de jogo.
     *
     * 0 = borda esquerda.
     */
    var movingBlockX by remember {
        mutableFloatStateOf(0f)
    }

    /*
     * Largura atual do bloco móvel.
     *
     * Começa com 180dp.
     *
     * Depois de cada encaixe:
     *
     * 180 -> 150 -> 120 -> 90...
     */
    var movingBlockWidth by remember {
        mutableFloatStateOf(
            with(density) {
                blockWidthDp.toPx()
            }
        )
    }

    /*
     * Direção:
     *
     * 1  = direita
     * -1 = esquerda
     */
    var movingDirection by remember {
        mutableFloatStateOf(1f)
    }

    /*
     * =========================================================
     * TORRE
     * =========================================================
     *
     * x = posição relativa ao centro da área.
     */
    var towerBlocks by remember {
        mutableStateOf(
            listOf(
                TowerBlock(
                    x = 0f,
                    width = with(density) {
                        blockWidthDp.toPx()
                    }
                )
            )
        )
    }

    /*
     * =========================================================
     * CÂMERA
     * =========================================================
     */

    var cameraOffset by remember {
        mutableFloatStateOf(0f)
    }

    /*
     * =========================================================
     * CORES
     * =========================================================
     */

    val primaryColor =
        Color(0xFF2563EB)

    val textPrimary =
        Color(0xFF0F172A)

    val textSecondary =
        Color(0xFF64748B)

    fun fallbackRenderer() {
        if (!dedicated) return
        boardExchange.lastPosition(movementEpoch)?.let { pose ->
            movingBlockX = pose.x; movingDirection = pose.direction
        }
        movementEpoch++
        dedicatedFailed = true
        android.util.Log.w("SF_ENGINE", "FALLBACK Compose renderer")
    }

    // Watchdog is suspended outside gameplay. An unavailable surface cannot trap the player.
    LaunchedEffect(dedicated, foreground, gameOver, isPaused, pickingSkill, exitPending) {
        if (dedicated && foreground && !gameOver && !isPaused && !pickingSkill && !exitPending) {
            var missingSince = System.nanoTime()
            var seenEpoch = movementEpoch
            while (isActive) {
                delay(500)
                val now = System.nanoTime()
                if (seenEpoch != movementEpoch || boardExchange.lastPosition(movementEpoch) != null) {
                    missingSince = now; seenEpoch = movementEpoch
                }
                if (boardExchange.stalled(now, 4_000_000_000L) || now - missingSince > 4_000_000_000L) {
                    fallbackRenderer(); break
                }
            }
        }
    }

    /*
     * =========================================================
     * REINICIAR JOGO
     * =========================================================
     */

    fun restartGame(
        gameWidthPx: Float
    ) {

        if (sapeMode.synchronized) movementEpoch++
        score = 0
        lives = 3
        shield = 0
        xp = 0
        level = 1
        xpBonus = 0
        slowBlocks = 0
        widthRecoveryCharges = 0
        rewardedContinueUsed = false
        pickingSkill = false
        cardChoices = emptyList()

        gameOver = false
        gameSessionCompletion.reset()
        exitPending = false
        exitConfirmation = ExitConfirmation.CLOSED

        isPaused = false

        /*
         * Começa novamente indo para a direita.
         */
        movingDirection = 1f

        /*
         * Restaura a largura original.
         */
        movingBlockWidth =
            with(density) {
                blockWidthDp.toPx()
            }

        /*
         * Começa na borda esquerda.
         */
        movingBlockX = 0f

        cameraOffset = 0f

        /*
         * Reinicia a torre.
         */
        towerBlocks = listOf(
            TowerBlock(
                x = 0f,
                width = with(density) {
                    blockWidthDp.toPx()
                }
            )
        )
        onGameRestarted()
    }

    /*
     * =========================================================
     * LAYOUT PRINCIPAL
     * =========================================================
     */

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }
    ) {

        /*
         * =====================================================
         * DIMENSÕES
         * =====================================================
         */

        /*
         * Largura total da tela.
         */
        val totalWidthPx =
            with(density) {
                maxWidth.toPx()
            }

        /*
         * O Column possui:
         *
         * 16dp esquerda
         * 16dp direita
         *
         * Portanto:
         *
         * 32dp no total.
         */
        val horizontalPaddingPx =
            with(density) {
                32.dp.toPx()
            }

        /*
         * Limites horizontais: 0 até a borda direita real do Canvas.
         * Medir o Canvas remove discrepâncias de arredondamento e insets
         * entre a largura estimada do Box e a área efetivamente desenhada.
         */
        val gameWidthPx = if (measuredCanvasWidthPx > 0f) {
            measuredCanvasWidthPx
        } else {
            (totalWidthPx - horizontalPaddingPx).coerceAtLeast(0f)
        }

        /*
         * Largura original do bloco.
         */
        val blockWidthPx =
            with(density) {
                blockWidthDp.toPx()
            }

        /*
         * Altura do bloco.
         */
        val blockHeightPx =
            with(density) {
                blockHeightDp.toPx()
            }

        /*
         * =====================================================
         * BACKGROUND
         * =====================================================
         */

        if (dedicated) {
            // Opaque, static scene. No full-window artwork or blended/animated overlay.
            val color = when (BackdropStage.fromScore(score)) {
                BackdropStage.DEFAULT -> Color(0xFF0D192B)
                BackdropStage.BRONZE -> Color(0xFF35251D)
                BackdropStage.SILVER -> Color(0xFF253548)
                BackdropStage.GOLD -> Color(0xFF392F1D)
            }
            Box(Modifier.fillMaxSize().background(color))
        } else GameBackdrop(stage = BackdropStage.fromScore(score), totalWidthPx = totalWidthPx,
            adaptive = sapeMode.productionGraphics, quality = sapeQuality)

        /*
         * =====================================================
         * MOVIMENTO DO BLOCO
         * =====================================================
         */

        LaunchedEffect(
            gameOver,
            isPaused,
            pickingSkill,
            slowBlocks,
            score,
            gameWidthPx,
            movingBlockWidth,
            movementEpoch,
            dedicated,
            if (sapeMode.synchronized) foreground else true,
            if (sapeMode.synchronized) density.density else 0f
        ) {
            // Dedicated engine owns both timing and rendering; no per-frame Compose writes.
            if (dedicated) return@LaunchedEffect

            /*
             * Limite máximo do lado esquerdo
             * do bloco.
             *
             * Exemplo:
             *
             * área = 1000
             * bloco = 180
             *
             * máximo = 820
             */
            val maxX =
                max(
                    0f,
                    gameWidthPx -
                            movingBlockWidth
                )

            /*
             * Garante que o bloco esteja
             * dentro da área.
             */
            movingBlockX =
                movingBlockX.coerceIn(
                    0f,
                    maxX
                )

            val speedPx = with(density) { movementSpeedDp.toPx() }
            if (sapeMode.synchronized) {
                // One logical position shared by rendering and hit detection.
                // No speculative interpolation or unbounded catch-up after a stall.
                if (!foreground) return@LaunchedEffect
                val clock = SapeFixedClock()
                val presentation = PresentationPacer()
                val epoch = movementEpoch
                try {
                    while (isActive && !gameOver && !isPaused && !pickingSkill && !exitPending) {
                        val now = withFrameNanos { it }
                        if (gameOver || isPaused || pickingSkill || exitPending || movementEpoch != epoch) break
                        // Only visual presentation is rate-limited under pressure. The
                        // fixed clock sees the elapsed time between accepted frames, so
                        // movement and hit testing still share the exact same position.
                        // Historical reference modes keep their original cadence.
                        if (sapeMode.productionGraphics &&
                            !presentation.shouldPresent(now, sapeQuality == SapeQuality.ESSENTIAL)) continue
                        val ticks = clock.advance(now)
                        if (ticks > 0) sapeTrace(sapeMode, "SAPE.physics") {
                            var x = movingBlockX
                            var direction = movingDirection
                            val step = speedPx * (if (slowBlocks > 0) 0.60f else 1f)
                            repeat(ticks) {
                                x = advanceMovingBlockX(x, step, direction, maxX)
                                direction = movingBlockDirectionAt(x, maxX, direction)
                            }
                            movingBlockX = x
                            movingDirection = direction
                        }
                    }
                } finally {
                    sapeClockReport(sapeMode, clock)
                }
            } else {
                // Reference timing retained; recheck state after delay to avoid a late tick.
                while (GameInteractionPolicy.canPlay(gameOver, isPaused, pickingSkill, exitPending)) {
                    delay(16)
                    if (!GameInteractionPolicy.canPlay(gameOver, isPaused, pickingSkill, exitPending)) break
                    val step = speedPx * (if (slowBlocks > 0) 0.60f else 1f)
                    val nextX = advanceMovingBlockX(movingBlockX, step, movingDirection, maxX)
                    movingBlockX = nextX
                    movingDirection = movingBlockDirectionAt(nextX, maxX, movingDirection)
                }
            }
        }

        /*
         * =====================================================
         * COLOCAR BLOCO
         * =====================================================
         */

        // Uma unica conclusao logica por partida (inclusive quando o jogador
        // volta ao menu ou reinicia antes de perder). Mantem metas e telemetria.
        fun completeGameOnce() {
            gameSessionCompletion.completeOnce {
                sapeTrace(sapeMode, "SAPE.finishPersistence") {
                    missionManager.onGameFinished()
                    onMissionUpdated()
                    onGameFinished(score)
                }
            }
        }

        fun leaveActiveGame() {
            if (gameOver || exitPending) return
            exitPending = true
            completeGameOnce()
            onBackToMenu()
        }

        fun leaveFinishedGame(action: () -> Unit) {
            if (!gameOver || exitPending) return
            exitPending = true
            completeGameOnce()
            onProceedAfterGameOver(action)
        }

        fun requestExitConfirmation() {
            if (exitConfirmation.visible) return
            val request = ExitConfirmation.request(gameOver, isPaused, exitPending)
            if (!request.visible) return
            // Freeze both the dedicated renderer and the reference loop BEFORE opening the modal.
            exitConfirmation = request
            isPaused = true
        }

        fun cancelExitConfirmation() {
            if (!exitConfirmation.visible || exitPending) return
            val restorePaused = exitConfirmation.restorePaused
            exitConfirmation = ExitConfirmation.CLOSED
            // Restore the exact previous state, including an outstanding skill choice.
            isPaused = restorePaused
        }

        fun confirmExitToMenu() {
            if (!exitConfirmation.visible || exitPending) return
            exitConfirmation = ExitConfirmation.CLOSED
            // Keep the game frozen until its single completion callback and navigation.
            leaveActiveGame()
        }

        // Android Back and the visible Menu control share the same confirmation.
        BackHandler(enabled = !exitPending) {
            when {
                exitConfirmation.visible -> cancelExitConfirmation()
                gameOver -> leaveFinishedGame(onBackToMenu)
                else -> requestExitConfirmation()
            }
        }

        fun placeBlock() {

            /*
             * Se acabou o jogo,
             * tocar reinicia.
             */
            if (!GameInteractionPolicy.canPlay(gameOver, isPaused, pickingSkill, exitPending)) return
            if (sapeMode.productionGraphics && !foreground) return

            /*
             * Último bloco da torre.
             */
            // Consume only a submitted position for this exact surface/scene generation.
            // During a surface resize or before the first post, ignore the input instead of losing a life.
            if (dedicated) {
                val pose = boardExchange.consume(movementEpoch, movingBlockWidth, gameWidthPx) ?: return
                movingBlockX = pose.x; movingDirection = pose.direction
            }
            if (sapeMode.synchronized) movementEpoch++
            val previousBlock =
                towerBlocks.last()

            /*
             * =================================================
             * BLOCO MÓVEL
             * =================================================
             */

            val movingLeft =
                movingBlockX

            val movingRight =
                movingBlockX +
                        movingBlockWidth

            /*
             * =================================================
             * BLOCO DA TORRE
             * =================================================
             *
             * A torre utiliza coordenadas relativas
             * ao centro da área.
             */
            val centerX =
                gameWidthPx / 2f

            val previousLeft =
                centerX +
                        previousBlock.x -
                        previousBlock.width / 2f

            val previousRight =
                centerX +
                        previousBlock.x +
                        previousBlock.width / 2f

            /*
             * =================================================
             * SOBREPOSIÇÃO
             * =================================================
             */

            val overlapLeft =
                max(
                    movingLeft,
                    previousLeft
                )

            val overlapRight =
                min(
                    movingRight,
                    previousRight
                )

            val overlapWidth =
                overlapRight -
                        overlapLeft

            /*
             * =================================================
             * ERRO
             * =================================================
             *
             * Se não houver sobreposição,
             * o jogador perdeu.
             */
            if (overlapWidth <= 0f) {
                if (shield > 0) {
                    shield--
                } else {
                    lives--
                }
                if (lives <= 0) {
                    // Ainda é possível continuar pelo anúncio premiado.
                    // Não registrar partida concluída neste ponto.
                    gameOver = true
                } else {
                    // Errou, mas a partida não acaba: bloco volta ao início.
                    movingBlockX = 0f
                    movingDirection = 1f
                }
                return
            }

            /*
             * =================================================
             * NOVA POSIÇÃO
             * =================================================
             */

            val overlapCenter =
                (
                        overlapLeft +
                                overlapRight
                        ) / 2f

            /*
             * Converte para coordenada
             * relativa ao centro.
             */
            val newX =
                overlapCenter -
                        centerX

            /*
             * =================================================
             * ADICIONA BLOCO
             * =================================================
             */

            // Uma carga de seguro impede uma redução excessiva na largura.
            val adjustedWidth = if (widthRecoveryCharges > 0 &&
                overlapWidth < previousBlock.width * 0.70f) {
                widthRecoveryCharges--
                previousBlock.width.coerceAtMost(blockWidthPx)
            } else overlapWidth
            towerBlocks =
                towerBlocks +
                        TowerBlock(
                            x = newX,
                            width = adjustedWidth
                        )

            /*
             * =================================================
             * DIMINUI O PRÓXIMO BLOCO
             * =================================================
             *
             * Essa é a parte principal:
             *
             * Se o encaixe teve 140px,
             * o próximo bloco terá 140px.
             */
            movingBlockWidth =
                adjustedWidth

            /*
             * =================================================
             * PONTUAÇÃO
             * =================================================
             */

            score++
            // Observadores de ranking e check-in; não alteram a pontuação.
            sapeTrace(sapeMode, "SAPE.scoreObserver") { onScoreChanged(score) }
            // Apenas feedback sonoro após o encaixe válido.
            // Não altera física, colisão, velocidade, pontuação ou câmera.
            sapeTrace(sapeMode, "SAPE.blockObserver") { onBlockPlaced() }
            if (slowBlocks > 0) slowBlocks--
            // Encaixe próximo da largura anterior recebe bônus de precisão.
            val earnedXp = 10 + xpBonus +
                (if (overlapWidth >= previousBlock.width * 0.97f) 5 else 0)
            xp += earnedXp
            if (xp >= xpGoal) {
                xp -= xpGoal
                level++
                cardChoices = SkillDeck.draw(3)
                pickingSkill = true
            }
            sapeTrace(sapeMode, "SAPE.missionPersistence") {
                missionManager.onBlockPlaced()
                missionManager.onScoreChanged(score)
                onMissionUpdated()
            }

            /*
             * =================================================
             * RECORDE
             * =================================================
             */

            if (
                score >
                highScore
            ) {

                highScore = score

                preferences
                    .edit()
                    .putInt(
                        "high_score",
                        highScore
                    )
                    .apply()
            }

            /*
             * =================================================
             * PRÓXIMO MOVIMENTO
             * =================================================
             */

            movingDirection *= -1f

            /*
             * Volta para a esquerda.
             */
            movingBlockX = 0f

            /*
             * =================================================
             * CÂMERA
             * =================================================
             */

            if (
                towerBlocks.size >
                cameraStartBlock
            ) {

                cameraOffset =
                    (
                            towerBlocks.size -
                                    cameraStartBlock
                            ) *
                            with(density) {
                                cameraStepDp.toPx()
                            }
            }
        }

        // Escolher uma carta aplica o efeito na partida atual.
        fun activateSkill(card: SkillCard) {
            when (card.type) {
                SkillType.RESTORE_WIDTH -> {
                    val target = blockWidthPx.coerceAtMost(gameWidthPx)
                    val top = towerBlocks.last()
                    towerBlocks = towerBlocks.dropLast(1) + top.copy(width = target)
                    movingBlockWidth = target
                    movingBlockX = movingBlockX.coerceIn(0f, (gameWidthPx - target).coerceAtLeast(0f))
                }
                SkillType.EXTRA_LIFE -> lives = (lives + 1).coerceAtMost(5)
                SkillType.SHIELD -> shield++
                SkillType.SLOW_TIME -> slowBlocks += 5
                SkillType.XP_BOOST -> xpBonus += 3
                SkillType.WIDTH_INSURANCE -> widthRecoveryCharges++
            }
            pickingSkill = false
            onSkillSelected(card.type.name)
        }

        // Read-only observation for the opt-in instrumented lab. The release
        // implementation is a compile-time-disabled stub; no game state is injected.
        if (MilestoneLabObservation.enabled) {
            MilestoneLabObservation.Observe {
                val top = towerBlocks.last()
                val active = GameInteractionPolicy.canPlay(gameOver, isPaused, pickingSkill, exitPending) &&
                    (!sapeMode.productionGraphics || foreground)
                val pose = if (dedicated) boardExchange.confirmedPosition(movementEpoch, true) else null
                MilestoneFrame(
                    score = score, epoch = movementEpoch, lives = lives, shield = shield,
                    finished = gameOver, skill = pickingSkill, active = active && (!dedicated || pose != null),
                    dedicated = dedicated,
                    left = pose?.x ?: movingBlockX, width = movingBlockWidth,
                    targetLeft = gameWidthPx / 2f + top.x - top.width / 2f,
                    targetWidth = top.width, boardWidth = gameWidthPx,
                    step = with(density) { movementSpeedDp.toPx() } * (if (slowBlocks > 0) 0.60f else 1f)
                )
            }
        }

        /*
         * =====================================================
         * INTERFACE
         * =====================================================
         */

        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(
                    top = 16.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = 12.dp
                )
        ) {

            /*
             * =================================================
             * HUD
             * =================================================
             */

            Row(
                modifier =
                    Modifier.fillMaxWidth(),
                horizontalArrangement =
                    Arrangement.SpaceBetween,
                verticalAlignment =
                    Alignment.CenterVertically
            ) {

                /*
                 * PONTOS
                 */
                Column {

                    Text(
                        text = "PONTOS",
                        color =
                            Color.White.copy(
                                alpha = 0.75f
                            ),
                        fontSize = 12.sp,
                        fontWeight =
                            FontWeight.Bold
                    )

                    Text(
                        text =
                            score.toString(),
                        modifier = Modifier.testTag(GameUiTags.SCORE),
                        color = Color.White,
                        fontSize = 28.sp,
                        fontWeight =
                            FontWeight.Bold
                    )
                }

                /*
                 * RECORDE
                 */
                Column(
                    horizontalAlignment =
                        Alignment.CenterHorizontally
                ) {

                    Text(
                        text = "RECORDE",
                        color =
                            Color.White.copy(
                                alpha = 0.75f
                            ),
                        fontSize = 12.sp,
                        fontWeight =
                            FontWeight.Bold
                    )

                    Text(
                        text =
                            highScore.toString(),
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight =
                            FontWeight.Bold
                    )
                }

                /*
                 * BOTÕES
                 */
                Row(
                    horizontalArrangement =
                        Arrangement.spacedBy(
                            8.dp
                        )
                ) {

                    Box(
                        modifier = Modifier.size(48.dp).clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.16f))
                            .testTag(GameUiTags.HUD_MENU)
                            .semantics { contentDescription = "Voltar ao menu principal" }
                            .clickable(enabled = !gameOver && !exitPending && !pickingSkill && !exitConfirmation.visible,
                                role = Role.Button) { requestExitConfirmation() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("MENU", color = Color.White.copy(alpha = if (gameOver || exitPending || pickingSkill || exitConfirmation.visible) 0.45f else 1f),
                            fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    /*
                     * =================================================
                     * PAUSA
                     * =================================================
                     */

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(
                                CircleShape
                            )
                            .background(
                                Color.White.copy(
                                    alpha = 0.16f
                                )
                            )
                            .testTag(if (isPaused) GameUiTags.HUD_RESUME else GameUiTags.PAUSE)
                            .semantics { contentDescription = if (isPaused) "Retomar partida" else "Pausar partida" }
                            .clickable(
                                enabled = !exitConfirmation.visible && GameInteractionPolicy.canTogglePause(gameOver, pickingSkill, exitPending),
                                role = Role.Button
                            ) {
                                if (!exitConfirmation.visible && GameInteractionPolicy.canTogglePause(gameOver, pickingSkill, exitPending)) {
                                    isPaused = !isPaused
                                }
                            },
                        contentAlignment =
                            Alignment.Center
                    ) {

                        Text(
                            text =
                                if (isPaused) {
                                    "▶"
                                } else {
                                    "Ⅱ"
                                },
                            color =
                                Color.White,
                            fontSize = 18.sp,
                            fontWeight =
                                FontWeight.Bold
                        )
                    }

                    /*
                     * =================================================
                     * REINICIAR
                     * =================================================
                     */

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(
                                CircleShape
                            )
                            .background(
                                Color.White.copy(
                                    alpha = 0.16f
                                )
                            )
                            .testTag(GameUiTags.RESTART)
                            .clickable(enabled = !exitPending && !pickingSkill && !exitConfirmation.visible, role = Role.Button) {

                                if (!exitPending && !pickingSkill && !exitConfirmation.visible) {
                                    if (gameOver) {
                                        leaveFinishedGame { restartGame(gameWidthPx) }
                                    } else {
                                        // Reiniciar tambem encerra a partida anterior.
                                        completeGameOnce()
                                        restartGame(gameWidthPx)
                                    }
                                }
                            },
                        contentAlignment =
                            Alignment.Center
                    ) {

                        Text(
                            text = "↻",
                            color =
                                Color.White,
                            fontSize = 22.sp,
                            fontWeight =
                                FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(
                modifier =
                    Modifier.height(14.dp)
            )

            Text(
                text = "❤ $lives    🛡 $shield    NÍVEL $level  •  $xp / $xpGoal XP",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { (xp.toFloat() / xpGoal).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)),
                color = Color(0xFF60A5FA),
                trackColor = Color.White.copy(alpha = 0.25f)
            )
            Spacer(Modifier.height(10.dp))

            /*
             * =================================================
             * ÁREA DO JOGO
             * =================================================
             */

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .then(if (dedicated) Modifier else Modifier.clip(RoundedCornerShape(24.dp)))
                    .background(
                        if (sapeMode.productionGraphics) Color(0xFF142238) else Color.White.copy(alpha = 0.08f)
                    )
                    .border(
                        width = 1.dp,
                        color =
                            Color.White.copy(
                                alpha = 0.20f
                            ),
                        shape =
                            RoundedCornerShape(
                                24.dp
                            )
                    )
                    .testTag(GameUiTags.BOARD)
                    .then(if (sapeMode.productionGraphics) {
                        // Placement itself is immediate feedback; avoid a full-board animated ripple.
                        Modifier.clickable(interactionSource = null, indication = null) {
                            sapeTrace(sapeMode, "SAPE.placeBlock") { placeBlock() }
                        }
                    } else Modifier.clickable {
                        sapeTrace(sapeMode, "SAPE.placeBlock") { placeBlock() }
                    })
            ) {

                /*
                 * =================================================
                 * TORRE + BLOCO MÓVEL
                 * =================================================
                 */

                if (dedicated) DedicatedBoard(
                    exchange = boardExchange, epoch = movementEpoch, tower = towerBlocks,
                    camera = cameraOffset, blockHeight = blockHeightPx, movingWidth = movingBlockWidth,
                    movingX = { movingBlockX }, movingDirection = { movingDirection },
                    step = with(density) { movementSpeedDp.toPx() } * (if (slowBlocks > 0) 0.60f else 1f), preferredY = with(density) { preferredMovingBlockYDp.toPx() },
                    towerGap = with(density) { movingBlockTowerGapDp.toPx() },
                    topMargin = with(density) { movingBlockTopMarginDp.toPx() }, density = density.density,
                    active = foreground && !gameOver && !isPaused && !pickingSkill && !exitPending,
                    onWidthChanged = { if (it > 0f && it != measuredCanvasWidthPx) measuredCanvasWidthPx = it },
                    onFailure = { fallbackRenderer() }, modifier = Modifier.fillMaxSize(),
                    reference95 = sapeMode == SapeMode.REFERENCE95
                ) else StackBlockLayers(
                    towerBlocks = towerBlocks,
                    cameraOffset = cameraOffset,
                    blockHeightPx = blockHeightPx,
                    movingBlockWidth = movingBlockWidth,
                    movingBlockX = { movingBlockX },
                    preferredMovingBlockY = preferredMovingBlockYDp,
                    movingBlockTowerGap = movingBlockTowerGapDp,
                    movingBlockTopMargin = movingBlockTopMarginDp,
                    cached = sapeMode.synchronized,
                    compact = sapeMode.productionGraphics,
                    // No invalidation of block resources when the governor changes scenery.
                    quality = if (sapeMode.productionGraphics) SapeQuality.FULL else sapeQuality,
                    stableStyle = sapeMode.productionGraphics,
                    onWidthChanged = { actualWidth ->
                        // Mesma largura usada para mover, posicionar e colidir.
                        if (actualWidth > 0f && actualWidth != measuredCanvasWidthPx) {
                            measuredCanvasWidthPx = actualWidth
                        }
                    }
                )

                /*
                 * =================================================
                 * PAUSA
                 * =================================================
                 */

                if (
                    isPaused &&
                    !gameOver && !pickingSkill
                ) {

                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Color.Black.copy(
                                        alpha = 0.42f
                                    )
                                ),
                        contentAlignment =
                            Alignment.Center
                    ) {

                        Column(
                            horizontalAlignment =
                                Alignment.CenterHorizontally
                        ) {

                            Text(
                                text =
                                    "JOGO PAUSADO",
                                modifier = Modifier.testTag(GameUiTags.PAUSED_TITLE),
                                color =
                                    Color.White,
                                fontSize = 26.sp,
                                fontWeight =
                                    FontWeight.Bold
                            )

                            Spacer(
                                modifier =
                                    Modifier.height(
                                        8.dp
                                    )
                            )

                            Text(
                                text = "A partida fica pausada até você continuar.",
                                color = Color.White.copy(alpha = 0.80f),
                                fontSize = 14.sp
                            )

                            Spacer(Modifier.height(22.dp))
                            Button(
                                enabled = !exitPending && !exitConfirmation.visible,
                                modifier = Modifier.testTag(GameUiTags.RESUME),
                                onClick = { if (GameInteractionPolicy.canTogglePause(gameOver, pickingSkill, exitPending)) isPaused = false }
                            ) {
                                Text("CONTINUAR", fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(
                                enabled = !exitPending && !exitConfirmation.visible,
                                modifier = Modifier.testTag(GameUiTags.PAUSE_MENU),
                                onClick = { requestExitConfirmation() },
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.70f))
                            ) {
                                Text("VOLTAR AO MENU", color = Color.White,
                                    fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("Você poderá confirmar ou cancelar a saída.",
                                color = Color.White.copy(alpha = 0.68f),
                                fontSize = 12.sp)
                        }
                    }
                }

                /*
                 * =================================================
                 * GAME OVER
                 * =================================================
                 */

                if (gameOver) {

                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Color.Black.copy(
                                        alpha = 0.48f
                                    )
                                ),
                        contentAlignment =
                            Alignment.Center
                    ) {

                        Column(
                            modifier =
                                Modifier
                                    .padding(
                                        24.dp
                                    )
                                    .clip(
                                        RoundedCornerShape(
                                            24.dp
                                        )
                                    )
                                    .background(
                                        Color.White.copy(
                                            alpha = 0.96f
                                        )
                                    )
                                    .padding(
                                        horizontal = 28.dp,
                                        vertical = 30.dp
                                    ),
                            horizontalAlignment =
                                Alignment.CenterHorizontally
                        ) {

                            Text(
                                text =
                                    "Fim de jogo",
                                modifier = Modifier.testTag(GameUiTags.FINISHED_TITLE),
                                color =
                                    textPrimary,
                                fontSize = 26.sp,
                                fontWeight =
                                    FontWeight.Bold
                            )

                            Spacer(
                                modifier =
                                    Modifier.height(
                                        8.dp
                                    )
                            )

                            Text(
                                text =
                                    "Sua torre caiu.",
                                color =
                                    textSecondary,
                                fontSize = 15.sp
                            )

                            Spacer(
                                modifier =
                                    Modifier.height(
                                        20.dp
                                    )
                            )

                            Text(
                                text =
                                    score.toString(),
                                color =
                                    primaryColor,
                                fontSize = 42.sp,
                                fontWeight =
                                    FontWeight.Bold
                            )

                            Text(
                                text =
                                    "pontos",
                                color =
                                    textSecondary,
                                fontSize = 13.sp
                            )

                            Spacer(
                                modifier =
                                    Modifier.height(
                                        22.dp
                                    )
                            )

                            if (!rewardedContinueUsed) {
                                OutlinedButton(
                                    enabled = !exitPending,
                                    onClick = {
                                        onRewardedRecovery {
                                            rewardedContinueUsed = true
                                            gameOver = false
                                            lives = 1
                                            val top = towerBlocks.last()
                                            val restored = blockWidthPx.coerceAtMost(gameWidthPx)
                                            towerBlocks = towerBlocks.dropLast(1) + top.copy(width = restored)
                                            movingBlockWidth = restored
                                            movingBlockX = 0f
                                            movingDirection = 1f
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("REVIVER COM ANÚNCIO", fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.height(12.dp))
                            }

                            Button(
                                enabled = !exitPending,
                                modifier = Modifier.testTag(GameUiTags.FINISHED_RETRY),
                                onClick = {
                                    leaveFinishedGame {
                                        restartGame(gameWidthPx)
                                    }
                                },
                                colors =
                                    ButtonDefaults
                                        .buttonColors(
                                            containerColor =
                                                primaryColor
                                        ),
                                shape =
                                    RoundedCornerShape(
                                        14.dp
                                    )
                            ) {

                                Text(
                                    text =
                                        "JOGAR NOVAMENTE",
                                    fontWeight =
                                        FontWeight.Bold
                                )
                            }

                            Spacer(
                                modifier = Modifier.height(12.dp)
                            )

                            OutlinedButton(
                                enabled = !exitPending,
                                onClick = { leaveFinishedGame(onBackToMenu) },
                                modifier = Modifier.fillMaxWidth().testTag(GameUiTags.FINISHED_MENU),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = primaryColor
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = primaryColor
                                )
                            ) {
                                Text(
                                    text = "VOLTAR AO MENU",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            Spacer(
                modifier =
                    Modifier.height(12.dp)
            )

            /*
             * =================================================
             * INSTRUÇÃO
             * =================================================
             */

            Text(
                text =
                    "Toque na tela para posicionar o bloco",
                modifier =
                    Modifier.fillMaxWidth(),
                color =
                    Color.White.copy(
                        alpha = 0.82f
                    ),
                fontSize = 13.sp,
                fontWeight =
                    FontWeight.Medium,
                textAlign =
                    TextAlign.Center
            )
        }
        if (pickingSkill && !gameOver) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.82f)).safeDrawingPadding(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF16233B)).padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("NÍVEL $level ALCANÇADO!", color = Color(0xFFFBBF24),
                        fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("Escolha uma habilidade gratuita", color = Color.White, fontSize = 14.sp)
                    cardChoices.forEach { card ->
                        Box(modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF293E60))
                            .clickable { activateSkill(card) }.padding(15.dp)) {
                            Column {
                                Text(card.name, color = Color(0xFFBFDBFE),
                                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text(card.description, color = Color.White, fontSize = 13.sp)
                            }
                        }
                    }
                    TextButton(
                        onClick = { requestExitConfirmation() },
                        enabled = !exitPending && !exitConfirmation.visible,
                        modifier = Modifier.testTag(GameUiTags.SKILL_MENU)
                    ) { Text("VOLTAR AO MENU", color = Color.White) }
                }
            }
        }
        if (exitConfirmation.visible) {
            GameExitConfirmationDialog(
                onCancel = { cancelExitConfirmation() },
                onConfirm = { confirmExitToMenu() }
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun GameExitConfirmationDialog(onCancel: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        // AlertDialog lives in its own Compose window; the game root's
        // testTagsAsResourceId semantics do not propagate into this dialog.
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = { Text("Sair da partida?", modifier = Modifier.testTag(GameUiTags.EXIT_TITLE).semantics { testTagsAsResourceId = true }) },
        text = { Text("A partida atual será encerrada. Sua pontuação será registrada, mas não será possível retomar esta partida.") },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.testTag(GameUiTags.EXIT_CANCEL).semantics { testTagsAsResourceId = true }) {
                Text("Cancelar", color = Color(0xFFB7EDFF))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag(GameUiTags.EXIT_CONFIRM).semantics { testTagsAsResourceId = true }) {
                Text("Sair para o menu", color = Color(0xFFFFC48D))
            }
        },
        containerColor = Color(0xFF16233B),
        titleContentColor = Color.White,
        textContentColor = Color(0xFFDAE4F2)
    )
}

/** Isola as transições do cenário do restante da interface, sem alterar as camadas. */
@Composable
private fun GameBackdrop(stage: BackdropStage, totalWidthPx: Float, adaptive: Boolean, quality: SapeQuality) {
    if (adaptive) {
        // One opaque static gradient on economical/balanced devices. No transitions,
        // full-screen alpha stacks or bitmap sampling during play. High-quality mode
        // retains the original artwork with a single static tint.
        if (quality != SapeQuality.FULL) {
            val finish = remember(stage) {
                val colors = when (stage) {
                    BackdropStage.DEFAULT -> listOf(Color(0xFF192F4D), Color(0xFF0C1425))
                    BackdropStage.BRONZE -> listOf(Color(0xFF493121), Color(0xFF201813))
                    BackdropStage.SILVER -> listOf(Color(0xFF34495C), Color(0xFF152331))
                    BackdropStage.GOLD -> listOf(Color(0xFF524022), Color(0xFF231C10))
                }
                Brush.verticalGradient(colors)
            }
            Box(Modifier.fillMaxSize().background(finish))
        } else {
            Image(painterResource(R.drawable.stack_factory_background), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            val tint = if (stage == BackdropStage.DEFAULT) Color.Black.copy(alpha = .10f)
                else backdropPalette(stage).middle
            Box(Modifier.fillMaxSize().background(tint))
        }
        return
    }
    // A troca de cenário só reage à pontuação. Não modifica movimento ou hitbox.
    val backdrop = remember(stage) { backdropPalette(stage) }
    val backdropTop by animateColorAsState(
        targetValue = backdrop.top,
        animationSpec = tween(durationMillis = 1100),
        label = "stackfactory-backdrop-top"
    )
    val backdropMiddle by animateColorAsState(
        targetValue = backdrop.middle,
        animationSpec = tween(durationMillis = 1100),
        label = "stackfactory-backdrop-middle"
    )
    val backdropBottom by animateColorAsState(
        targetValue = backdrop.bottom,
        animationSpec = tween(durationMillis = 1100),
        label = "stackfactory-backdrop-bottom"
    )
    val backdropGlow by animateColorAsState(
        targetValue = backdrop.glow,
        animationSpec = tween(durationMillis = 1100),
        label = "stackfactory-backdrop-glow"
    )

    Image(
        painter = painterResource(
            id = R.drawable.stack_factory_background
        ),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
    )

    /*
     * CENÁRIOS POR PONTUAÇÃO
     * Padrão (0–39), Bronze (40–74), Prata (75–99), Ouro (100+).
     *
     * As duas camadas são desenhadas ATRÁS do HUD e do Canvas.
     * A imagem de fundo original permanece a mesma; o gradiente muda
     * apenas a ambientação, com transição de 1,1 segundo.
     */
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                remember(backdropTop, backdropMiddle, backdropBottom) {
                    Brush.verticalGradient(
                        colors = listOf(backdropTop, backdropMiddle, backdropBottom)
                    )
                }
            )
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                remember(backdropGlow, totalWidthPx) {
                    Brush.radialGradient(
                        colors = listOf(backdropGlow, Color.Transparent),
                        center = Offset(totalWidthPx * 0.5f, 0f),
                        radius = totalWidthPx.coerceAtLeast(1f)
                    )
                }
            )
    )

    // Contraste mínimo do cenário para os textos e os blocos neon.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.10f))
    )

}
