package com.example.weanit

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlin.math.*

private const val COURSE_WIDTH = 420f
private const val COURSE_HEIGHT = 240f
private const val METRE = 7.2f
private const val START_X = 80f
private val SnowWhite = Color(0xFFF4FCFF)
private val PaleIce = Color(0xFFD5EEF7)
private val Pine = Color(0xFF306571)
private val Navy = Color(0xFF152E42)
private val Wood = Color(0xFF926143)
private val Orange = Color(0xFFF5A63C)

internal class PenguinViewport(pixelWidth: Float, pixelHeight: Float) {
    val scale = minOf(pixelWidth / COURSE_WIDTH, pixelHeight / COURSE_HEIGHT).coerceAtLeast(.01f)
    val width = pixelWidth / scale
    val height = pixelHeight / scale
    val ground = height * .80f
    val aimPivot = Offset(START_X - 27f, ground - 12f)
}

private fun launchCup(x: Float, ground: Float, angle: Float): Offset {
    val radians = Math.toRadians(angle.toDouble())
    return Offset(x - 27f + cos(radians).toFloat() * 33f, ground - 12f - sin(radians).toFloat() * 33f)
}

@Composable
internal fun PenguinFlingPreview(modifier: Modifier) {
    SnowCourse(modifier.clip(MaterialTheme.shapes.large), 0f, 11f, -15f, 0f, false, false, false, false, 40f, null)
}

