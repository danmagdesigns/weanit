package com.example.weanit

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlin.math.*

internal val NightPanel = Color(0xF01B202B)
internal val NightAmber = Color(0xFFFFBF72)
internal val NightText = Color(0xFFF3E9DC)
private val BrakeRed = Color(0xFFFF5754)
private val TrafficPaint = listOf(Color(0xFF65717B), Color(0xFF804F4C), Color(0xFFA3A49B), Color(0xFF655873))
private const val HORIZON = 261f
private const val NEAR_CLIP_DEPTH = -4f
private const val CAR_NEAR_CLIP = -8f
private const val CAMERA_DISTANCE = 15f
private const val EYE_HEIGHT = 124f
private const val LANE_WIDTH = 168f
private const val DASHBOARD = 414f
private const val WIDTH = 360f
private const val HEIGHT = 560f

@Composable
internal fun NightShiftPreview(modifier: Modifier) {
    val preview = androidx.compose.runtime.remember {
        NightDrive().apply {
            traffic += NightTraffic(0, 34f, 0)
            traffic += NightTraffic(2, 54f, 1)
        }
    }
    NightRoad(modifier.clip(MaterialTheme.shapes.large), preview, { 0 }, { 0f }, preview = true)
}

@Composable
internal fun NightRoad(
    modifier: Modifier, drive: NightDrive, readFrame: () -> Int, wheel: () -> Float, preview: Boolean = false
) {
    // a11y: game play area, described with steering actions where it is used
    Canvas(modifier) {
        val frame = readFrame()
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val sx = size.width / WIDTH
        val sy = size.height / HEIGHT
        val steering = wheel()
        scale(sx, sy, pivot = Offset.Zero) {
            val view = RoadView(drive.playerLane)
            drawRect(Brush.verticalGradient(
                listOf(Color(0xFF101628), Color(0xFF393B51), Color(0xFF67595E)), endY = HORIZON + 46f
            ), size = Size(WIDTH, HEIGHT))
            drawCircle(Color(0xFFDCDBCF), 11f, Offset(279f, 52f))
            skyline(drive.metres, view.centre)
            val vanishingPoint = Offset(view.centre, HORIZON)
            val nearLeft = view.project(0f, NEAR_CLIP_DEPTH)
            val nearRight = view.project(3f, NEAR_CLIP_DEPTH)
            drawRect(Color(0xFF242834), Offset(0f, HORIZON), Size(WIDTH, DASHBOARD - HORIZON + 28))
            quad(vanishingPoint, vanishingPoint, nearRight, nearLeft, Color(0xFF303440))
            quad(vanishingPoint, vanishingPoint, view.project(2.86f, NEAR_CLIP_DEPTH),
                view.project(.14f, NEAR_CLIP_DEPTH), Color(0xFF2B2E39))
            drawLine(Color(0xFF726B62), vanishingPoint, nearLeft, 1.35f)
            drawLine(Color(0xFF726B62), vanishingPoint, nearRight, 1.35f)

            val stripes = drive.metres % 12f
            for (i in 15 downTo 0) {
                val z = i * 12f - stripes
                if (z + 4.5f < NEAR_CLIP_DEPTH) continue
                val start = z.coerceAtLeast(NEAR_CLIP_DEPTH)
                val end = (z + 4.5f).coerceAtLeast(NEAR_CLIP_DEPTH)
                for (lane in 1..2) {
                    val x = lane.toFloat()
                    quad(view.project(x - .019f, end), view.project(x + .019f, end),
                        view.project(x + .019f, start), view.project(x - .019f, start), Color(0xFFD7CDBB))
                }
            }
            val lights = drive.metres % 23f
            for (i in 5 downTo 0) {
                val depth = i * 23f - lights
                if (depth < 0f) continue
                lamp(view, -.18f, depth, true)
                lamp(view, 3.18f, depth, false)
            }
            drive.traffic.sortedByDescending { it.depth }.forEach { car ->
                if (car.depth in CAR_NEAR_CLIP..NIGHT_SHIFT_VIEW_DISTANCE) trafficCar(view, car)
            }
            for (i in 0..25) {
                val x = (i * 89f + frame * .8f) % WIDTH
                val y = (i * 53f + frame * (3.8f + i % 3)) % DASHBOARD
                drawLine(Color(0xFFABC5DA).copy(alpha = .10f + i % 4 * .05f),
                    Offset(x, y), Offset(x - 4f, y + 11f + i % 3 * 4), .85f)
            }
            mirror()
            cockpit(steering, if (preview) 0f else drive.speedProgress, (sx / sy).coerceIn(.38f, 2f))
            if (drive.crashed) {
                drawRect(Color(0x31FF4540), size = Size(WIDTH, HEIGHT))
                drawLine(BrakeRed.copy(alpha = .55f), Offset(0f, 3f), Offset(WIDTH, 3f), 5f)
            }
        }
    }
}

