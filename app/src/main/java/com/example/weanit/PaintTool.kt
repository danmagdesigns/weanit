package com.example.weanit

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal enum class PaintToolType(val label: String) {
    PENCIL("✏️ Pencil"),
    BRUSH("🖌️ Brush"),
    SPRAY("💨 Spray"),
    BUCKET("🪣 Fill"),
    ERASER("🧽 Eraser"),
    LINE("📏 Line"),
    RECTANGLE("⬜ Box"),
    CIRCLE("⭕ Circle"),
    STAMP("😀 Stamp"),
    TEXT("🔤 Text");

    val isShape get() = this == LINE || this == RECTANGLE || this == CIRCLE
}

private val PALETTE = listOf(
    0xFF000000, 0xFF7F7F7F, 0xFFC3C3C3, 0xFFFFFFFF, 0xFF880015, 0xFFED1C24, 0xFFFF7F27, 0xFFFFC90E,
    0xFFFFF200, 0xFFB5E61D, 0xFF22B14C, 0xFF00A2E8, 0xFF99D9EA, 0xFF3F48CC, 0xFF7092BE, 0xFFA349A4,
    0xFFC8BFE7, 0xFFFFAEC9, 0xFFB97A57, 0xFFEFE4B0
).map { it.toInt() }

private val PALETTE_NAMES = listOf(
    "Black", "Dark grey", "Light grey", "White", "Dark red", "Red", "Orange", "Gold",
    "Yellow", "Lime", "Green", "Sky blue", "Pale blue", "Indigo", "Steel blue", "Purple",
    "Lavender", "Pink", "Brown", "Cream"
)

private val STAMPS = listOf(
    "😀", "😎", "🥳", "😍", "🤩", "😴", "🐶", "🐱", "🐧", "🦋", "🐝", "🌸",
    "🌻", "🌈", "⭐", "☀️", "🌙", "❤️", "💪", "🎉", "🍕", "🍩", "⚽", "🚀"
)

/** The longest side of the picture, in pixels. Big enough to look sharp, small enough for quick undo. */
private const val MAX_PICTURE_SIDE = 1280
private const val MAX_UNDO = 8
private const val SPRAY_TICK_MILLIS = 30L
private const val MIN_LOGGED_MILLIS = 10_000L

/**
 * Fills the area around ([x], [y]) that matches its colour, like a paint bucket. [tolerance] (0 to 255
 * per colour channel) lets the fill reach into the soft edges of brush strokes. Returns false when
 * nothing changed. Kept free of Android types so it can be unit tested.
 */
internal fun floodFill(pixels: IntArray, width: Int, height: Int, x: Int, y: Int, replacement: Int, tolerance: Int = 48): Boolean {
    if (x !in 0 until width || y !in 0 until height) return false
    val target = pixels[y * width + x]
    if (target == replacement) return false
    fun channel(colour: Int, shift: Int) = (colour shr shift) and 0xFF
    fun matches(colour: Int) = abs(channel(colour, 24) - channel(target, 24)) <= tolerance &&
        abs(channel(colour, 16) - channel(target, 16)) <= tolerance &&
        abs(channel(colour, 8) - channel(target, 8)) <= tolerance &&
        abs(channel(colour, 0) - channel(target, 0)) <= tolerance
    val filled = BooleanArray(pixels.size)
    val stack = ArrayDeque<Int>()
    stack.addLast(y * width + x)
    while (stack.isNotEmpty()) {
        val start = stack.removeLast()
        if (filled[start] || !matches(pixels[start])) continue
        val row = start / width
        var left = start % width
        var right = left
        while (left > 0 && !filled[row * width + left - 1] && matches(pixels[row * width + left - 1])) left--
        while (right < width - 1 && !filled[row * width + right + 1] && matches(pixels[row * width + right + 1])) right++
        for (column in left..right) {
            pixels[row * width + column] = replacement
            filled[row * width + column] = true
        }
        for (next in intArrayOf(row - 1, row + 1)) {
            if (next !in 0 until height) continue
            var inRun = false
            for (column in left..right) {
                val index = next * width + column
                val open = !filled[index] && matches(pixels[index])
                if (open && !inRun) stack.addLast(index)
                inRun = open
            }
        }
    }
    return true
}

/** The picture being drawn, with its undo and redo history. */
private class PaintPicture {
    var bitmap: Bitmap? by mutableStateOf(null)
        private set
    private var canvas: android.graphics.Canvas? = null
    /** Bumped after every change so the screen redraws the picture. */
    var version by mutableIntStateOf(0)
        private set
    private val undo = ArrayDeque<Bitmap>()
    private val redo = ArrayDeque<Bitmap>()
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    /** Picture pixels per screen pixel. */
    var scale = 1f
        private set