@Composable
internal fun SnowCourse(
    modifier: Modifier, metres: Float, height: Float, pitch: Float, animation: Float,
    landed: Boolean, splashing: Boolean, aiming: Boolean, inFlight: Boolean, aim: Float, finishCentimetres: Int?, peakHeight: Float = 0f, boostWind: Boolean = false
) {
    // a11y: game play area
    Canvas(modifier) {
        val view = PenguinViewport(size.width, size.height)
        val worldWidth = view.width
        val worldHeight = view.height
        val ground = view.ground
        scale(view.scale, pivot = Offset.Zero) {
            val camera = (metres * METRE - worldWidth * .16f).coerceAtLeast(0f)
            drawRect(Brush.verticalGradient(listOf(Color(0xFF3282BD), Color(0xFFAEE4F4), SnowWhite),
                endY = ground), size = Size(worldWidth, worldHeight))
            val moon = Offset(worldWidth * .83f - camera * .052f, ground * .24f)
            drawCircle(Brush.radialGradient(
                listOf(Color(0x70F2FAFF), Color.Transparent), moon, 43f
            ), 43f, moon)
            drawCircle(Color(0xFFF2FAFF), 22f, moon)
            drawCircle(Color(0xFFD5E8F6), 5f, moon + Offset(-8f, -4f))
            drawCircle(Color(0xFFDDEEF9), 3.5f, moon + Offset(6f, 5f))
            mountains(camera * .08f, worldWidth, ground - 57f, Color(0xFF6BA3C2), Color(0xFFE0F4FC))
            mountains(camera * .15f + 36f, worldWidth, ground - 24f, Color(0xFF93BFD3), Color(0xFFEAF9FF))
            val treeOffset = camera * .32f
            val firstTree = floor(treeOffset / 108f).toInt() - 1
            val lastTree = ceil((treeOffset + worldWidth) / 108f).toInt() + 1
            for (i in firstTree..lastTree) {
                val x = i * 108f - treeOffset
                pine(x, ground - 9f, .7f + Math.floorMod(i, 3) * .12f)
                pine(x + 26f, ground - 5f, .44f)
            }
            drawRect(Brush.verticalGradient(listOf(SnowWhite, PaleIce), startY = ground, endY = worldHeight),
                topLeft = Offset(0f, ground), size = Size(worldWidth, worldHeight - ground))
            repeat(16) { index ->
                val x = ((index * 113f - camera) % worldWidth + worldWidth) % worldWidth
                drawOval(Color(0xFFACD5E7).copy(alpha = .52f), Offset(x, ground + 8f + index * 7 % 35),
                    Size(10f + index % 4 * 8f, 2.4f))
            }
            repeat(14) { index ->
                val x = ((index * 59f - camera * .35f) % worldWidth + worldWidth) % worldWidth
                drawCircle(SnowWhite.copy(alpha = .58f), 1f + index % 3 * .5f, Offset(x, 17f + index * 41 % 160))
            }
            val finishMetres = finishCentimetres?.div(100f)
            for (landmark in 1..19) {
                val x = START_X + (landmark * 23f + landmark * 13 % 9) * METRE - camera
                if (x !in -45f..(worldWidth + 35f)) continue
                when (landmark % 4) {
                    1 -> snowman(x, ground - 2f)
                    2 -> igloo(x, ground)
                    3 -> polarBear(x, ground - 2f)
                    else -> pine(x, ground, 1.25f)
                }
            }
            val launchX = START_X - camera
            if (launchX > -45f) catapult(launchX, ground, aim, if (inFlight || landed) animation else null)

            val x = START_X + metres * METRE - camera
            if (landed) {
                val t = if (splashing) animation.coerceAtMost(.7f) else .7f
                val depth = (t / .24f).coerceAtMost(1f)
                val centre = Offset(x, ground - 28f + depth * 29f)
                clipRect(bottom = ground + 3f) {
                    rotate(90f, pivot = centre) { donny(centre, 0f, flying = false) }
                }
                drawOval(SnowWhite, Offset(x - 20f, ground + 1f), Size(40f, 9f))
                if (splashing) repeat(13) { index ->
                    val spread = (index - 6) * 12f
                    val y = ground - (30f + index % 4 * 18f) * t + 96f * t * t
                    drawCircle(if (index % 3 == 0) PaleIce else SnowWhite, 2f + index % 4, Offset(x + spread * t, y))
                }
            } else {
                val cup = launchCup(launchX, ground, aim)
                val apexScale = (ground - 68f).coerceAtLeast(38f) / maxOf(120f, peakHeight)
                val airY = ground - 28f - height * apexScale
                val blend = (animation / .28f).coerceIn(0f, 1f)
                val centre = if (inFlight) {
                    Offset(cup.x + (x - cup.x) * blend, (cup.y - 6f) + (airY - (cup.y - 6f)) * blend)
                } else cup - Offset(0f, 6f)
                rotate(pitch, pivot = centre) {
                    if (boostWind) drawBoostSmoke(centre, animation)
                    donny(centre, animation, flying = inFlight)
                }
                if (aiming) {
                    val aimVector = cup - view.aimPivot
                    val guideStart = cup + aimVector * .8f
                    val guideEnd = cup + aimVector * 2.65f
                    drawLine(Color(0xFF175C87), guideStart, guideEnd, 2.4f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)))
                    drawCircle(Color(0xFF175C87), 4f, guideEnd)
                }
            }
            if (landed && finishCentimetres != null && finishMetres != null) {
                val finishX = START_X + finishMetres * METRE - camera + 106f
                scale(3f, pivot = Offset(finishX, ground + 6f)) {
                    finishSign(finishX, ground + 6f, penguinDistance(finishCentimetres))
                }
            }
        }
    }
}

private fun DrawScope.mountains(offset: Float, width: Float, base: Float, mountain: Color, snow: Color) {
    val first = floor((offset - 70f) / 93f).toInt()
    val last = ceil((offset + width + 85f) / 93f).toInt()
    for (i in first..last) {
        val x = i * 93f - offset - 18f
        val peak = base - 44f - Math.floorMod(i * 23, 37)
        drawPath(Path().apply {
            moveTo(x - 65f, base); lineTo(x, peak); lineTo(x + 69f, base); close()
        }, mountain)
        drawPath(Path().apply {
            moveTo(x - 23f, peak + (base - peak) * .36f); lineTo(x, peak)
            lineTo(x + 28f, peak + (base - peak) * .40f)
            lineTo(x + 12f, peak + (base - peak) * .31f); lineTo(x + 3f, peak + (base - peak) * .44f)
            lineTo(x - 8f, peak + (base - peak) * .27f); close()
        }, snow)
    }
}