internal class RoadView(private val driver: Float) {
    val centre = WIDTH * .5f + (1f - driver) * 15f

    fun depthScale(depth: Float): Float =
        CAMERA_DISTANCE / (CAMERA_DISTANCE + depth.coerceAtLeast(CAR_NEAR_CLIP))

    fun project(lane: Float, depth: Float): Offset {
        val w = depthScale(depth)
        return Offset(centre + (lane - driver - .5f) * LANE_WIDTH * w, HORIZON + EYE_HEIGHT * w)
    }
}

private fun DrawScope.quad(a: Offset, b: Offset, c: Offset, d: Offset, tint: Color) {
    drawPath(Path().apply { moveTo(a.x,a.y); lineTo(b.x,b.y); lineTo(c.x,c.y); lineTo(d.x,d.y); close() }, tint)
}

private fun DrawScope.skyline(distance: Float, centre: Float) {
    val scroll = distance * .055f + centre * .35f
    val first = floor(scroll / 27f).toInt() - 1
    for (i in first..first + 16) {
        val x = i * 27f - scroll
        val height = 14f + Math.floorMod(i * 13, 49)
        drawRect(Color(0xFF202535), Offset(x, HORIZON - height), Size(23f, height + 5))
        for (window in 0..3) {
            val y = HORIZON - height + 7 + window * 7
            if (y > HORIZON - 3 || (window + i) % 3 == 0) continue
            drawRect(NightAmber.copy(alpha = .21f), Offset(x + 5, y), Size(3f, 2f))
            drawRect(NightAmber.copy(alpha = .12f), Offset(x + 15, y), Size(3f, 2f))
        }
    }
}

private fun DrawScope.lamp(view: RoadView, lane: Float, depth: Float, left: Boolean) {
    val base = view.project(lane, depth)
    val k = view.depthScale(depth)
    val direction = if (left) 1f else -1f
    val top = base - Offset(0f, 156f * k)
    val head = top + Offset(direction * 19f * k, -3f * k)
    drawOval(NightAmber.copy(alpha = .13f), base - Offset(17f * k, 5f * k), Size(34f * k, 13f * k))
    drawLine(Color(0xFF242536), base, top, 3.5f * k)
    drawLine(Color(0xFF242536), top, head, 3f * k)
    drawCircle(Brush.radialGradient(listOf(NightAmber.copy(alpha = .46f), Color.Transparent), head, 18f * k),
        18f * k, head)
    drawCircle(NightAmber, 2.8f * k, head)
}

