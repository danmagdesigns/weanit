package com.example.weanit

import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.random.Random

internal const val FOUNDRY_WIDTH = 10
internal const val FOUNDRY_DEPTH = 15
internal const val FOUNDRY_FALL_MILLIS = 770L

internal data class ForgeCell(val x: Int, val y: Int)

internal enum class Ingot(val colour: Color, vararg val cells: ForgeCell) {
    SQUARE(Color(0xFFFFBE53), ForgeCell(0, 0), ForgeCell(1, 0), ForgeCell(0, 1), ForgeCell(1, 1)),
    RAIL(Color(0xFF67DACA), ForgeCell(0, 0), ForgeCell(0, 1), ForgeCell(0, 2), ForgeCell(0, 3)),
    STEP_RIGHT(Color(0xFFEDA3CD), ForgeCell(1, 0), ForgeCell(2, 0), ForgeCell(0, 1), ForgeCell(1, 1)),
    STEP_LEFT(Color(0xFF95C1F8), ForgeCell(0, 0), ForgeCell(1, 0), ForgeCell(1, 1), ForgeCell(2, 1)),
    HOOK_RIGHT(Color(0xFFED8759), ForgeCell(0, 0), ForgeCell(0, 1), ForgeCell(0, 2), ForgeCell(1, 2)),
    HOOK_LEFT(Color(0xFF9EDC87), ForgeCell(1, 0), ForgeCell(1, 1), ForgeCell(0, 2), ForgeCell(1, 2)),
    TEE(Color(0xFFB8A2FF), ForgeCell(0, 0), ForgeCell(1, 0), ForgeCell(2, 0), ForgeCell(1, 1))
}

internal class Foundry(private val random: Random = Random.Default) {
    val rows = Array(FOUNDRY_DEPTH) { arrayOfNulls<Ingot>(FOUNDRY_WIDTH) }
    private val bag = ArrayDeque<Ingot>()
    private var ingot = drawIngot()
    var next = drawIngot()
        private set
    private var shape = ingot.cells.toList()
    private var x = centeredX()
    private var y = 0
    var ended = false
        private set
    var score = 0
        private set
    var cleared = 0
        private set
    var chain = 0
        private set
    var landings = 0
        private set
    var effect = ""
        private set
    var effectVersion = 0
        private set

    val falling get() = ingot
    val cells get() = positioned(x, y, shape)
    val landing get() = positioned(x, landingY(), shape)
    private fun drawIngot(): Ingot {
        if (bag.isEmpty()) bag.addAll(Ingot.entries.shuffled(random))
        return bag.removeFirst()
    }

    private fun centeredX() = (FOUNDRY_WIDTH - 1 - shape.maxOf { it.x }) / 2

    private fun positioned(x: Int, y: Int, shape: List<ForgeCell>) =
        shape.map { ForgeCell(x + it.x, y + it.y) }

    private fun fits(x: Int, y: Int, shape: List<ForgeCell>) =
        shape.all { cell ->
            val column = x + cell.x
            val row = y + cell.y
            column in 0 until FOUNDRY_WIDTH && row in 0 until FOUNDRY_DEPTH && rows[row][column] == null
        }

    fun shift(dx: Int) {
        if (!ended && fits(x + dx, y, shape)) x += dx
    }

    fun rotate() {
        if (ended) return
        val height = shape.maxOf { it.y }
        val rotated = shape.map { ForgeCell(height - it.y, it.x) }
        val nudge = listOf(0, -1, 1, -2, 2).firstOrNull { fits(x + it, y, rotated) } ?: return
        x += nudge
        shape = rotated
    }

    fun step() {
        if (ended) return
        if (fits(x, y + 1, shape)) y++ else lock()
    }

    fun drop() {
        if (ended) return
        val destination = landingY()
        score += destination - y
        y = destination
        lock()
    }

    private fun landingY(): Int {
        var landing = y
        while (fits(x, landing + 1, shape)) landing++
        return landing
    }