private fun DrawScope.pine(x: Float, y: Float, size: Float) {
    val base = Offset(x, y)
    drawLine(Wood, base, base - Offset(0f, 30f * size), 4f * size)
    for (tier in 2 downTo 0) {
        val top = y - (52f - tier * 11f) * size
        val span = (10f + tier * 4) * size
        val skirt = top + 23f * size
        drawPath(Path().apply { moveTo(x, top); lineTo(x + span, skirt); lineTo(x - span, skirt); close() }, Pine)
        drawPath(Path().apply {
            moveTo(x, top); lineTo(x + span * .58f, top + 13f * size)
            lineTo(x + span * .10f, top + 10f * size)
            lineTo(x - span * .54f, top + 14f * size); close()
        }, PaleIce)
    }
}

private fun DrawScope.finishSign(x: Float, ground: Float, label: String) {
    val width = 56f
    val top = ground - 44f
    drawLine(Color(0xFF684C3D), Offset(x, top + 11), Offset(x, ground), 5.5f)
    val origin = Offset(x - width / 2, top)
    drawRoundRect(Color(0xFF513F3C), origin, Size(width, 22f), CornerRadius(4f))
    drawRoundRect(Color(0xFFBA633D), origin + Offset(1f,1f), Size(width - 2, 19f), CornerRadius(3f))
    drawRoundRect(SnowWhite, origin - Offset(0f,2f), Size(width, 5f), CornerRadius(2.5f))
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 10.5f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    drawContext.canvas.nativeCanvas.drawText(label, x, top + 15f, paint)
}

private fun DrawScope.catapult(x: Float, ground: Float, aim: Float, launched: Float?) {
    drawOval(Color(0xFFAACEDD), Offset(x - 47f, ground + 3f), Size(65f, 8f))
    drawRoundRect(Wood, Offset(x - 51f, ground - 1f), Size(59f, 8f), CornerRadius(3f))
    drawCircle(Color(0xFF624635), 6f, Offset(x - 38f, ground + 6f))
    drawCircle(Color(0xFF624635), 6f, Offset(x - 6f, ground + 6f))
    val pivot = Offset(x - 27f, ground - 12f)
    drawLine(Wood, Offset(x - 43f, ground), pivot, 5f)
    drawLine(Wood, Offset(x - 11f, ground), pivot, 5f)
    val cup = launchCup(x, ground, aim)
    val recoil = if (launched != null) (-30f * (1f - launched / .35f)).coerceAtMost(0f) else 0f
    rotate(recoil, pivot = pivot) {
        drawLine(Color(0xFF503C33), pivot - Offset(12f, -6f), cup, 6f, StrokeCap.Round)
        drawLine(Color(0xFFC58A59), pivot - Offset(12f, -5f), cup - Offset(0f,1f), 2f, StrokeCap.Round)
        drawArc(Wood, 0f, 180f, false, cup - Offset(11f, 5f), Size(22f, 11f), style = Stroke(4f))
    }
    drawCircle(Color(0xFFFFC980), 3f, pivot)
}

private fun DrawScope.drawBoostSmoke(centre: Offset, animation: Float) {
    translate(centre.x, centre.y) {
        repeat(11) { index ->
            val age = (animation * 2.6f + index / 11f) % 1f
            val drift = sin(index * 2.4f + age * 3.2f) * (4f + age * 9f)
            val puff = Offset(-9f - age * 52f, drift - age * 5f)
            val radius = 5f + age * 10f
            val density = (1f - age) * .72f
            drawCircle(
                Brush.radialGradient(
                    0f to Color(0xFFF75358).copy(alpha = density),
                    .58f to Color(0xFFC92842).copy(alpha = density * .56f),
                    1f to Color.Transparent,
                    center = puff,
                    radius = radius
                ),
                radius = radius,
                center = puff
            )
        }
    }
}