private fun DrawScope.trafficCar(view: RoadView, car: NightTraffic) {
    val lane = car.lane + .5f
    val rear = car.depth
    val front = rear + 5.8f
    val paint = TrafficPaint[car.paint]
    val shadow = lerp(paint, Color(0xFF10131E), .65f)
    val highlight = lerp(paint, Color(0xFFE9D7B6), .28f)
    val glass = Color(0xFF202F40)
    val trim = Color(0xFF171923)
    fun point(offset: Float, depth: Float, height: Float): Offset {
        val ground = view.project(lane + offset, depth)
        return ground - Offset(0f, height * view.depthScale(depth))
    }

    val rearCentre = point(0f, rear, 0f)
    val k = view.depthScale(rear)
    drawOval(BrakeRed.copy(alpha = .23f), rearCentre - Offset(48f * k, -1f * k), Size(96f * k, 25f * k))

    val left = rearCentre.x >= view.centre
    val side = if (left) -.33f else .33f
    val innerSide = if (left) -.232f else .232f
    val wheelTint = Color(0xFF101521)
    fun tyre(treadSide: Float, axle: Float, showHub: Boolean) {
        val inside = treadSide * .63f
        fun circlePoint(offset: Float, angle: Double, radius: Float = 1f): Offset =
            point(offset, axle + cos(angle).toFloat() * .70f * radius, 13f + sin(angle).toFloat() * 13f * radius)
        fun sidewall(offset: Float, radius: Float): Path = Path().apply {
            for (step in 0..16) {
                val pos = circlePoint(offset, step * PI / 8.0, radius)
                if (step == 0) moveTo(pos.x, pos.y) else lineTo(pos.x, pos.y)
            }
            close()
        }
        drawPath(sidewall(inside, 1f), wheelTint)
        for (step in 0 until 16) {
            val angle = step * PI / 8.0
            val next = (step + 1) * PI / 8.0
            quad(circlePoint(inside, angle), circlePoint(treadSide, angle),
                circlePoint(treadSide, next), circlePoint(inside, next), wheelTint)
        }
        drawPath(sidewall(treadSide, 1f), wheelTint)
        if (showHub) drawPath(sidewall(treadSide, .47f), Color(0xFF53606D))
    }
    tyre(-side, rear + .94f, false)
    tyre(side, rear + .94f, true)
    tyre(side, front - 1.05f, true)

    quad(point(side, rear, 13f), point(side, front, 13f),
        point(side, front, 53f), point(side, rear, 53f), shadow)
    quad(point(-.33f, rear, 53f), point(.33f, rear, 53f),
        point(.33f, front, 53f), point(-.33f, front, 53f), paint)
    val roofRear = rear + 1.45f
    val roofFront = front - 1.45f
    quad(point(side, rear + .75f, 53f), point(side, front - .7f, 53f),
        point(innerSide, roofFront, 92f), point(innerSide, roofRear, 92f), shadow)
    quad(point(side * .94f, rear + 1.28f, 59f), point(side * .94f, front - 1.23f, 59f),
        point(innerSide, roofFront - .10f, 87f), point(innerSide, roofRear + .14f, 87f), glass)
    val doorPillar = (rear + front) / 2
    drawLine(trim, point(side * .94f, doorPillar, 58f), point(innerSide, doorPillar, 88f),
        (2.7f * view.depthScale(doorPillar)).coerceAtLeast(.5f))
    quad(point(-.232f, roofRear, 92f), point(.232f, roofRear, 92f),
        point(.232f, roofFront, 92f), point(-.232f, roofFront, 92f), highlight)
    quad(point(-.30f, rear + .75f, 54f), point(.30f, rear + .75f, 54f),
        point(.218f, roofRear, 86f), point(-.218f, roofRear, 86f), glass)

    quad(point(-.33f, rear, 10f), point(.33f, rear, 10f),
        point(.33f, rear, 53f), point(-.33f, rear, 53f), paint)
    quad(point(-.33f, rear, 10f), point(.33f, rear, 10f),
        point(.33f, rear, 20f), point(-.33f, rear, 20f), trim)
    for (light in listOf(-.30f, .15f)) {
        quad(point(light, rear, 33f), point(light + .15f, rear, 33f),
            point(light + .15f, rear, 43f), point(light, rear, 43f), BrakeRed)
    }
    quad(point(-.082f, rear, 25f), point(.082f, rear, 25f),
        point(.082f, rear, 33f), point(-.082f, rear, 33f), NightAmber.copy(alpha = .75f))
}