    private fun lock() {
        landings++
        cells.forEach { rows[it.y][it.x] = ingot }
        val complete = rows.indices.filter { row -> rows[row].all { it != null } }
        if (complete.isEmpty()) {
            chain = 0
        } else {
            collapse(complete)
            val count = complete.size
            cleared += count
            chain++
            val points = 100 * count * count + 50 * (chain - 1)
            score += points
            effect = if (chain > 1) "Chain ×$chain  +$points" else "+$points"
            effectVersion++
        }
        ingot = next
        next = drawIngot()
        shape = ingot.cells.toList()
        x = centeredX()
        y = 0
        ended = !fits(x, y, shape)
    }

    private fun collapse(removed: List<Int>) {
        var destination = rows.lastIndex
        for (source in rows.indices.reversed()) {
            if (source !in removed) rows[destination--] = rows[source]
        }
        while (destination >= 0) rows[destination--] = arrayOfNulls(FOUNDRY_WIDTH)
    }
}

private enum class ForgePhase { READY, PLAYING, PAUSED, ENDED }

@Composable
internal fun BlockFoundry(store: CravingGameStore, profile: Profile, back: () -> Unit) {
    var board by remember { mutableStateOf(Foundry()) }
    var phase by remember { mutableStateOf(ForgePhase.READY) }
    var revision by remember { mutableIntStateOf(0) }
    var clockStart by remember { mutableLongStateOf(0L) }
    var activeMillis by remember { mutableLongStateOf(0L) }
    var sessionMillis by rememberSaveable { mutableLongStateOf(0L) }
    var bestAtStart by remember { mutableStateOf(store.recordToBeat) }
    var sessionBest by rememberSaveable { mutableIntStateOf(0) }
    var highScore by remember { mutableIntStateOf(store.highScore) }
    var totalMillis by remember { mutableLongStateOf(store.playedMillis) }
    var ratingOpen by rememberSaveable { mutableStateOf(false) }
    var soundEnabled by remember(store) { mutableStateOf(store.foundrySoundEnabled) }
    val context = LocalContext.current
    val vibrator = rememberAppVibrator()
    var audio by remember { mutableStateOf<FoundryAudio?>(null) }
    DisposableEffect(context, soundEnabled) {
        val effects = if (soundEnabled) FoundryAudio(context) else null
        audio = effects
        onDispose { effects?.release() }
    }
    val sessionId = rememberSaveable { java.util.UUID.randomUUID().toString() }

    fun checkpoint(resumeClock: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        val millis = if (clockStart == 0L) 0L else now - clockStart
        sessionMillis += millis
        activeMillis = 0L
        clockStart = if (resumeClock) now else 0L
        sessionBest = maxOf(sessionBest, board.score)
        if (millis > 0 || sessionBest > highScore) store.savePlay(sessionBest, millis, profile.habit)
        highScore = store.highScore
        totalMillis = store.playedMillis
    }

    fun pause() {
        checkpoint()
        phase = ForgePhase.PAUSED
    }

    fun leave() {
        if (phase == ForgePhase.PLAYING) pause()
        if (sessionMillis > 0) ratingOpen = true else back()
    }

    fun update(move: Foundry.() -> Unit) {
        if (phase != ForgePhase.PLAYING) return
        val previousLandings = board.landings
        val previousRows = board.cleared
        board.move()
        if (board.landings > previousLandings) {
            audio?.land(clearedRow = board.cleared > previousRows)
        }
        revision++
        if (board.ended) {
            vibrator.pulse(240)
            audio?.gameOver()
            checkpoint()
            store.markRunCompleted()
            phase = ForgePhase.ENDED
        } else {
            if (board.cleared > previousRows) vibrator.pulse(115)
            if (board.score > highScore) checkpoint(resumeClock = true)
        }
    }

    val lifecycle = LocalView.current.findViewTreeLifecycleOwner()?.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && phase == ForgePhase.PLAYING) pause()
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            if (clockStart > 0L) checkpoint()
        }
    }

    LaunchedEffect(phase, board) {
        if (phase != ForgePhase.PLAYING) return@LaunchedEffect
        while (phase == ForgePhase.PLAYING) {
            delay(FOUNDRY_FALL_MILLIS)
            update { step() }
        }
    }
    LaunchedEffect(phase) {
        while (phase == ForgePhase.PLAYING) {
            delay(250)
            activeMillis = SystemClock.elapsedRealtime() - clockStart
            if (activeMillis >= 5000) checkpoint(resumeClock = true)
        }
    }

    val playing = phase == ForgePhase.PLAYING
    val view = remember(board, revision) {
        ForgeView(
            board.rows.map { it.toList() }, board.cells, board.landing, board.falling,
            board.next, board.score, board.cleared,
            board.effect, board.effectVersion
        )
    }
    var showEffect by remember { mutableStateOf(false) }
    LaunchedEffect(board, view.effectVersion) {
        showEffect = view.effectVersion > 0
        if (showEffect) delay(850)
        showEffect = false
    }
    BackHandler { leave() }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
            CenteredHeading(CravingGame.FOUNDRY.title, MaterialTheme.typography.headlineSmall)
            FoundrySoundButton(soundEnabled, Modifier.align(Alignment.CenterEnd)) {
                soundEnabled = !soundEnabled
                store.foundrySoundEnabled = soundEnabled
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Score ${view.score}  ·  Best $highScore")
            Text("Rows ${view.cleared}")
        }
        Body("Session ${playTimeLabel(sessionMillis + activeMillis)} · Total ${playTimeLabel(totalMillis + activeMillis)}")
        Box(Modifier.weight(1f).fillMaxWidth().clip(MaterialTheme.shapes.large), contentAlignment = Alignment.Center) {
            ForgeScene(Modifier.fillMaxSize(), view)
            if (playing && showEffect) Surface(
                color = Color(0xE6371918),
                contentColor = Color(0xFFFFDE9A),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
            ) {
                Text(view.effect, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
            if (!playing) Surface(
                color = Color(0xF02C1820),
                contentColor = Color(0xFFFFE8CA),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.padding(12.dp)
            ) {
                Column(
                    Modifier.widthIn(max = 270.dp).padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (phase == ForgePhase.ENDED) {
                        GameRecordCelebration(view.score, bestAtStart, soundEnabled = soundEnabled)
                    }
                    val title = when (phase) {
                        ForgePhase.READY -> "Ready to stack?"
                        ForgePhase.PAUSED -> "Game paused"
                        ForgePhase.ENDED -> ""
                        ForgePhase.PLAYING -> error("Playing uses the board")
                    }
                    if (phase == ForgePhase.ENDED) {
                        GameOverHeading()
                        GameResultScore("${view.score} points")
                    } else CenteredHeading(title, MaterialTheme.typography.titleLarge)
                    if (phase == ForgePhase.READY) Text(
                        "Fit the falling pieces together to clear rows. Clear rows with consecutive pieces for bonus points.",
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center
                    )
                    Primary(when (phase) {
                        ForgePhase.READY -> "Start stacking"
                        ForgePhase.PAUSED -> "Resume"
                        else -> "Play again"
                    }) {
                        if (phase != ForgePhase.PAUSED) {
                            bestAtStart = store.recordToBeat
                            board = Foundry()
                        }
                        clockStart = SystemClock.elapsedRealtime()
                        phase = ForgePhase.PLAYING
                    }
                }
            }
        }
        if (playing) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton({ update { shift(-1) } }, Modifier.weight(1f), contentPadding = PaddingValues(2.dp)) { ForgeArrow("\u2190", "Move left") }
                OutlinedButton({ update { rotate() } }, Modifier.weight(1f), contentPadding = PaddingValues(2.dp)) { ForgeArrow("\u21bb", "Rotate clockwise") }
                OutlinedButton({ update { shift(1) } }, Modifier.weight(1f), contentPadding = PaddingValues(2.dp)) { ForgeArrow("\u2192", "Move right") }
                Button({ update { drop() } }, Modifier.weight(1f), contentPadding = PaddingValues(2.dp)) { ForgeArrow("\u2193", "Drop piece") }
            }
            Secondary("Pause", ::pause)
        }
        Secondary("Back to Craving", ::leave)
    }

    if (ratingOpen) GameUrgeRating(
        dismiss = { ratingOpen = false },
        skip = back,
        save = { rating ->
            store.saveCheckIn(sessionId, GameCheckIn(
                System.currentTimeMillis(), profile.habitName, rating, sessionMillis, sessionBest, CravingGame.FOUNDRY
            ))
            back()
        }
    )
}

