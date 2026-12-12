package com.example.weanit

import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.example.weanit.SolitairePile.Kind
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

private val Felt = Brush.radialGradient(listOf(Color(0xFF167950), Color(0xFF073B30)))
private val Ivory = Color(0xFFFFFCF0)
private val Gold = Color(0xFFF1D08A)
private val Ink = Color(0xFF17232B)
private val CardShape = RoundedCornerShape(5.dp)

private fun solitaireClock(seconds: Long) = String.format(Locale.UK, "%d:%02d", seconds / 60, seconds % 60)

@Composable
internal fun WeanItSolitaire(store: CravingGameStore, profile: Profile, back: () -> Unit) {
    val context = LocalContext.current
    val vibrator = rememberAppVibrator()
    var deal by remember { mutableStateOf<SolitaireDeal?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var draw by rememberSaveable { mutableIntStateOf(1) }
    var elapsed by remember { mutableLongStateOf(0) }
    var started by remember { mutableLongStateOf(0) }
    var logged by remember { mutableLongStateOf(0) }
    var sessionTime by rememberSaveable { mutableLongStateOf(0) }
    var sessionBest by rememberSaveable { mutableIntStateOf(0) }
    var priorBest by remember { mutableStateOf<Int?>(null) }
    var finalScore by remember { mutableStateOf<Int?>(null) }
    var sound by remember { mutableStateOf(store.solitaireSoundEnabled) }
    var audio by remember { mutableStateOf<SoundPool?>(null) }
    var shuffle by remember { mutableIntStateOf(0) }
    var drawSound by remember { mutableIntStateOf(0) }
    var place by remember { mutableIntStateOf(0) }
    var rating by rememberSaveable { mutableStateOf(false) }
    var completing by remember { mutableStateOf(false) }
    var confirmEnd by remember { mutableStateOf(false) }
    val sessionId = rememberSaveable { UUID.randomUUID().toString() }

    DisposableEffect(context) {
        val pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
        shuffle = context.assets.openFd("solitaire_shuffle.wav").use { pool.load(it, 1) }
        drawSound = context.assets.openFd("solitaire_draw.wav").use { pool.load(it, 1) }
        place = context.assets.openFd("solitaire_place.wav").use { pool.load(it, 1) }
        audio = pool
        onDispose { pool.release() }
    }

    fun play(sample: Int, pitch: Float = 1f) {
        if (sound) audio?.play(sample, .65f, .65f, 1, 0, pitch)
    }

    fun clock() = elapsed + if (started > 0) SystemClock.elapsedRealtime() - started else 0L

    fun checkpoint(score: Int = 0) {
        val total = clock()
        val delta = total - logged
        if (delta > 0 || score > store.highScore) store.savePlay(score, delta, profile.habit)
        sessionTime += delta
        logged = total
    }

    fun pause() {
        if (started == 0L) return
        elapsed = clock()
        started = 0
        checkpoint()
    }

    fun finish() {
        pause()
        val score = deal?.score(elapsed / 1000) ?: return
        checkpoint(score)
        sessionBest = maxOf(sessionBest, score)
        store.markRunCompleted()
        finalScore = score
        completing = false
    }

    fun start() {
        priorBest = store.recordToBeat
        deal = SolitaireDeal(draw)
        revision = 0
        finalScore = null
        elapsed = 0
        logged = 0
        started = SystemClock.elapsedRealtime()
        play(shuffle)
    }

    fun leave() {
        pause()
        if (sessionTime > 0) rating = true else back()
    }

    val lifecycle = LocalView.current.findViewTreeLifecycleOwner()?.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) pause() }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            pause()
        }
    }

    var seconds by remember { mutableLongStateOf(0) }
    LaunchedEffect(started, elapsed) {
        seconds = clock() / 1000
        while (started > 0) {
            delay(250)
            seconds = clock() / 1000
            if (clock() - logged >= 5000) checkpoint()
        }
    }

    BackHandler { if (!completing) leave() }
    val current = deal
    val result = finalScore
    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(CravingGame.SOLITAIRE.title, Modifier.weight(1f).padding(start = 6.dp),
                style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { sound = !sound; store.solitaireSoundEnabled = sound }) {
                Text(if (sound) "Mute" else "Unmute")
            }
        }
        when {
            current == null -> Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SolitairePreview(Modifier.fillMaxWidth().height(125.dp))
                Text("Build each suit from Ace to King in the four top piles.")
                Text("On the table, stack cards in descending order, alternating red and black. Only Kings can fill an empty column.")
                Text("Tap the deck to draw. Drag cards or stacks to move them, or double-tap a face-up card to move it automatically.")
                Text("Cards in the top piles earn points. Faster deals score more, and finishing all four suits earns a bonus.")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = draw == 1, onClick = { draw = 1 }, label = { Text("Draw 1") })
                    FilterChip(selected = draw == 3, onClick = { draw = 3 }, label = { Text("Draw 3") })
                }
                Primary("Shuffle and deal", ::start)
            }
            result != null -> Box(Modifier.weight(1f).fillMaxWidth().clip(CardShape).background(Felt),
                contentAlignment = Alignment.Center) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (current.won) "You won!" else "Game Over!", color = Ivory,
                        style = MaterialTheme.typography.headlineMedium)
                    GameRecordCelebration(result, priorBest, soundEnabled = sound)
                    Text("$result pts   •   ${solitaireClock(elapsed / 1000)}", color = Ivory)
                    Text("Best ${store.highScore} pts", color = Gold)
                    Primary("Play again") { deal = null; finalScore = null }
                }
            }
            else -> {
                Text("Time ${solitaireClock(seconds)}   •   ${current.score(seconds)} pts   •   ${current.placed}/52",
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 6.dp))
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val foundationsBeforeMove = current.placed
                    SolitaireBoard(
                        current, revision, started > 0 && !completing, completing,
                        onCompletionStalled = { completing = false }
                    ) { placed ->
                        revision++
                        if (!completing && current.placed > foundationsBeforeMove) vibrator.pulse(45)
                        val pitch = if (completing) {
                            listOf(1f, 1.12f, 1.26f, 1.5f)[(current.placed - 1) % 4]
                        } else 1f
                        play(if (placed) place else drawSound, pitch)
                        if (current.won) finish()
                    }
                    if (started == 0L && !completing) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)),
                        contentAlignment = Alignment.Center) {
                        Button(onClick = { started = SystemClock.elapsedRealtime() }) { Text("Resume") }
                    }
                }
                if (current.canComplete || completing) {
                    Button(
                        onClick = {
                            pause()
                            vibrator.pulse(270)
                            completing = true
                        },
                        enabled = started > 0 && !completing
                    ) { Text(if (completing) "Completing…" else "Complete game") }
                }
                Row {
                    TextButton(onClick = { pause(); confirmEnd = true }, enabled = !completing) { Text("End deal") }
                    if (started > 0) TextButton(onClick = ::pause) { Text("Pause") }
                }
            }
        }
        TextButton(onClick = ::leave, enabled = !completing) { Text("Back to Craving") }
    }
    if (confirmEnd) AlertDialog(
        onDismissRequest = { confirmEnd = false; started = SystemClock.elapsedRealtime() },
        title = { Text("End this deal?") },
        text = { Text("Your current score and play time will be recorded.") },
        confirmButton = { TextButton(onClick = { confirmEnd = false; finish() }) { Text("End deal") } },
        dismissButton = { TextButton(onClick = { confirmEnd = false; started = SystemClock.elapsedRealtime() }) { Text("Keep playing") } }
    )
    if (rating) GameUrgeRating(
        dismiss = { rating = false }, skip = back,
        save = { value ->
            store.saveCheckIn(sessionId, GameCheckIn(
                System.currentTimeMillis(), profile.habitName, value, sessionTime, sessionBest, CravingGame.SOLITAIRE
            ))
            back()
        }
    )
}