private fun DrawScope.mirror() {
    drawLine(Color(0xFF0D131F), Offset(152f, 0f), Offset(152f, 27f), 8f)
    drawRoundRect(Color(0xFF0D131F), Offset(98f, 22f), Size(111f, 32f), CornerRadius(11f))
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF3D4556), Color(0xFF151B28)),
        startY = 25f, endY = 51f), Offset(103f, 26f), Size(101f, 24f), CornerRadius(8f))
}

private fun DrawScope.cockpit(steering: Float, speedProgress: Float, ratio: Float) {
    val body = Path().apply {
        moveTo(0f, 442f); quadraticTo(84f, 420f, 187f, 423f)
        cubicTo(255f, 405f, 303f, 409f, WIDTH, 435f)
        lineTo(WIDTH, HEIGHT); lineTo(0f, HEIGHT); close()
    }
    drawPath(body, Brush.verticalGradient(listOf(Color(0xFF383B47), Color(0xFF191B26), Color(0xFF0B101A)),
        startY = 418f, endY = HEIGHT))
    drawPath(body, Color(0xFF53515B), style = Stroke(1.4f))
    quad(Offset(0f, 0f), Offset(14f, 0f), Offset(38f, 428f), Offset(0f, 449f), Color(0xFF121722))
    quad(Offset(WIDTH - 14f, 0f), Offset(WIDTH, 0f), Offset(WIDTH, 449f), Offset(WIDTH - 38f, 428f), Color(0xFF121722))
    drawRoundRect(Color(0xFF101521), Offset(214f, 431f), Size(109f, 49f), CornerRadius(13f))
    gauge(Offset(245f, 453f), 17f, speedProgress)
    gauge(Offset(291f, 453f), 17f, .12f + speedProgress * .69f)
    drawRoundRect(Color(0xFF101521), Offset(37f, 467f), Size(125f, 38f), CornerRadius(6f))
    for (i in 0..6) drawLine(Color(0xFF404453), Offset(46f + i * 14f, 476f), Offset(46f + i * 14f, 493f), 3f)
    val wheel = Offset(269f, 505f)
    scale(.90f, ratio * .90f, pivot = wheel) {
        rotate(steering, pivot = wheel) {
            drawCircle(Color(0xFF080C14).copy(alpha = .6f), 49f, wheel + Offset(2f, 4f), style = Stroke(14f))
            drawCircle(Color(0xFF2C303A), 46f, wheel, style = Stroke(13f))
            drawArc(Color(0xFF555764), 189f, 154f, false, wheel - Offset(46f, 46f), Size(92f,92f), style = Stroke(2.2f))
            drawLine(Color(0xFF242833), wheel - Offset(39f, 0f), wheel + Offset(39f, 0f), 10f)
            drawLine(Color(0xFF242833), wheel, wheel + Offset(0f, 39f), 10f)
            drawCircle(Color(0xFF383D48), 14f, wheel)
            drawCircle(Color(0xFF777A7A), 4f, wheel)
            drawRoundRect(NightAmber, wheel - Offset(3f, 52f), Size(6f, 12f), CornerRadius(2f))
        }
    }
}

private fun DrawScope.gauge(centre: Offset, radius: Float, progress: Float) {
    drawCircle(Color(0xFF252C3C), radius, centre, style = Stroke(2f))
    drawArc(NightAmber.copy(alpha = .7f), 180f, 180f, false,
        centre - Offset(radius - 3f, radius - 3f), Size((radius - 3) * 2, (radius - 3) * 2), style = Stroke(1.4f))
    val angle = Math.toRadians(180.0 + 180.0 * progress.coerceIn(0f, 1f))
    drawLine(BrakeRed, centre, centre + Offset(cos(angle).toFloat() * 11f, sin(angle).toFloat() * 11f), 1.6f)
    drawCircle(NightText, 2f, centre)
}