    fun ensureSize(viewWidth: Int, viewHeight: Int) {
        if (bitmap != null || viewWidth <= 0 || viewHeight <= 0) return
        scale = min(1f, MAX_PICTURE_SIDE.toFloat() / max(viewWidth, viewHeight))
        val created = Bitmap.createBitmap(max(1, (viewWidth * scale).toInt()), max(1, (viewHeight * scale).toInt()), Bitmap.Config.ARGB_8888)
        created.eraseColor(android.graphics.Color.WHITE)
        bitmap = created
        // a11y: an off-screen picture buffer, not something on screen.
        canvas = android.graphics.Canvas(created)
        pending?.let { load(it) }
        pending = null
    }

    private var pending: Bitmap? = null

    /** Opens a saved drawing, fitted into the picture on a white background. */
    fun load(source: Bitmap) {
        val target = bitmap ?: run { pending = source; return }
        remember()
        target.eraseColor(android.graphics.Color.WHITE)
        val fit = min(target.width.toFloat() / source.width, target.height.toFloat() / source.height)
        val w = source.width * fit
        val h = source.height * fit
        val left = (target.width - w) / 2
        val top = (target.height - h) / 2
        canvas?.drawBitmap(source, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
        changed()
    }

    fun draw(block: (android.graphics.Canvas) -> Unit) {
        canvas?.let(block)
        changed()
    }

    fun changed() { version++ }

    /** Keeps a copy before a change, so it can be undone. */
    fun remember() {
        val current = bitmap ?: return
        undo.addLast(current.copy(Bitmap.Config.ARGB_8888, true))
        if (undo.size > MAX_UNDO) undo.removeFirst().recycle()
        redo.forEach { it.recycle() }
        redo.clear()
        refresh()
    }

    fun undo() = swap(undo, redo)
    fun redo() = swap(redo, undo)

    private fun swap(from: ArrayDeque<Bitmap>, to: ArrayDeque<Bitmap>) {
        val current = bitmap ?: return
        val previous = from.removeLastOrNull() ?: return
        to.addLast(current)
        bitmap = previous
        // a11y: an off-screen picture buffer, not something on screen.
        canvas = android.graphics.Canvas(previous)
        refresh()
        changed()
    }

    fun clear() {
        remember()
        bitmap?.eraseColor(android.graphics.Color.WHITE)
        changed()
    }

    private fun refresh() {
        canUndo = undo.isNotEmpty()
        canRedo = redo.isNotEmpty()
    }

    fun release() {
        (undo + redo).forEach { it.recycle() }
        undo.clear()
        redo.clear()
    }
}

/**
 * A simple paint app, in the spirit of MS Paint: pencil, brush, spray can, paint bucket, eraser, line,
 * box, circle, emoji stamps and text, with a palette and a colour wheel. Pictures save to the Wean It
 * gallery and the phone's gallery. Time spent drawing is logged with an urge rating, like the games.
 */
@Composable
internal fun PaintTool(profile: Profile, openFile: File?, showGallery: () -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ActivityStore(context) }
    val gallery = remember(context) { DrawingGallery(context) }
    val picture = remember { PaintPicture() }
    DisposableEffect(picture) { onDispose { picture.release() } }
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf(openFile) }
    LaunchedEffect(openFile) {
        if (openFile != null) gallery.load(openFile)?.let(picture::load)
    }
    var tool by rememberSaveable { mutableStateOf(PaintToolType.BRUSH) }
    var colour by rememberSaveable { mutableIntStateOf(PALETTE.first()) }
    var brushSize by rememberSaveable { mutableFloatStateOf(12f) }
    var filled by rememberSaveable { mutableStateOf(false) }
    var stamp by rememberSaveable { mutableStateOf(STAMPS.first()) }
    var wheel by rememberSaveable { mutableStateOf(false) }
    var textAt by remember { mutableStateOf<Offset?>(null) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var notice by rememberSaveable { mutableStateOf("") }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val startedAt = rememberSaveable { System.currentTimeMillis() }
    // Shape preview while dragging, in picture pixels.
    var shapeStart by remember { mutableStateOf<Offset?>(null) }
    var shapeEnd by remember { mutableStateOf<Offset?>(null) }
    var sprayAt by remember { mutableStateOf<Offset?>(null) }

    fun copyToPhone() {
        val bitmap = picture.bitmap ?: return
        scope.launch {
            notice = if (saveToPhoneGallery(context, bitmap)) "Saved to your phone's gallery" else "Couldn't save to your phone's gallery"
        }
    }
    val galleryPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { allowed -> if (allowed) copyToPhone() else notice = "Wean It needs storage permission to save to your gallery" }

    fun leave() {
        if (System.currentTimeMillis() - startedAt >= MIN_LOGGED_MILLIS) leaving = true else back()
    }
    fun log(rating: Int?) {
        store.save(ActivityLog(
            timestamp = System.currentTimeMillis(), habit = profile.habitName, kind = ActivityKind.DRAW,
            rating = rating, millis = System.currentTimeMillis() - startedAt
        ))
        back()
    }
    BackHandler { leave() }

    LaunchedEffect(notice) {
        if (notice.isNotEmpty()) {
            delay(2500)
            notice = ""
        }
    }
    LaunchedEffect(sprayAt != null) {
        // The spray can keeps spraying while your finger is held still, like a real can.
        while (sprayAt != null) {
            sprayAt?.let { point -> picture.draw { spray(it, point, brushSize, colour) } }
            delay(SPRAY_TICK_MILLIS)
        }
    }

    fun strokePaint(width: Float, paintColour: Int, smooth: Boolean = true) = Paint().apply {
        color = paintColour
        strokeWidth = width
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        isAntiAlias = smooth
    }

    fun commitShape(start: Offset, end: Offset) {
        val paint = strokePaint(brushSize, colour).apply { if (filled && tool != PaintToolType.LINE) style = Paint.Style.FILL_AND_STROKE }
        val rect = RectF(min(start.x, end.x), min(start.y, end.y), max(start.x, end.x), max(start.y, end.y))
        picture.draw { canvas ->
            when (tool) {
                PaintToolType.LINE -> canvas.drawLine(start.x, start.y, end.x, end.y, paint)
                PaintToolType.RECTANGLE -> canvas.drawRect(rect, paint)
                else -> canvas.drawOval(rect, paint)
            }
        }
    }

    fun drawCentredText(text: String, at: Offset, textSize: Float, textColour: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColour
            this.textSize = textSize
            textAlign = Paint.Align.CENTER
        }
        val lift = (paint.ascent() + paint.descent()) / 2
        picture.draw { it.drawText(text, at.x, at.y - lift, paint) }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallAction("← Back") { leave() }
            SmallAction("↶ Undo", picture.canUndo) { picture.undo() }
            SmallAction("↷ Redo", picture.canRedo) { picture.redo() }
            SmallAction("🗑 Clear") { confirmClear = true }
            SmallAction("💾 Save") { menu = true }
            SmallAction("🖼 Gallery", action = showGallery)
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline)
                .background(Color.White)
                // Makes the picture as soon as the drawing area has a size, so an opened drawing shows straight away.
                .onSizeChanged { picture.ensureSize(it.width, it.height) }
                // a11y: free drawing area. The tools, colours and sizes around it are all labelled buttons.
                .semantics { contentDescription = "Drawing area. ${tool.label.drop(2).trim()} selected." }
                .pointerInput(tool, colour, brushSize, filled, stamp) {
                    picture.ensureSize(this.size.width, this.size.height)
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val scale = picture.scale
                        fun toPicture(point: Offset) = Offset(point.x * scale, point.y * scale)
                        var last = toPicture(down.position)
                        when (tool) {
                            PaintToolType.BUCKET -> {
                                val bitmap = picture.bitmap
                                if (bitmap != null) {
                                    picture.remember()
                                    val x = last.x.toInt().coerceIn(0, bitmap.width - 1)
                                    val y = last.y.toInt().coerceIn(0, bitmap.height - 1)
                                    scope.launch {
                                        val w = bitmap.width
                                        val h = bitmap.height
                                        val pixels = IntArray(w * h)
                                        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                                        val changed = withContext(Dispatchers.Default) { floodFill(pixels, w, h, x, y, colour) }
                                        if (changed && !bitmap.isRecycled) {
                                            bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
                                            picture.changed()
                                        }
                                    }
                                }
                            }
                            PaintToolType.STAMP -> {
                                picture.remember()
                                drawCentredText(stamp, last, brushSize * 5, colour)
                            }
                            PaintToolType.TEXT -> textAt = last
                            else -> {
                                picture.remember()
                                if (tool.isShape) {
                                    shapeStart = last
                                    shapeEnd = last
                                } else if (tool == PaintToolType.SPRAY) {
                                    sprayAt = last
                                } else {
                                    val width = if (tool == PaintToolType.PENCIL) max(2f, brushSize / 4) else brushSize
                                    val paintColour = if (tool == PaintToolType.ERASER) android.graphics.Color.WHITE else colour
                                    picture.draw { it.drawPoint(last.x, last.y, strokePaint(width, paintColour, tool != PaintToolType.PENCIL)) }
                                }
                            }
                        }
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val point = toPicture(change.position)
                            change.consume()
                            when {
                                tool.isShape -> shapeEnd = point
                                tool == PaintToolType.SPRAY -> sprayAt = point
                                tool == PaintToolType.PENCIL || tool == PaintToolType.BRUSH || tool == PaintToolType.ERASER -> {
                                    val width = if (tool == PaintToolType.PENCIL) max(2f, brushSize / 4) else brushSize
                                    val paintColour = if (tool == PaintToolType.ERASER) android.graphics.Color.WHITE else colour
                                    val from = last
                                    picture.draw { it.drawLine(from.x, from.y, point.x, point.y, strokePaint(width, paintColour, tool != PaintToolType.PENCIL)) }
                                }
                            }
                            last = point
                        }
                        val start = shapeStart
                        val end = shapeEnd
                        if (tool.isShape && start != null && end != null) commitShape(start, end)
                        shapeStart = null
                        shapeEnd = null
                        sprayAt = null
                    }
                }
        ) {
            // a11y: the picture itself; the drawing area above describes it.
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                picture.version
                val bitmap = picture.bitmap ?: return@Canvas
                drawImage(
                    bitmap.asImageBitmap(), dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt()),
                    filterQuality = FilterQuality.Low
                )
                val start = shapeStart
                val end = shapeEnd
                if (start != null && end != null) {
                    val s = 1 / picture.scale
                    val a = Offset(start.x * s, start.y * s)
                    val b = Offset(end.x * s, end.y * s)
                    val topLeft = Offset(min(a.x, b.x), min(a.y, b.y))
                    val box = Size(abs(a.x - b.x), abs(a.y - b.y))
                    val style = if (filled && tool != PaintToolType.LINE) androidx.compose.ui.graphics.drawscope.Fill else Stroke(brushSize * s)
                    when (tool) {
                        PaintToolType.LINE -> drawLine(Color(colour), a, b, brushSize * s, androidx.compose.ui.graphics.StrokeCap.Round)
                        PaintToolType.RECTANGLE -> drawRect(Color(colour), topLeft, box, style = style)
                        else -> drawOval(Color(colour), topLeft, box, style = style)
                    }
                }
            }
            if (notice.isNotEmpty()) Surface(
                Modifier.align(Alignment.TopCenter).padding(8.dp),
                color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = MaterialTheme.shapes.large
            ) { Text(notice, Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PaintToolType.entries.forEach { option ->
                FilterChip(
                    selected = tool == option, onClick = { tool = option },
                    label = { Text(option.label) },
                    modifier = Modifier.semantics { stateDescription = if (tool == option) "Selected" else "Not selected" }
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(40.dp).background(Color(colour), CircleShape).border(3.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    .semantics { contentDescription = "Current colour" }
            )
            FilledTonalButton(onClick = { wheel = true }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("🎨 Wheel") }
            PALETTE.forEachIndexed { index, swatch ->
                Box(
                    Modifier.size(32.dp).background(Color(swatch), CircleShape).border(1.dp, Color.Gray, CircleShape)
                        .clickable(onClickLabel = "Use ${PALETTE_NAMES[index]}") { colour = swatch }
                        .semantics { contentDescription = PALETTE_NAMES[index] }
                )
            }
        }
        if (tool == PaintToolType.STAMP) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            STAMPS.forEach { option ->
                FilterChip(selected = stamp == option, onClick = { stamp = option }, label = { Text(option) },
                    modifier = Modifier.semantics { contentDescription = "Stamp $option" })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Size", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = brushSize, onValueChange = { brushSize = it }, valueRange = 1f..60f,
                modifier = Modifier.weight(1f).semantics { contentDescription = "Brush size ${brushSize.toInt()}" }
            )
            if (tool == PaintToolType.RECTANGLE || tool == PaintToolType.CIRCLE) FilterChip(
                selected = filled, onClick = { filled = !filled }, label = { Text("Filled") },
                modifier = Modifier.semantics { stateDescription = if (filled) "On" else "Off" }
            )
        }
    }

    if (wheel) ColourWheelDialog(colour, { wheel = false }) { colour = it; wheel = false }
    textAt?.let { point ->
        var text by rememberSaveable { mutableStateOf("") }
        DialogContent("Add text", { textAt = null }) {
            Field("Text", text) { text = it }
            Body("It's added where you tapped, in the current colour. Use Size to make it bigger.")
            DialogSave("Add text") {
                if (text.isNotBlank()) {
                    picture.remember()
                    drawCentredText(text.trim(), point, brushSize * 3, colour)
                }
                textAt = null
            }
        }
    }
    if (confirmClear) DialogContent("Clear the picture?", { confirmClear = false }) {
        Body("You can undo this.")
        DialogSave("Clear") { picture.clear(); confirmClear = false }
    }
    if (menu) DialogContent("Save picture", { menu = false }) {
        Primary(if (file == null) "Save to Wean It gallery" else "Save changes in Wean It gallery") {
            picture.bitmap?.let { file = gallery.save(it, file) }
            notice = "Saved to your Wean It gallery"
            menu = false
        }
        if (file != null) Secondary("Save as a new picture") {
            picture.bitmap?.let { file = gallery.save(it, null) }
            notice = "Saved as a new picture"
            menu = false
        }
        Secondary("Save to phone gallery") {
            menu = false
            if (needsGalleryPermission(context)) galleryPermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            else copyToPhone()
        }
    }
    if (leaving) GameUrgeRating(dismiss = { leaving = false }, skip = { log(null) }, save = { log(it) })
}