private data class TableCard(val pile: SolitairePile, val rect: Rect, val card: SolitaireCard?, val back: Boolean = false)
private data class SolitaireDrag(val source: TableCard, val cards: List<TableCard>, val grab: Offset, val offset: Offset)

@Composable
private fun SolitaireBoard(
    deal: SolitaireDeal, revision: Int, active: Boolean, completing: Boolean,
    onCompletionStalled: () -> Unit, changed: (Boolean) -> Unit
) {
    val density = LocalDensity.current
    var drag by remember(deal, active) { mutableStateOf<SolitaireDrag?>(null) }
    var flying by remember(deal) { mutableStateOf<Pair<TableCard, Rect>?>(null) }
    val flight = remember(deal) { Animatable(0f) }
    val onStalled by rememberUpdatedState(onCompletionStalled)
    val onChanged by rememberUpdatedState(changed)
    BoxWithConstraints(Modifier.fillMaxSize().clip(CardShape).background(Felt)) {
        val cards = remember(deal, revision, maxWidth, maxHeight, density) {
            with(density) {
                val gap = 4.dp.toPx()
                val width = ((maxWidth.toPx() - gap * 8) / 7).coerceAtLeast(1f)
                val height = width * 1.4f
                val tableY = height + gap * 4
                fun rect(column: Int, y: Float = gap, xShift: Float = 0f): Rect {
                    val x = gap + column * (width + gap) + xShift
                    return Rect(x, y, x + width, y + height)
                }
                buildList {
                    add(TableCard(SolitairePile(Kind.STOCK), rect(0), null, deal.stock.isNotEmpty()))
                    val visibleWaste = deal.visibleWaste
                    if (visibleWaste.isEmpty()) add(TableCard(SolitairePile(Kind.WASTE), rect(1), null))
                    visibleWaste.forEachIndexed { index, card ->
                        add(TableCard(SolitairePile(Kind.WASTE, depth = visibleWaste.lastIndex - index),
                            rect(1, xShift = index * width * .26f), card))
                    }
                    deal.foundations.forEachIndexed { index, pile ->
                        add(TableCard(SolitairePile(Kind.FOUNDATION, index), rect(index + 3), pile.lastOrNull()))
                    }
                    deal.columns.forEachIndexed { index, pile ->
                        val space = (maxHeight.toPx() - tableY - height - gap).coerceAtLeast(0f)
                        val spacing = (space / pile.lastIndex.coerceAtLeast(1)).coerceAtMost(width * .59f)
                        if (pile.isEmpty()) add(TableCard(SolitairePile(Kind.TABLEAU, index), rect(index, tableY), null))
                        pile.forEachIndexed { depth, card ->
                            add(TableCard(SolitairePile(Kind.TABLEAU, index, depth), rect(index, tableY + depth * spacing),
                                card, depth < deal.hidden[index]))
                        }
                    }
                }
            }
        }
        val currentCards by rememberUpdatedState(cards)
        LaunchedEffect(deal, completing) {
            if (!completing) return@LaunchedEffect
            while (!deal.won) {
                val move = deal.nextCompletionMove()
                if (move == null) {
                    onStalled()
                    break
                }
                val (source, target) = move
                val from = currentCards.first { it.pile == source }
                val to = currentCards.first { it.pile == target }
                flight.snapTo(0f)
                flying = from to to.rect
                flight.animateTo(1f, tween(115, easing = FastOutSlowInEasing))
                flying = null
                if (!deal.move(source, target)) {
                    onStalled()
                    break
                }
                onChanged(true)
                withFrameNanos { }
            }
        }
        fun at(point: Offset) = cards.lastOrNull { point in it.rect }
        fun movable(card: TableCard) = !card.back && card.card != null &&
            (card.pile.kind != Kind.WASTE || card.pile.depth == 0)
        val pointers = if (active) Modifier
            // a11y: game play area, cards are touch only
            .pointerInput(cards) {
                detectTapGestures(onDoubleTap = { point ->
                    val card = at(point)
                    if (card != null && movable(card) && deal.autoMove(card.pile)) onChanged(true)
                })
            }
            // a11y: game play area, cards are touch only
            .pointerInput(cards) {
                detectDragGestures(onDragStart = { point ->
                    val card = at(point)
                    if (card != null && movable(card)) {
                        val stack = if (card.pile.kind == Kind.TABLEAU) cards.filter {
                            it.pile.kind == Kind.TABLEAU && it.pile.index == card.pile.index && it.pile.depth >= card.pile.depth
                        } else listOf(card)
                        drag = SolitaireDrag(card, stack, point, Offset.Zero)
                    }
                }, onDragCancel = { drag = null }, onDragEnd = {
                    val moving = drag
                    drag = null
                    if (moving != null) {
                        val drop = moving.grab + moving.offset
                        val target = cards.lastOrNull {
                            it.pile.kind == Kind.FOUNDATION && drop in it.rect
                        } ?: cards.lastOrNull {
                            it.pile.kind == Kind.TABLEAU && drop.x in it.rect.left..it.rect.right &&
                                drop.y >= it.rect.top && drop.y < size.height
                        }
                        if (target != null && deal.move(moving.source.pile, target.pile)) onChanged(true)
                    }
                }) { change, amount ->
                    val moving = drag
                    if (moving != null) {
                        drag = moving.copy(offset = moving.offset + amount)
                        change.consume()
                    }
                }
            } else Modifier
        FeltSuits(Modifier.matchParentSize())
        Box(Modifier.matchParentSize().then(pointers)) {
            val moving = drag
            val airborne = flying
            cards.forEach {
                if (it != airborne?.first && (moving == null || it !in moving.cards)) PositionedCard(it)
            }
            airborne?.let { (card, target) ->
                val progress = flight.value
                val lift = 4 * progress * (1 - progress) * card.rect.height * .42f
                val offset = (target.topLeft - card.rect.topLeft) * progress - Offset(0f, lift)
                PositionedCard(card.copy(rect = card.rect.translate(offset)))
            }
            moving?.cards?.forEach { PositionedCard(it.copy(rect = it.rect.translate(moving.offset))) }
        }
        if (active) {
            val stock = cards.first().rect
            Box(with(density) {
                Modifier.offset { IntOffset(stock.left.roundToInt(), stock.top.roundToInt()) }
                    .size(stock.width.toDp(), stock.height.toDp())
                    // a11y: game play area, cards are touch only
                    .pointerInput(deal) {
                        detectTapGestures(onTap = { if (deal.draw()) onChanged(false) })
                    }
            })
        }
    }
}