private fun DrawScope.donny(centre: Offset, t: Float, flying: Boolean) {
    translate(centre.x, centre.y) {
        val wind = if (flying) sin(t * 36f) * 4f else 0f
        val kick = if (flying) sin(t * 28f) * 3f else 0f
        drawOval(Orange, Offset(-19f, 4f + kick), Size(11f, 5f))
        drawOval(Color(0xFFFFC263), Offset(-18f, 8f - kick), Size(11f, 5f))
        drawOval(Brush.linearGradient(listOf(Color(0xFF405B6C), Navy, Color(0xFF0C2031)),
            Offset(-11f, -12f), Offset(7f, 12f)), Offset(-15f, -11f), Size(27f, 23f))
        drawOval(SnowWhite, Offset(-10f, -2f), Size(21f, 13f))
        drawOval(Navy, Offset(0f, -16f), Size(23f, 23f))
        drawOval(SnowWhite, Offset(9f, -11f), Size(13f, 15f))
        drawCircle(Navy, 3.1f, Offset(17f, -6f))
        drawCircle(Color.White, .9f, Offset(18f, -7f))
        drawOval(Orange, Offset(19f, -2f), Size(9f, 6f))
        drawLine(Color(0xFFB06C32), Offset(22f, 1.5f), Offset(27f, 1.5f), .8f)
        rotate(-11f + kick * 4, pivot = Offset(0f,1f)) {
            drawOval(Color(0xFF28465C), Offset(-13f, -1f), Size(16f, 7f))
        }
        drawPath(Path().apply {
            moveTo(2f, -14f); lineTo(21f, -15f)
            cubicTo(16f, -27f, 7f, -31f, -1f, -24f)
            cubicTo(-7f, -20f + wind, -15f, -23f + wind, -18f, -17f + wind)
            cubicTo(-6f, -18f + wind, -3f, -18f, 2f, -14f); close()
        }, Brush.horizontalGradient(listOf(Color(0xFFB62F46), Color(0xFFF36465)), startX = -18f, endX = 21f))
        drawRoundRect(SnowWhite, Offset(1f,-17f), Size(21f,5f), CornerRadius(2.6f))
        drawCircle(SnowWhite, 3.7f, Offset(-17f,-17f + wind))
    }
}

private fun DrawScope.snowman(x: Float, y: Float) {
    drawCircle(Color(0xFFB8DCEB), 10f, Offset(x, y - 8f))
    drawCircle(SnowWhite, 9f, Offset(x - 1f, y - 9f))
    drawCircle(SnowWhite, 7f, Offset(x + 1f, y - 21f))
    drawLine(Color(0xFFDB5766), Offset(x - 6f, y - 16f), Offset(x + 7f, y - 16f), 3f)
    drawLine(Color(0xFFDB5766), Offset(x + 5f, y - 16f), Offset(x + 8f, y - 11f), 2.4f)
    drawCircle(Navy, 1f, Offset(x + 2f, y - 23f))
    drawLine(Orange, Offset(x + 4f, y - 21f), Offset(x + 11f, y - 20f), 2f, StrokeCap.Round)
    drawLine(Wood, Offset(x - 8f, y - 11f), Offset(x - 14f, y - 18f), 1.6f)
}

private fun DrawScope.polarBear(x: Float, y: Float) {
    val coat = Color(0xFFFFFBF0)
    drawOval(Color(0xFFB7D8E6), Offset(x - 16f, y - 1f), Size(40f,5f))
    drawOval(coat, Offset(x - 16f, y - 19f), Size(30f,18f))
    drawRoundRect(coat, Offset(x - 13f, y - 9f), Size(8f, 11f), CornerRadius(3f))
    drawRoundRect(coat, Offset(x + 5f, y - 9f), Size(8f, 11f), CornerRadius(3f))
    drawCircle(coat, 9f, Offset(x + 13f,y - 14f))
    drawCircle(coat, 3.4f, Offset(x + 10f,y - 22f))
    drawOval(coat, Offset(x + 16f,y - 17f), Size(9f,8f))
    drawCircle(Navy, 1.3f, Offset(x + 16f,y - 16f))
    drawCircle(Navy, 1.7f, Offset(x + 24f,y - 14f))
}

private fun DrawScope.igloo(x: Float, y: Float) {
    drawArc(Color(0xFFDAF1F9), 180f, 180f, true, Offset(x - 17f, y - 22f), Size(34f,44f))
    drawArc(Color(0xFF719CB2), 180f, 180f, true, Offset(x+1f, y-11f), Size(15f,22f))
    drawLine(Color(0xFFA9CEDF), Offset(x - 14f,y-11f), Offset(x + 10f,y-11f), .9f)
    drawLine(Color(0xFFA9CEDF), Offset(x-5f,y-21f), Offset(x-5f,y-11f), .9f)
}