/** Sprays a scatter of small dots around [at], like a spray can. */
private fun spray(canvas: android.graphics.Canvas, at: Offset, size: Float, colour: Int) {
    val radius = size * 1.5f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour }
    repeat(max(6, size.toInt())) {
        val angle = Random.nextFloat() * 2 * Math.PI.toFloat()
        val distance = sqrt(Random.nextFloat()) * radius
        canvas.drawCircle(at.x + cos(angle) * distance, at.y + sin(angle) * distance, max(1f, size / 12), paint)
    }
}

@Composable
private fun SmallAction(label: String, enabled: Boolean = true, action: () -> Unit) {
    FilledTonalButton(onClick = action, enabled = enabled, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
        Text(label)
    }
}

/** Pick any colour: the wheel sets the shade and strength, the slider sets how light or dark. */
@Composable
private fun ColourWheelDialog(initial: Int, dismiss: () -> Unit, choose: (Int) -> Unit) {
    val start = FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) }
    var hue by rememberSaveable { mutableFloatStateOf(start[0]) }
    var saturation by rememberSaveable { mutableFloatStateOf(start[1]) }
    var brightness by rememberSaveable { mutableFloatStateOf(if (start[2] < 0.05f) 1f else start[2]) }
    val picked = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness))
    val hues = remember { (0..360 step 30).map { Color.hsv(it.toFloat() % 360, 1f, 1f) } }
    DialogContent("Colour wheel", dismiss) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            // a11y: the wheel is a touch shortcut; the brightness slider and preview below are labelled.
            androidx.compose.foundation.Canvas(
                Modifier.size(220.dp)
                    .semantics { contentDescription = "Colour wheel. Drag to choose a colour." }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            fun pick(point: Offset) {
                                val centre = Offset(this.size.width / 2f, this.size.height / 2f)
                                val dx = point.x - centre.x
                                val dy = point.y - centre.y
                                val radius = min(centre.x, centre.y)
                                hue = ((Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble()) + 360) % 360).toFloat()
                                saturation = (sqrt(dx * dx + dy * dy) / radius).coerceIn(0f, 1f)
                            }
                            val down = awaitFirstDown()
                            pick(down.position)
                            down.consume()
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                pick(change.position)
                                change.consume()
                            }
                        }
                    }
            ) {
                drawCircle(androidx.compose.ui.graphics.Brush.sweepGradient(hues))
                drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color.White, Color.Transparent)))
                drawCircle(Color.Black.copy(alpha = 1 - brightness))
                val radius = this.size.minDimension / 2
                val angle = Math.toRadians(hue.toDouble())
                val marker = Offset(
                    center.x + (cos(angle) * saturation * radius).toFloat(),
                    center.y + (sin(angle) * saturation * radius).toFloat()
                )
                drawCircle(Color.White, 10.dp.toPx(), marker, style = Stroke(3.dp.toPx()))
                drawCircle(Color.Black, 12.dp.toPx(), marker, style = Stroke(1.dp.toPx()))
            }
        }
        Text("Brightness", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = brightness, onValueChange = { brightness = it }, valueRange = 0f..1f,
            modifier = Modifier.semantics { contentDescription = "Brightness ${(brightness * 100).toInt()} percent" }
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(48.dp).background(Color(picked), CircleShape).border(1.dp, Color.Gray, CircleShape)
                    .semantics { contentDescription = "Chosen colour preview" }
            )
            Body("Preview")
        }
        DialogSave("Use this colour") { choose(Color(picked).toArgb()) }
    }
}