@Composable
private fun PositionedCard(slot: TableCard) {
    val density = LocalDensity.current
    val rect = slot.rect
    val modifier = with(density) {
        Modifier.offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .size(rect.width.toDp(), rect.height.toDp())
    }
    val empty = when (slot.pile.kind) {
        Kind.STOCK -> "↻"
        Kind.FOUNDATION -> SolitaireSuit.entries[slot.pile.index].symbol
        else -> ""
    }
    SolitaireCardFace(modifier, slot.card, slot.back, empty)
}

@Composable
private fun SolitaireCardFace(modifier: Modifier, card: SolitaireCard?, back: Boolean = false, placeholder: String = "") {
    BoxWithConstraints(modifier.clip(CardShape)
        .background(if (back) Color(0xFF163E64) else if (card != null) Ivory else Color(0xFF123F35))
        .border(1.dp, if (card != null && !back) Ink.copy(alpha = .45f) else Gold.copy(alpha = .48f), CardShape),
        contentAlignment = Alignment.Center) {
        val unit = maxWidth.value
        when {
            back -> {
                val assets = LocalContext.current.assets
                val logo = remember(assets) {
                    assets.open("solitaire_card_logo.png").use { BitmapFactory.decodeStream(it).asImageBitmap() }
                }
                Image(logo, "Wean It card back", Modifier.fillMaxWidth(.72f).aspectRatio(1f))
            }
            card != null -> {
                val ink = if (card.suit.red) Color(0xFFB92235) else Ink
                Text(card.label, Modifier.align(Alignment.TopStart).padding(start = 3.dp, top = 1.dp),
                    color = ink, fontWeight = FontWeight.Bold, fontSize = (unit * .34f).sp,
                    lineHeight = (unit * .34f).sp)
                Text(card.suit.symbol, Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp),
                    color = ink, fontSize = (unit * .70f).sp, lineHeight = (unit * .70f).sp)
            }
            else -> Text(placeholder, color = Gold.copy(alpha = .62f), fontSize = (unit * .5f).sp)
        }
    }
}

@Composable
private fun FeltSuits(modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.SpaceEvenly) {
        repeat(4) { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                SolitaireSuit.entries.forEachIndexed { index, _ ->
                    Text(SolitaireSuit.entries[(index + row) % 4].symbol,
                        color = Ivory.copy(alpha = .075f), fontSize = 24.sp)
                }
            }
        }
    }
}

@Composable
internal fun SolitairePreview(modifier: Modifier) {
    Box(modifier.clip(CardShape).background(Felt), contentAlignment = Alignment.Center) {
        FeltSuits(Modifier.matchParentSize())
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            SolitaireCardFace(Modifier.size(44.dp, 63.dp), null, back = true)
            SolitaireCardFace(Modifier.size(44.dp, 63.dp), SolitaireCard(SolitaireSuit.HEARTS, 1))
            SolitaireCardFace(Modifier.size(44.dp, 63.dp), SolitaireCard(SolitaireSuit.SPADES, 13))
            SolitaireCardFace(Modifier.size(44.dp, 63.dp), SolitaireCard(SolitaireSuit.DIAMONDS, 12))
        }
    }
}