private class FoundryAudio(context: android.content.Context) {
    private val pool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val landing = pool.load(context, R.raw.foundry_land, 1)
    private val clear = pool.load(context, R.raw.foundry_clear, 1)
    private val full = pool.load(context, R.raw.foundry_full, 1)

    fun land(clearedRow: Boolean) {
        pool.play(landing, 0.6f, 0.6f, 1, 0, 1f)
        if (clearedRow) pool.play(clear, 0.7f, 0.7f, 2, 0, 1f)
    }

    fun gameOver() {
        pool.play(full, 0.7f, 0.7f, 3, 0, 1f)
    }

    fun release() = pool.release()
}

@Composable
private fun FoundrySoundButton(enabled: Boolean, modifier: Modifier, toggle: () -> Unit) {
    val tint = MaterialTheme.colorScheme.onSurface
    IconButton(onClick = toggle, modifier = modifier) {
        Canvas(
            Modifier.size(22.dp).clearAndSetSemantics {
                contentDescription = if (enabled) "Mute ${CravingGame.FOUNDRY.title}" else "Unmute ${CravingGame.FOUNDRY.title}"
            }
        ) {
            val u = size.width / 24f
            drawPath(Path().apply {
                moveTo(2 * u, 9 * u)
                lineTo(6 * u, 9 * u)
                lineTo(11 * u, 5 * u)
                lineTo(11 * u, 19 * u)
                lineTo(6 * u, 15 * u)
                lineTo(2 * u, 15 * u)
                close()
            }, tint)
            if (enabled) {
                drawArc(tint, -55f, 110f, false, Offset(4 * u, 6 * u), Size(14 * u, 12 * u), style = Stroke(1.7f * u))
                drawArc(tint, -55f, 110f, false, Offset(0f, 2 * u), Size(23 * u, 20 * u), style = Stroke(1.7f * u))
            } else {
                drawLine(tint, Offset(15 * u, 9 * u), Offset(22 * u, 16 * u), 1.7f * u)
                drawLine(tint, Offset(22 * u, 9 * u), Offset(15 * u, 16 * u), 1.7f * u)
            }
        }
    }
}

@Composable
private fun ForgeArrow(symbol: String, label: String) {
    Text(
        symbol,
        Modifier.clearAndSetSemantics { contentDescription = label },
        style = MaterialTheme.typography.titleLarge
    )
}

private data class ForgeView(
    val rows: List<List<Ingot?>>, val cells: List<ForgeCell>, val landing: List<ForgeCell>,
    val falling: Ingot, val next: Ingot, val score: Int, val cleared: Int,
    val effect: String, val effectVersion: Int
)

@Composable
internal fun BlockFoundryPreview(modifier: Modifier) {
    // a11y: game play area, the controls below it have spoken names
    Canvas(modifier.clip(MaterialTheme.shapes.large)) {
        forgeBackdrop()
        val tile = (size.height / 4.5f).coerceAtMost(size.width / 11)
        val origin = Offset(size.width * 0.27f, size.height * 0.18f)
        Ingot.TEE.cells.forEach { cell -> ingot(origin + Offset(cell.x * tile, cell.y * tile), tile, Ingot.TEE.colour) }
        Ingot.HOOK_RIGHT.cells.forEach { cell ->
            ingot(origin + Offset((4 + cell.x) * tile, (1 + cell.y) * tile), tile, Ingot.HOOK_RIGHT.colour)
        }
    }
}

@Composable
private fun ForgeScene(modifier: Modifier, view: ForgeView) {
    BoxWithConstraints(modifier) {
        val cellSize = (maxWidth / (FOUNDRY_WIDTH + 4)).coerceAtMost(maxHeight / (FOUNDRY_DEPTH + 1))
        val left = (maxWidth - cellSize * (FOUNDRY_WIDTH + 3)) / 2
        val top = (maxHeight - cellSize * FOUNDRY_DEPTH) / 2
        // a11y: decorative
        Canvas(Modifier.fillMaxSize()) {
            forgeBackdrop()
            val tile = cellSize.toPx()
            if (tile < 3f) return@Canvas
            val origin = Offset(left.toPx(), top.toPx())
            drawRoundRect(
                Color(0xFF70423D), origin - Offset(3f, 3f),
                Size(FOUNDRY_WIDTH * tile + 6, FOUNDRY_DEPTH * tile + 6), CornerRadius(5f)
            )
            drawRect(Color(0xFF180F17), origin, Size(FOUNDRY_WIDTH * tile, FOUNDRY_DEPTH * tile))
            view.rows.forEachIndexed { y, row ->
                row.forEachIndexed { x, alloy ->
                    val position = origin + Offset(x * tile, y * tile)
                    if (alloy == null) drawRect(Color(0xFF251921), position + Offset(1f, 1f), Size(tile - 2, tile - 2))
                    else ingot(position, tile, alloy.colour)
                }
            }
            view.landing.forEach { cell ->
                val position = origin + Offset(cell.x * tile, cell.y * tile)
                ingot(position, tile, view.falling.colour.copy(alpha = 0.23f))
            }
            view.cells.forEach { cell ->
                if (view.rows[cell.y][cell.x] == null) {
                    ingot(origin + Offset(cell.x * tile, cell.y * tile), tile, view.falling.colour)
                }
            }
        }
        val previewLeft = left + cellSize * (FOUNDRY_WIDTH + 0.25f)
        val previewTile = cellSize * 0.65f
        Column(
            Modifier.offset(x = previewLeft, y = top).width(cellSize * 3f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("Next", color = Color(0xFFFFD5A8), style = MaterialTheme.typography.titleLarge)
            // a11y: decorative
            Canvas(Modifier.size(
                previewTile * (view.next.cells.maxOf { it.x } + 1),
                previewTile * (view.next.cells.maxOf { it.y } + 1)
            )) {
                val tile = previewTile.toPx()
                view.next.cells.forEach { cell ->
                    ingot(Offset(cell.x * tile, cell.y * tile), tile, view.next.colour)
                }
            }
        }
    }
}

private fun DrawScope.forgeBackdrop() {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF221522), Color(0xFF422526), Color(0xFF24151B))))
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0xFF9E482D), Color.Transparent),
            Offset(size.width * 0.5f, size.height * 0.94f), size.width * 0.7f
        ), radius = size.width * 0.7f, center = Offset(size.width * 0.5f, size.height * 0.94f)
    )
    repeat(36) { i ->
        val x = (i * 47 % 101) / 101f * size.width
        val y = (i * 61 % 97) / 97f * size.height
        drawCircle(Color(0xFFFF9D52).copy(alpha = 0.2f + i % 4 * 0.13f), 1f + i % 3, Offset(x, y))
    }
}

private fun DrawScope.ingot(position: Offset, tile: Float, colour: Color) {
    val inset = tile * 0.07f
    val corner = CornerRadius(tile * 0.16f)
    val bevel = Size(tile - inset * 2, tile - inset * 2)
    drawRoundRect(colour, position + Offset(inset, inset), bevel, corner)
    drawRoundRect(
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.25f * colour.alpha), Color.Transparent, Color.Black.copy(alpha = 0.34f * colour.alpha)),
            startY = position.y, endY = position.y + tile
        ),
        position + Offset(inset, inset), bevel, corner
    )
    drawLine(
        Color.White.copy(alpha = 0.28f * colour.alpha),
        position + Offset(tile * 0.25f, tile * 0.22f),
        position + Offset(tile * 0.72f, tile * 0.22f),
        strokeWidth = tile * 0.06f
    )
}

