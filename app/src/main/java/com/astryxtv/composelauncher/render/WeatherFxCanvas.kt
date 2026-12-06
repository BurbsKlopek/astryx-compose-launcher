package com.astryxtv.composelauncher.render

import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint as NativePaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.astryxtv.composelauncher.model.WeatherScene
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val F_PI = PI.toFloat()
private const val F_TAU = (2.0 * PI).toFloat()
private const val F_FRAC_PI_2 = (PI / 2.0).toFloat()
private const val F_FRAC_PI_3 = (PI / 3.0).toFloat()

data class WeatherFxParams(
    val scene: WeatherScene,
    val t: Float,
    val windKmh: Float,
    val humidity: Float,
    val motion: Boolean,
    val lightweight: Boolean,
    val overlayOnly: Boolean,
)

@Composable
fun WeatherFxOverlay(
    params: WeatherFxParams,
    modifier: Modifier = Modifier,
) {
    WeatherFxOverlay(
        scene = params.scene,
        windKmh = params.windKmh,
        humidity = params.humidity,
        motion = params.motion,
        lightweight = params.lightweight,
        overlayOnly = params.overlayOnly,
        timeProvider = { params.t },
        modifier = modifier,
    )
}

@Composable
fun WeatherFxOverlay(
    scene: WeatherScene,
    windKmh: Float,
    humidity: Float,
    motion: Boolean,
    lightweight: Boolean,
    overlayOnly: Boolean,
    timeProvider: () -> Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val d = density.coerceAtLeast(1f)
        val logicalRect = Rect(0f, 0f, size.width / d, size.height / d)
        val t = timeProvider()
        val params = WeatherFxParams(
            scene = scene,
            t = t,
            windKmh = windKmh,
            humidity = humidity,
            motion = motion,
            lightweight = lightweight,
            overlayOnly = overlayOnly,
        )
        withTransform({ scale(d, d, Offset.Zero) }) {
            drawWeatherEffects(logicalRect, params)
        }
    }
}

fun DrawScope.drawWeatherEffects(rect: Rect, p: WeatherFxParams): Boolean {
    val alphaScale = if (p.overlayOnly) 0.68f else 1.0f
    return when (p.scene) {
        WeatherScene.Rain -> {
            drawRainOrStorm(rect, p, isStorm = false, scale = alphaScale)
            true
        }
        WeatherScene.Storm -> {
            drawRainOrStorm(rect, p, isStorm = true, scale = alphaScale)
            true
        }
        WeatherScene.Snow -> {
            drawSnow(rect, p, alphaScale)
            true
        }
        WeatherScene.ClearDay -> {
            drawClearDay(rect, p, alphaScale)
            p.motion
        }
        WeatherScene.Golden -> {
            drawGoldenHour(rect, p, alphaScale)
            p.motion
        }
        WeatherScene.Cloudy -> {
            drawCloudy(rect, p, alphaScale)
            p.motion
        }
        WeatherScene.Fog -> {
            drawFog(rect, p, alphaScale)
            p.motion
        }
        WeatherScene.ClearNight, WeatherScene.LiveEarth -> {
            drawNightSky(rect, p, alphaScale)
            p.motion
        }
        else -> false
    }
}

private data class Vec3(val x: Float, val y: Float, val z: Float) {
    fun add(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    fun scale(s: Float) = Vec3(x * s, y * s, z * s)
    fun rotateEuler(rx: Float, ry: Float, rz: Float): Vec3 {
        val sx = sin(rx)
        val cx = cos(rx)
        val y1 = y * cx - z * sx
        val z1 = y * sx + z * cx

        val sy = sin(ry)
        val cy = cos(ry)
        val x2 = x * cy + z1 * sy
        val z2 = -x * sy + z1 * cy

        val sz = sin(rz)
        val cz = cos(rz)
        val x3 = x2 * cz - y1 * sz
        val y3 = x2 * sz + y1 * cz
        return Vec3(x3, y3, z2)
    }
}

private class Camera3D(t: Float, motion: Boolean) {
    private val swayX = if (motion) sin(t * 0.045f) * 0.015f else 0f
    private val swayY = if (motion) cos(t * 0.032f + 0.7f) * 0.009f else 0f
    private val focal = 1.35f

    fun project(pos: Vec3, rect: Rect): Pair<Offset, Float>? {
        if (pos.z <= 0.15f) return null
        val invZ = focal / pos.z
        val unit = rect.height.coerceAtLeast(1f) * 0.52f
        val sx = rect.center.x + (pos.x - swayX) * invZ * unit
        val sy = rect.center.y - (pos.y - swayY) * invZ * unit
        return Offset(sx, sy) to invZ
    }

    companion object {
        fun depthFog(z: Float, zNear: Float, zFar: Float): Float {
            val f = ((z - zNear) / (zFar - zNear).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
            return 1f - f * 0.82f
        }
    }
}

private fun hash11(nIn: Long): Float {
    var n = (nIn and 0xFFFF_FFFFL)
    n = ((n * 747_796_405L) + 2_891_336_453L) and 0xFFFF_FFFFL
    val shift = ((n ushr 28) + 4L).toInt()
    val word = (((n ushr shift) xor n) * 277_803_737L) and 0xFFFF_FFFFL
    val res = (word ushr 22) xor word
    return (res and 0x00FF_FFFFL).toFloat() / 16_777_215f
}

private fun hash21(idx: Long): Pair<Float, Float> =
    hash11((idx * 1_664_525L + 1L) and 0xFFFF_FFFFL) to
        hash11((idx * 2_269_547L + 97L) and 0xFFFF_FFFFL)

private fun remEuclid(a: Float, b: Float): Float {
    val r = a % b
    return if (r < 0f) r + b else r
}

private fun fract(x: Float): Float = x - floor(x)

private fun rgba(r: Int, g: Int, b: Int, a: Int, scale: Float): Color {
    val sa = (a.toFloat() * scale).coerceIn(0f, 255f).toInt()
    return Color(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255), sa)
}

private fun lerpCol(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    val inv = 1f - k
    return Color(
        red = (a.red * inv + b.red * k).coerceIn(0f, 1f),
        green = (a.green * inv + b.green * k).coerceIn(0f, 1f),
        blue = (a.blue * inv + b.blue * k).coerceIn(0f, 1f),
        alpha = (a.alpha * inv + b.alpha * k).coerceIn(0f, 1f),
    )
}

private fun windGust(t: Float, windKmh: Float): Float {
    val base = (windKmh / 35f).coerceIn(0.25f, 2.2f)
    val surge = 0.72f +
        0.22f * sin(t * 0.09f) +
        0.14f * sin(t * 0.28f + 1.3f) +
        0.08f * cos(t * 0.65f + 2.7f)
    return base * surge
}

private val sharedVertexPaint = NativePaint(NativePaint.ANTI_ALIAS_FLAG)
private var scratchVerts = FloatArray(512)
private var scratchCols = IntArray(256)
private var scratchIndices = ShortArray(768)
private val QUAD_INDICES = shortArrayOf(0, 1, 2, 0, 2, 3)
private val CLOUD_ORDER_COMPACT = intArrayOf(0, 1, 2)
private val CLOUD_ORDER_FULL = intArrayOf(3, 0, 4, 1, 2)
private val LIGHT_SHAFT_INDICES = shortArrayOf(
    0, 1, 4, 0, 4, 3,
    1, 2, 5, 1, 5, 4,
    3, 4, 7, 3, 7, 6,
    4, 5, 8, 4, 8, 7,
)

private fun ensureScratch(vertFloats: Int, vertCount: Int, idxCount: Int) {
    if (scratchVerts.size < vertFloats) scratchVerts = FloatArray(vertFloats)
    if (scratchCols.size < vertCount) scratchCols = IntArray(vertCount)
    if (scratchIndices.size < idxCount) scratchIndices = ShortArray(idxCount)
}

private fun DrawScope.drawTriangleMesh(
    verts: FloatArray,
    colors: IntArray,
    indices: ShortArray,
    vertFloatCount: Int = verts.size,
    indexCount: Int = indices.size,
) {
    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            vertFloatCount,
            verts,
            0,
            null,
            0,
            colors,
            0,
            indices,
            0,
            indexCount,
            sharedVertexPaint,
        )
    }
}

private fun DrawScope.drawRadialGlow(
    center: Offset,
    rx: Float,
    ry: Float,
    inner: Color,
    segs: Int,
) {
    if (inner.alpha <= 0f || rx <= 0.5f || ry <= 0.5f) return
    val outerArgb = inner.copy(alpha = 0f).toArgb()
    val innerArgb = inner.toArgb()
    val vCount = segs + 1
    val vFloats = vCount * 2
    val iCount = segs * 3
    ensureScratch(vFloats, vCount, iCount)
    val verts = scratchVerts
    val cols = scratchCols
    val indices = scratchIndices
    verts[0] = center.x
    verts[1] = center.y
    cols[0] = innerArgb
    val invSegs = F_TAU / segs.toFloat()
    for (i in 0 until segs) {
        val ang = i.toFloat() * invSegs
        verts[(i + 1) * 2] = center.x + cos(ang) * rx
        verts[(i + 1) * 2 + 1] = center.y + sin(ang) * ry
        cols[i + 1] = outerArgb
        val b = i * 3
        indices[b] = 0
        indices[b + 1] = (1 + i).toShort()
        indices[b + 2] = (1 + ((i + 1) % segs)).toShort()
    }
    drawTriangleMesh(verts, cols, indices, vFloats, iCount)
}

private fun DrawScope.draw3dShadedLobe(
    center: Offset,
    rx: Float,
    ry: Float,
    lightDir: Offset,
    litCol: Color,
    midCol: Color,
    shadowCol: Color,
    segs: Int,
) {
    if (rx <= 1f || ry <= 1f || (litCol.alpha <= 0f && midCol.alpha <= 0f && shadowCol.alpha <= 0f)) return
    val lenSq = lightDir.x * lightDir.x + lightDir.y * lightDir.y
    val ldx: Float
    val ldy: Float
    if (lenSq > 0.0001f) {
        val invLen = 1f / sqrt(lenSq)
        ldx = lightDir.x * invLen
        ldy = lightDir.y * invLen
    } else {
        ldx = -0.45f
        ldy = -0.89f
    }
    val vCount = 1 + segs * 2
    val vFloats = vCount * 2
    val iCount = segs * 9
    ensureScratch(vFloats, vCount, iCount)
    val verts = scratchVerts
    val cols = scratchCols
    val indices = scratchIndices
    verts[0] = center.x + ldx * rx * 0.24f
    verts[1] = center.y + ldy * ry * 0.24f
    cols[0] = litCol.toArgb()

    val invSegs = F_TAU / segs.toFloat()
    for (i in 0 until segs) {
        val ang = i.toFloat() * invSegs
        val nx = cos(ang)
        val ny = sin(ang)
        val ndotl = (nx * ldx + ny * ldy) * 0.5f + 0.5f
        val ringCol = if (ndotl > 0.55f) {
            lerpCol(midCol, litCol, (ndotl - 0.55f) / 0.45f * 0.55f)
        } else {
            lerpCol(shadowCol, midCol, ndotl / 0.55f)
        }
        val idxIn = 1 + i
        verts[idxIn * 2] = center.x + nx * rx * 0.62f
        verts[idxIn * 2 + 1] = center.y + ny * ry * 0.62f
        cols[idxIn] = ringCol.toArgb()

        val outerC = lerpCol(shadowCol, litCol, ndotl).copy(alpha = 0f)
        val idxOut = 1 + segs + i
        verts[idxOut * 2] = center.x + nx * rx
        verts[idxOut * 2 + 1] = center.y + ny * ry
        cols[idxOut] = outerC.toArgb()

        val next = (i + 1) % segs
        val i0 = idxIn.toShort()
        val i1 = (1 + next).toShort()
        val o0 = idxOut.toShort()
        val o1 = (1 + segs + next).toShort()
        val base = i * 9
        indices[base] = 0; indices[base + 1] = i0; indices[base + 2] = i1
        indices[base + 3] = i0; indices[base + 4] = o0; indices[base + 5] = o1
        indices[base + 6] = i0; indices[base + 7] = o1; indices[base + 8] = i1
    }
    drawTriangleMesh(verts, cols, indices, vFloats, iCount)
}

private data class CloudLobeSpec(
    val dx: Float,
    val dy: Float,
    val dz: Float,
    val rx: Float,
    val ry: Float,
    val isUpper: Boolean,
)

// Pre-sorted descending by dz (back-to-front) to eliminate per-frame sorting allocations
private val RAW_CLOUD_LOBES = listOf(
    CloudLobeSpec(-0.48f, -0.02f, 0.28f, 0.54f, 0.25f, false),
    CloudLobeSpec(0.46f, -0.04f, 0.22f, 0.52f, 0.24f, false),
    CloudLobeSpec(-0.26f, 0.08f, 0.05f, 0.44f, 0.28f, true),
    CloudLobeSpec(0.28f, 0.06f, -0.04f, 0.42f, 0.26f, true),
    CloudLobeSpec(0.0f, 0.14f, -0.14f, 0.56f, 0.34f, true),
)

private val RAW_CLOUD_LOBES_COMPACT = listOf(
    CloudLobeSpec(-0.42f, -0.02f, 0.24f, 0.46f, 0.21f, false),
    CloudLobeSpec(0.38f, 0.04f, 0.02f, 0.42f, 0.24f, true),
    CloudLobeSpec(0.0f, 0.12f, -0.14f, 0.50f, 0.28f, true),
)

private fun DrawScope.draw3dCloudVolume(
    cam: Camera3D,
    rect: Rect,
    pos3: Vec3,
    scale3: Float,
    lightDir: Offset,
    topCol: Color,
    midCol: Color,
    bellyCol: Color,
    segs: Int,
    compact: Boolean = false,
) {
    val lobes = if (compact) RAW_CLOUD_LOBES_COMPACT else RAW_CLOUD_LOBES
    val unit = rect.height.coerceAtLeast(1f) * 0.52f
    for (idx in lobes.indices) {
        val lobe = lobes[idx]
        val wp = Vec3(pos3.x + lobe.dx * scale3, pos3.y + lobe.dy * scale3, pos3.z + lobe.dz * scale3)
        val proj = cam.project(wp, rect) ?: continue
        val (sc, invZ) = proj
        val rx = lobe.rx * scale3 * invZ * unit
        val ry = lobe.ry * scale3 * invZ * unit
        if (sc.x + rx < rect.left - 80f ||
            sc.x - rx > rect.right + 80f ||
            sc.y + ry < rect.top - 80f ||
            sc.y - ry > rect.bottom + 80f
        ) continue
        if (lobe.isUpper) {
            draw3dShadedLobe(sc, rx, ry, lightDir, topCol, midCol, bellyCol, segs)
        } else {
            draw3dShadedLobe(sc, rx, ry, lightDir, midCol, bellyCol, bellyCol, segs)
        }
    }
}

private fun DrawScope.draw3dDendriticSnowflake(
    cam: Camera3D,
    rect: Rect,
    pos3: Vec3,
    rot: Vec3,
    radius3: Float,
    col: Color,
) {
    if (col.alpha <= 0f) return
    val (_, invZ) = cam.project(pos3, rect) ?: return
    val center2d = cam.project(pos3, rect)?.first ?: return
    val sw = (0.75f + invZ * 0.85f).coerceIn(0.6f, 2.2f)

    fun xform(local: Vec3): Offset? {
        val wp = pos3.add(local.rotateEuler(rot.x, rot.y, rot.z))
        return cam.project(wp, rect)?.first
    }

    val hexPts = ArrayList<Offset>(6)
    for (k in 0 until 6) {
        val ang = k * F_FRAC_PI_3
        val dir = Vec3(cos(ang), sin(ang), 0f)
        xform(dir.scale(radius3 * 0.19f))?.let { hexPts.add(it) }
        xform(dir.scale(radius3))?.let { tip ->
            drawLine(col, center2d, tip, strokeWidth = sw, cap = StrokeCap.Round)
        }
        val tiers = listOf(0.45f to 0.28f, 0.74f to 0.18f)
        for ((tFrac, barbFrac) in tiers) {
            val root3 = dir.scale(radius3 * tFrac)
            val root2d = xform(root3) ?: continue
            for (sign in listOf(-1f, 1f)) {
                val bAng = ang + sign * F_FRAC_PI_3
                val bTip3 = root3.add(Vec3(cos(bAng) * radius3 * barbFrac, sin(bAng) * radius3 * barbFrac, 0f))
                xform(bTip3)?.let { bTip2d ->
                    drawLine(col, root2d, bTip2d, strokeWidth = sw, cap = StrokeCap.Round)
                }
            }
        }
    }
    if (hexPts.size == 6) {
        for (k in 0 until 6) {
            drawLine(col, hexPts[k], hexPts[(k + 1) % 6], strokeWidth = sw * 0.85f)
        }
    }
}

private fun DrawScope.draw3dGroundRing(
    cam: Camera3D,
    rect: Rect,
    pos3: Vec3,
    radius3: Float,
    col: Color,
    strokeW: Float,
) {
    if (col.alpha <= 0f) return
    val segs = 16
    val pts = ArrayList<Offset>(segs)
    for (i in 0 until segs) {
        val a = (i.toFloat() / segs.toFloat()) * F_TAU
        val wp = Vec3(pos3.x + cos(a) * radius3, pos3.y, pos3.z + sin(a) * radius3)
        cam.project(wp, rect)?.first?.let { pts.add(it) }
    }
    if (pts.size >= 8) {
        for (i in pts.indices) {
            drawLine(col, pts[i], pts[(i + 1) % pts.size], strokeWidth = strokeW)
        }
    }
}

private fun DrawScope.drawVectorTeardrop(
    center: Offset,
    r: Float,
    tiltRad: Float,
    fill: Color,
    rim: Color,
    highlight: Color,
) {
    if (r <= 0.5f) return
    val segs = 18
    val st = sin(tiltRad)
    val ct = cos(tiltRad)
    fun rotPt(lx: Float, ly: Float) = Offset(center.x + lx * ct - ly * st, center.y + lx * st + ly * ct)

    val path = Path()
    for (i in 0 until segs) {
        val u = (i.toFloat() / segs.toFloat()) * F_TAU
        val s = sin(u)
        val c = cos(u)
        val pinch = 0.5f + 0.5f * abs(sin(u * 0.5f)).pow(0.85f)
        val lx = s * r * 0.86f * (0.42f + 0.58f * pinch)
        val ly = -c * r * 1.15f - (1f - c) * r * 0.14f
        val pt = rotPt(lx, ly)
        if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
    }
    path.close()
    if (fill.alpha > 0f) drawPath(path, fill, style = Fill)
    if (rim.alpha > 0f) drawPath(path, rim, style = Stroke(width = (r * 0.16f).coerceIn(0.7f, 1.5f)))
    if (highlight.alpha > 0f) {
        drawCircle(highlight, radius = (r * 0.23f).coerceAtLeast(0.75f), center = rotPt(-r * 0.24f, r * 0.18f))
    }
}

private fun DrawScope.drawVectorCrescentMoon(
    center: Offset,
    r: Float,
    litCol: Color,
    dimCol: Color,
    glowCol: Color,
) {
    if (r <= 1f) return
    if (glowCol.alpha > 0f) drawRadialGlow(center, r * 3.4f, r * 3.4f, glowCol, 18)
    val steps = 24
    val tilt = -0.45f
    val st = sin(tilt)
    val ct = cos(tilt)
    fun rotPt(lx: Float, ly: Float) = Offset(center.x + lx * ct - ly * st, center.y + lx * st + ly * ct)

    val vCount = (steps + 1) * 2
    val vFloats = vCount * 2
    val iCount = steps * 6
    ensureScratch(vFloats, vCount, iCount)
    val verts = scratchVerts
    val cols = scratchCols
    val indices = scratchIndices
    for (i in 0..steps) {
        val f = i.toFloat() / steps.toFloat()
        val theta = F_FRAC_PI_2 + f * F_PI
        val xOut = cos(theta) * r
        val y = sin(theta) * r
        val xIn = cos(theta) * (r * 0.34f)
        val tipFade = sin(f * F_PI).coerceAtLeast(0f).pow(0.45f)
        val cOut = litCol.copy(alpha = (litCol.alpha * (0.55f + 0.45f * tipFade)).coerceIn(0f, 1f))
        val cIn = dimCol.copy(alpha = (dimCol.alpha * tipFade).coerceIn(0f, 1f))
        val pOut = rotPt(xOut, y)
        val pIn = rotPt(xIn, y)
        val k = i * 2
        verts[k * 2] = pOut.x; verts[k * 2 + 1] = pOut.y; cols[k] = cOut.toArgb()
        verts[(k + 1) * 2] = pIn.x; verts[(k + 1) * 2 + 1] = pIn.y; cols[k + 1] = cIn.toArgb()
    }
    for (i in 0 until steps) {
        val k = (i * 2).toShort()
        val base = i * 6
        indices[base] = k; indices[base + 1] = (k + 1).toShort(); indices[base + 2] = (k + 3).toShort()
        indices[base + 3] = k; indices[base + 4] = (k + 3).toShort(); indices[base + 5] = (k + 2).toShort()
    }
    drawTriangleMesh(verts, cols, indices, vFloats, iCount)
}

private fun DrawScope.drawVectorHexagonFlare(
    center: Offset,
    r: Float,
    rot: Float,
    fill: Color,
    edgeCol: Color,
) {
    if (r <= 1f || (fill.alpha <= 0f && edgeCol.alpha <= 0f)) return
    val path = Path()
    for (k in 0 until 6) {
        val a = rot + k * F_FRAC_PI_3
        val x = center.x + cos(a) * r
        val y = center.y + sin(a) * r
        if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    if (fill.alpha > 0f) drawPath(path, fill, style = Fill)
    if (edgeCol.alpha > 0f) drawPath(path, edgeCol, style = Stroke(width = 0.9f))
}

private fun DrawScope.drawVectorBird3d(
    cam: Camera3D,
    rect: Rect,
    pos3: Vec3,
    wingPhase: Float,
    span3: Float,
    col: Color,
) {
    if (col.alpha <= 0f) return
    val flap = sin(wingPhase)
    val liftMid = flap * span3 * 0.24f + span3 * 0.08f
    val liftTip = flap * span3 * 0.40f - span3 * 0.04f
    val pts3 = arrayOf(
        Vec3(-span3, liftTip, -span3 * 0.08f),
        Vec3(-span3 * 0.48f, liftMid, 0f),
        Vec3(0f, 0f, span3 * 0.05f),
        Vec3(span3 * 0.48f, liftMid, 0f),
        Vec3(span3, liftTip, -span3 * 0.08f),
    )
    val pts2 = ArrayList<Offset>(5)
    var avgInvZ = 0.35f
    for (lp in pts3) {
        val proj = cam.project(pos3.add(lp), rect) ?: return
        pts2.add(proj.first)
        avgInvZ = proj.second
    }
    if (pts2.size == 5) {
        val sw = (1.1f + avgInvZ * 1.1f).coerceIn(1.0f, 2.4f)
        for (k in 0 until 4) {
            drawLine(col, pts2[k], pts2[k + 1], strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawTaperedStreak(
    head: Offset,
    tail: Offset,
    halfWHead: Float,
    halfWTail: Float,
    colHead: Color,
    colTail: Color,
) {
    val dx = head.x - tail.x
    val dy = head.y - tail.y
    val len = hypot(dx, dy)
    if (len < 0.5f || (colHead.alpha <= 0f && colTail.alpha <= 0f)) return
    val dirX = dx / len
    val dirY = dy / len
    val perpX = -dirY
    val perpY = dirX
    ensureScratch(8, 4, 6)
    val verts = scratchVerts
    val cols = scratchCols
    verts[0] = head.x + perpX * halfWHead; verts[1] = head.y + perpY * halfWHead
    verts[2] = head.x - perpX * halfWHead; verts[3] = head.y - perpY * halfWHead
    verts[4] = tail.x - perpX * halfWTail; verts[5] = tail.y - perpY * halfWTail
    verts[6] = tail.x + perpX * halfWTail; verts[7] = tail.y + perpY * halfWTail
    val ch = colHead.toArgb()
    val ct = colTail.toArgb()
    cols[0] = ch; cols[1] = ch; cols[2] = ct; cols[3] = ct
    drawTriangleMesh(verts, cols, QUAD_INDICES, 8, 6)
}

private fun DrawScope.drawLightShaft(
    origin: Offset,
    angleRad: Float,
    length: Float,
    halfWNear: Float,
    halfWFar: Float,
    col: Color,
) {
    if (col.alpha <= 0f) return
    val dirX = cos(angleRad)
    val dirY = sin(angleRad)
    val perpX = -dirY
    val perpY = dirX
    val peakX = origin.x + dirX * (length * 0.14f)
    val peakY = origin.y + dirY * (length * 0.14f)
    val farX = origin.x + dirX * length
    val farY = origin.y + dirY * length
    val hwPeak = halfWNear + (halfWFar - halfWNear) * 0.14f
    val zero = col.copy(alpha = 0f).toArgb()
    val peak = col.toArgb()

    ensureScratch(18, 9, 24)
    val verts = scratchVerts
    val cols = scratchCols
    verts[0] = origin.x - perpX * halfWNear; verts[1] = origin.y - perpY * halfWNear
    verts[2] = origin.x; verts[3] = origin.y
    verts[4] = origin.x + perpX * halfWNear; verts[5] = origin.y + perpY * halfWNear
    verts[6] = peakX - perpX * hwPeak; verts[7] = peakY - perpY * hwPeak
    verts[8] = peakX; verts[9] = peakY
    verts[10] = peakX + perpX * hwPeak; verts[11] = peakY + perpY * hwPeak
    verts[12] = farX - perpX * halfWFar; verts[13] = farY - perpY * halfWFar
    verts[14] = farX; verts[15] = farY
    verts[16] = farX + perpX * halfWFar; verts[17] = farY + perpY * halfWFar
    cols[0] = zero; cols[1] = zero; cols[2] = zero
    cols[3] = zero; cols[4] = peak; cols[5] = zero
    cols[6] = zero; cols[7] = zero; cols[8] = zero
    drawTriangleMesh(verts, cols, LIGHT_SHAFT_INDICES, 18, 24)
}

private fun DrawScope.drawSoftCurtain(
    topCenter: Offset,
    botCenter: Offset,
    halfWTop: Float,
    halfWBot: Float,
    colMid: Color,
) {
    if (colMid.alpha <= 0f) return
    val dx = botCenter.x - topCenter.x
    val dy = botCenter.y - topCenter.y
    val len = hypot(dx, dy)
    if (len < 1f) return
    val perpX = -(dy / len)
    val perpY = dx / len
    val midX = topCenter.x + dx * 0.48f
    val midY = topCenter.y + dy * 0.48f
    val hwMid = (halfWTop + halfWBot) * 0.5f
    val zero = colMid.copy(alpha = 0f).toArgb()
    val mid = colMid.toArgb()

    ensureScratch(18, 9, 24)
    val verts = scratchVerts
    val cols = scratchCols
    verts[0] = topCenter.x - perpX * halfWTop; verts[1] = topCenter.y - perpY * halfWTop
    verts[2] = topCenter.x; verts[3] = topCenter.y
    verts[4] = topCenter.x + perpX * halfWTop; verts[5] = topCenter.y + perpY * halfWTop
    verts[6] = midX - perpX * hwMid; verts[7] = midY - perpY * hwMid
    verts[8] = midX; verts[9] = midY
    verts[10] = midX + perpX * hwMid; verts[11] = midY + perpY * hwMid
    verts[12] = botCenter.x - perpX * halfWBot; verts[13] = botCenter.y - perpY * halfWBot
    verts[14] = botCenter.x; verts[15] = botCenter.y
    verts[16] = botCenter.x + perpX * halfWBot; verts[17] = botCenter.y + perpY * halfWBot
    cols[0] = zero; cols[1] = zero; cols[2] = zero
    cols[3] = zero; cols[4] = mid; cols[5] = zero
    cols[6] = zero; cols[7] = zero; cols[8] = zero
    drawTriangleMesh(verts, cols, LIGHT_SHAFT_INDICES, 18, 24)
}

private fun DrawScope.drawRainOrStorm(
    rect: Rect,
    params: WeatherFxParams,
    isStorm: Boolean,
    scale: Float,
) {
    val t = params.t
    val w = rect.width.coerceAtLeast(1f)
    val h = rect.height.coerceAtLeast(1f)
    val cam = Camera3D(t, params.motion)
    val effWind = if (isStorm) params.windKmh.coerceAtLeast(36f) else params.windKmh.coerceAtLeast(12f)
    val gust = windGust(t, effWind)
    val slant = if (isStorm) 0.24f + gust * 0.11f else 0.13f + gust * 0.08f

    var strikePulse = 0f
    var strikeBucket = 0L
    if (isStorm) {
        strikeBucket = floor(t / 5.8f).toLong().coerceAtLeast(0L)
        val localT = t - strikeBucket.toFloat() * 5.8f
        val strikeOffset = 1.2f + hash11(strikeBucket * 31L + 7L) * 3.1f
        val dt = localT - strikeOffset
        if (dt in 0f..0.38f) {
            strikePulse = when {
                dt < 0.075f -> 1f - (dt / 0.075f) * 0.35f
                dt in 0.12f..0.22f -> (1f - (dt - 0.12f) / 0.10f).coerceAtLeast(0f).pow(0.7f) * 0.92f
                dt in 0.26f..0.34f -> (1f - (dt - 0.26f) / 0.08f) * 0.55f
                else -> 0f
            }
        }
    }

    if (!params.overlayOnly) {
        val deckN = if (params.lightweight) 3 else 5
        val clouds = (0 until deckN).map { i ->
            val z = 2.4f + (i.toFloat() / (deckN - 1).coerceAtLeast(1).toFloat()) * 2.8f
            z to i
        }.sortedByDescending { it.first }
        for ((z, i) in clouds) {
            val fi = i.toFloat()
            val xSpan = 4.6f
            val x = remEuclid(fi * 1.17f + t * 0.018f * (1f + gust * 0.25f), xSpan) - xSpan * 0.5f
            val fog = Camera3D.depthFog(z, 2.0f, 6.2f)
            val fb = strikePulse * 55f
            val topC = rgba(
                ((if (isStorm) 58f else 88f) + fb * 0.8f).toInt(),
                ((if (isStorm) 72f else 108f) + fb * 0.9f).toInt(),
                ((if (isStorm) 104f else 138f) + fb * 1.1f).toInt(),
                ((if (isStorm) 68f else 48f) * fog).toInt(),
                scale,
            )
            val midC = rgba(
                ((if (isStorm) 34f else 52f) + fb * 0.9f).toInt(),
                ((if (isStorm) 42f else 66f) + fb * 1.0f).toInt(),
                ((if (isStorm) 68f else 92f) + fb * 1.3f).toInt(),
                ((if (isStorm) 78f else 56f) * fog).toInt(),
                scale,
            )
            val belC = rgba(
                ((if (isStorm) 20f else 32f) + fb).toInt(),
                ((if (isStorm) 26f else 42f) + fb * 1.1f).toInt(),
                ((if (isStorm) 46f else 64f) + fb * 1.4f).toInt(),
                ((if (isStorm) 88f else 62f) * fog).toInt(),
                scale,
            )
            draw3dCloudVolume(
                cam,
                rect,
                Vec3(x * (z * 0.36f), 0.72f + (i % 2) * 0.18f, z),
                0.78f + (i % 3) * 0.16f,
                Offset(0.2f, if (strikePulse > 0.05f) 0.8f else -0.85f),
                topC,
                midC,
                belC,
                10,
            )
        }
    }

    val curtainCount = if (params.lightweight) 2 else 4
    for (i in 0 until curtainCount) {
        val fi = i.toFloat()
        val phase = fract(t * (0.016f + fi * 0.006f) + hash11(i + 11L))
        val x0 = rect.left - w * 0.15f + phase * (w * 1.3f)
        drawSoftCurtain(
            Offset(x0, rect.top - 30f),
            Offset(x0 - h * slant, rect.bottom + 30f),
            w * 0.14f,
            w * 0.20f,
            rgba(185, 212, 245, if (isStorm) 26 else 19, scale),
        )
    }

    if (isStorm && strikePulse > 0.02f) {
        val bx = -1.2f + hash11(strikeBucket * 97L + 3L) * 2.4f
        val bz = 2.0f + hash11(strikeBucket * 19L + 1L) * 1.8f
        cam.project(Vec3(bx, 0.85f, bz), rect)?.first?.let { flash2d ->
            drawRadialGlow(flash2d, w * 0.34f, h * 0.22f, rgba(195, 215, 255, (strikePulse * 115f).toInt(), scale), 16)
        }
        drawRect(
            color = rgba(210, 228, 255, (strikePulse * 32f).toInt(), scale),
            topLeft = rect.topLeft,
            size = rect.size,
        )
        val segs = 11
        val pts3 = ArrayList<Vec3>(segs + 1)
        var cx = bx
        var cz = bz
        val reachY = 1.35f + hash11(strikeBucket * 13L + 5L) * 0.65f
        pts3.add(Vec3(cx, 1.05f, cz))
        for (sI in 1..segs) {
            val f = sI.toFloat() / segs.toFloat()
            cx += (hash11(strikeBucket * 100L + sI) - 0.5f) * 0.26f
            cz += (hash11(strikeBucket * 140L + sI) - 0.5f) * 0.22f
            pts3.add(Vec3(cx, 1.05f - reachY * f, cz.coerceAtLeast(0.9f)))
        }

        val glowC = rgba(130, 175, 255, (strikePulse * 75f).toInt(), scale)
        val midC = rgba(195, 225, 255, (strikePulse * 185f).toInt(), scale)
        val coreC = rgba(255, 255, 255, (strikePulse * 245f).toInt(), scale)

        fun drawPolyline(pts: List<Offset>, sw: Float, c: Color) {
            if (pts.size < 2) return
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
            }
            drawPath(path, c, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        for (bIdx in listOf(3, 6)) {
            val root = pts3.getOrNull(bIdx) ?: continue
            val sign = if (hash11(strikeBucket * 29L + bIdx) > 0.5f) 1f else -1f
            val b3 = ArrayList<Vec3>(5)
            b3.add(root)
            var cur = root
            for (k in 1..4) {
                cur = Vec3(
                    cur.x + sign * (0.08f + hash11(strikeBucket * 71L + k * 7L) * 0.13f),
                    cur.y - (0.12f + hash11(strikeBucket * 53L + k * 11L) * 0.10f),
                    cur.z + (hash11(strikeBucket * 37L + k * 5L) - 0.5f) * 0.16f,
                )
                b3.add(cur)
            }
            val b2 = b3.mapNotNull { cam.project(it, rect)?.first }
            drawPolyline(b2, 5.5f, glowC)
            drawPolyline(b2, 1.3f, coreC)
        }
        val main2d = pts3.mapNotNull { cam.project(it, rect)?.first }
        drawPolyline(main2d, 9.5f, glowC)
        drawPolyline(main2d, 3.6f, midC)
        drawPolyline(main2d, 1.5f, coreC)
    }

    val rainN = if (params.lightweight) {
        if (isStorm) 56 else 44
    } else if (isStorm) 125 else 102
    val speedMul = if (isStorm) 1.32f else 1.0f
    for (i in 0 until rainN) {
        val (rx, ry) = hash21(i + 1000L)
        val rz = hash11(i + 2400L)
        val z = 0.65f + rz * 4.85f
        val fog = Camera3D.depthFog(z, 0.65f, 5.5f)
        val fallSpd = (1.15f + ry * 0.65f) * speedMul
        val yTop = 1.35f - remEuclid(ry * 2.0f + t * fallSpd, 2.6f)
        val halfX = z * 1.35f + 0.4f
        val xW = remEuclid((rx * 2f - 1f) * halfX - t * slant * fallSpd * 0.45f, halfX * 2f) - halfX
        val len3 = (0.14f + (1f - rz) * 0.14f) * speedMul
        val pTail = Vec3(xW, yTop, z)
        val pHead = Vec3(xW - len3 * slant, yTop - len3, z)
        val prH = cam.project(pHead, rect) ?: continue
        val prT = cam.project(pTail, rect) ?: continue
        if (prH.first.y < rect.top - 40f || prT.first.y > rect.bottom + 40f) continue
        val hw = (0.42f + prH.second * 0.55f).coerceIn(0.45f, 1.85f)
        val alpha = ((if (isStorm) 170f else 145f) * fog).coerceIn(18f, 185f).toInt()
        drawTaperedStreak(
            prH.first,
            prT.first,
            hw,
            hw * 0.22f,
            rgba(212, 234, 255, alpha, scale),
            Color(180, 215, 250, 0),
        )
    }

    val splashN = if (params.lightweight) 5 else 10
    for (i in 0 until splashN) {
        val phase = fract(t * (0.85f + hash11(i + 50L) * 0.55f) + hash11(i + 70L))
        val gz = 1.4f + hash11(i + 90L) * 2.4f
        val gx = (hash11(i + 110L) * 2f - 1f) * (gz * 0.85f)
        val gpos = Vec3(gx, -0.94f, gz)
        if (phase < 0.55f) {
            val f = phase / 0.55f
            val r3 = 0.02f + f * 0.13f
            val ringA = ((1f - f) * 105f * Camera3D.depthFog(gz, 1.2f, 4.5f)).toInt()
            draw3dGroundRing(cam, rect, gpos, r3, rgba(205, 232, 255, ringA, scale), 1.1f)
            if (f < 0.72f) {
                val bf = f / 0.72f
                val lift = (1f - (bf * 2f - 1f) * (bf * 2f - 1f)) * 0.055f
                for (side in listOf(-1f, 1f)) {
                    cam.project(Vec3(gx + side * r3 * 0.45f, gpos.y + lift, gz), rect)?.let { (pt, invZ) ->
                        drawCircle(
                            rgba(215, 238, 255, ringA, scale),
                            radius = (0.8f + invZ * 0.5f).coerceIn(0.8f, 1.6f),
                            center = pt,
                        )
                    }
                }
            }
        }
    }

    val glassN = if (params.lightweight) 7 else 18
    val humBoost = (params.humidity / 80f).coerceIn(0.8f, 1.25f)
    for (i in 0 until glassN) {
        val (gx, gy) = hash21(i + 5000L)
        val isSlider = i % 3 == 0
        val baseX = rect.left + (0.04f + gx * 0.92f) * w
        val (x, y, r) = if (isSlider) {
            val cyc = fract(t * (0.014f + (i % 4) * 0.005f) + gy)
            val wobble = sin(cyc * 26f + gx * 12f) * 2.6f
            val yy = rect.top + (gy * 0.35f + cyc * 0.72f) * h
            val rr = (3.8f + hash11(i + 5200L) * 2.8f) * humBoost
            drawTaperedStreak(
                Offset(baseX + wobble, yy),
                Offset(baseX + wobble * 0.4f, (yy - 32f).coerceAtLeast(rect.top)),
                rr * 0.28f,
                0.15f,
                rgba(205, 228, 255, 20, scale),
                Color(190, 220, 250, 0),
            )
            Triple(baseX + wobble, yy, rr)
        } else {
            val rr = (2.3f + hash11(i + 5300L) * 2.6f) * humBoost
            Triple(baseX, rect.top + (0.06f + gy * 0.86f) * h, rr)
        }
        drawVectorTeardrop(
            Offset(x, y),
            r,
            slant * 0.16f,
            rgba(202, 228, 255, 30, scale),
            rgba(10, 18, 36, 72, scale),
            rgba(255, 255, 255, 170, scale),
        )
    }
}

private fun DrawScope.drawSnow(rect: Rect, params: WeatherFxParams, scale: Float) {
    val t = params.t
    val w = rect.width.coerceAtLeast(1f)
    val h = rect.height.coerceAtLeast(1f)
    val cam = Camera3D(t, params.motion)
    val gust = windGust(t, params.windKmh.coerceAtLeast(8f))

    if (!params.overlayOnly) {
        drawRadialGlow(Offset(rect.center.x, rect.bottom + h * 0.04f), w * 0.78f, h * 0.28f, rgba(185, 212, 245, 34, scale), 16)
        for (corner in listOf(rect.topLeft, rect.topRight, rect.bottomLeft, rect.bottomRight)) {
            drawRadialGlow(corner, w * 0.22f, h * 0.22f, rgba(210, 232, 255, 20, scale), 12)
        }
    }

    val totalN = if (params.lightweight) 44 else 96
    for (i in 0 until totalN) {
        val (rx, ry) = hash21(i + 7000L)
        val rz = hash11(i + 7400L)
        val z = 0.72f + rz * 4.78f
        val fog = Camera3D.depthFog(z, 0.72f, 5.5f)
        val fallSpd = 0.065f + (1f - rz) * 0.095f
        val y = 1.2f - remEuclid(ry * 2.4f + t * fallSpd, 2.4f)
        val halfX = z * 1.45f + 0.3f
        val swirl = sin(t * (0.26f + rx * 0.22f) + rz * 10f) * (0.09f + 0.06f * z)
        val x = remEuclid((rx * 2f - 1f) * halfX + t * gust * 0.065f + swirl, halfX * 2f) - halfX
        val pos3 = Vec3(x, y, z)

        when {
            z > 3.4f -> {
                cam.project(pos3, rect)?.let { (pt, invZ) ->
                    drawCircle(
                        rgba(235, 244, 255, (140f * fog).toInt(), scale),
                        radius = (1.1f + invZ * 1.2f).coerceIn(0.9f, 2.2f),
                        center = pt,
                    )
                }
            }
            z >= 1.4f -> {
                val showDendrite = (i % 2 == 0) && (!params.lightweight || i % 4 == 0)
                if (showDendrite) {
                    val rot = Vec3(
                        t * (0.24f + rx * 0.30f) + ry * F_TAU,
                        t * (0.30f + ry * 0.28f) + rx * F_TAU,
                        t * (0.18f + rz * 0.24f),
                    )
                    val radius3 = 0.036f + (1f - rz) * 0.032f
                    cam.project(pos3, rect)?.let { (pt, invZ) ->
                        val glowR = (radius3 * invZ * h * 0.75f).coerceIn(4f, 14f)
                        drawRadialGlow(pt, glowR, glowR, rgba(220, 238, 255, (48f * fog).toInt(), scale), 8)
                    }
                    draw3dDendriticSnowflake(cam, rect, pos3, rot, radius3, rgba(248, 252, 255, (215f * fog).toInt(), scale))
                } else {
                    cam.project(pos3, rect)?.let { (pt, invZ) ->
                        val r = (1.8f + invZ * 1.9f).coerceIn(1.5f, 4.2f)
                        drawRadialGlow(pt, r * 2f, r * 2f, rgba(240, 248, 255, (110f * fog).toInt(), scale), 8)
                        drawCircle(rgba(255, 255, 255, (185f * fog).toInt(), scale), radius = r * 0.55f, center = pt)
                    }
                }
            }
            else -> {
                cam.project(pos3, rect)?.let { (pt, invZ) ->
                    val r = (4.8f + invZ * 3.8f).coerceIn(5.5f, 13.5f)
                    drawRadialGlow(pt, r, r, rgba(245, 250, 255, 52, scale), 12)
                }
            }
        }
    }
}

private fun DrawScope.drawClearDay(rect: Rect, params: WeatherFxParams, scale: Float) {
    val t = params.t
    val w = rect.width.coerceAtLeast(1f)
    val h = rect.height.coerceAtLeast(1f)
    val cam = Camera3D(t, params.motion)

    val sun = Offset(
        rect.left + w * (0.28f + if (params.motion) sin(t * 0.012f) * 0.015f else 0f),
        rect.top + h * 0.14f,
    )

    if (!params.overlayOnly) {
        drawRadialGlow(sun, w * 0.42f, h * 0.36f, rgba(255, 214, 145, 42, scale), 20)
        drawRadialGlow(sun, w * 0.19f, h * 0.19f, rgba(255, 236, 188, 72, scale), 18)
        drawRadialGlow(sun, 54f, 54f, rgba(255, 250, 235, 135, scale), 16)
    }

    val rayCount = if (params.lightweight) 4 else 7
    for (i in 0 until rayCount) {
        val f = i.toFloat() / (rayCount - 1).coerceAtLeast(1).toFloat()
        val ang = 0.32f + f * 1.15f + if (params.motion) sin(t * 0.035f + f * 2f) * 0.02f else 0f
        val shimmer = if (params.motion) 0.70f + 0.30f * sin(t * 0.16f + f * 3.1f) else 0.85f
        val len = (w * 0.72f) * (0.72f + hash11(i + 9100L) * 0.35f)
        drawLightShaft(sun, ang, len, 18f, 78f + f * 38f, rgba(255, 238, 195, (28f * shimmer).toInt(), scale))
    }

    drawLightShaft(Offset(sun.x - w * 0.22f, sun.y), 0f, w * 0.44f, 1.5f, 2.5f, rgba(220, 242, 255, 26, scale))
    val axis = rect.center - sun
    drawVectorHexagonFlare(sun + axis * 0.45f, 16f, 0.28f + t * 0.01f, rgba(255, 224, 175, 13, scale), rgba(255, 240, 200, 22, scale))
    drawVectorHexagonFlare(sun + axis * 0.80f, 24f, 0.28f + t * 0.01f, rgba(165, 222, 255, 10, scale), rgba(190, 234, 255, 18, scale))
    drawVectorHexagonFlare(sun + axis * 1.18f, 12f, 0.28f + t * 0.01f, rgba(255, 195, 150, 12, scale), rgba(255, 215, 180, 20, scale))

    val cCount = if (params.lightweight) 2 else 4
    val clouds = (0 until cCount).map { (3.0f + it * 1.15f) to it }.sortedByDescending { it.first }
    for ((z, i) in clouds) {
        val fi = i.toFloat()
        val span = 6.2f
        val cx = remEuclid(fi * 1.85f + t * (0.014f + (3.0f / z) * 0.006f), span) - span * 0.5f
        val cy = 0.52f + (i % 2) * 0.20f
        val fog = Camera3D.depthFog(z, 2.5f, 7.2f)
        draw3dCloudVolume(
            cam,
            rect,
            Vec3(cx, cy, z),
            0.68f + fi * 0.08f,
            Offset(-0.55f, -0.82f),
            rgba(255, 254, 250, (44f * fog).toInt(), scale),
            rgba(224, 236, 250, (36f * fog).toInt(), scale),
            rgba(162, 186, 220, (28f * fog).toInt(), scale),
            10,
        )
    }

    val birdN = if (params.lightweight) 2 else 4
    for (i in 0 until birdN) {
        val fi = i.toFloat()
        val bz = 3.2f + fi * 0.45f
        val bx = remEuclid(fi * 0.65f - 1.5f + t * 0.05f, 5.4f) - 2.7f
        val by = 0.34f + fi * 0.07f + sin(t * 0.20f + fi * 1.4f) * 0.05f
        drawVectorBird3d(cam, rect, Vec3(bx, by, bz), t * 2.6f + fi * 1.7f, 0.052f, rgba(45, 62, 92, 125, scale))
    }

    val moteN = if (params.lightweight) 10 else 22
    for (i in 0 until moteN) {
        val (rx, ry) = hash21(i + 9500L)
        val z = 1.1f + hash11(i + 9600L) * 2.5f
        val mx = remEuclid((rx * 2f - 1f) * 1.8f + t * 0.012f, 3.6f) - 1.8f
        val my = (ry * 1.6f - 0.8f) + sin(t * 0.18f + rx * 8f) * 0.05f
        cam.project(Vec3(mx, my, z), rect)?.let { (pt, invZ) ->
            val pulse = 0.45f + 0.55f * abs(sin(t * 0.45f + rx * 10f))
            drawCircle(
                rgba(255, 246, 215, (pulse * 85f * Camera3D.depthFog(z, 1.0f, 4.0f)).toInt(), scale),
                radius = (1.1f + invZ * 1.2f).coerceIn(1.0f, 3.0f),
                center = pt,
            )
        }
    }
}

private fun DrawScope.drawGoldenHour(rect: Rect, params: WeatherFxParams, scale: Float) {
    val t = params.t
    val w = rect.width.coerceAtLeast(1f)
    val h = rect.height.coerceAtLeast(1f)
    val cam = Camera3D(t, params.motion)
    val sun = Offset(rect.left + w * 0.72f, rect.top + h * 0.46f)

    if (!params.overlayOnly) {
        drawRadialGlow(Offset(rect.left + w * 0.66f, rect.top + h * 0.56f), w * 0.65f, h * 0.44f, rgba(251, 146, 60, 56, scale), 20)
        drawRadialGlow(sun, w * 0.34f, h * 0.28f, rgba(253, 186, 116, 76, scale), 18)
        drawRadialGlow(Offset(rect.left + w * 0.28f, rect.top + h * 0.30f), w * 0.45f, h * 0.32f, rgba(244, 114, 182, 26, scale), 16)
    }

    val rayN = if (params.lightweight) 3 else 5
    for (i in 0 until rayN) {
        val f = i.toFloat() / (rayN - 1).coerceAtLeast(1).toFloat()
        val ang = F_PI - 0.52f + f * 0.75f
        val shimmer = if (params.motion) 0.72f + 0.28f * sin(t * 0.14f + f * 2.3f) else 0.85f
        drawLightShaft(sun, ang, w * 0.68f, 20f, 88f, rgba(253, 200, 120, (30f * shimmer).toInt(), scale))
    }

    val axis = rect.center - sun
    drawVectorHexagonFlare(sun + axis * 0.42f, 17f, 0.18f - t * 0.008f, rgba(255, 190, 110, 13, scale), rgba(255, 220, 160, 22, scale))
    drawVectorHexagonFlare(sun + axis * 0.85f, 23f, 0.18f - t * 0.008f, rgba(244, 140, 180, 10, scale), rgba(255, 185, 205, 18, scale))

    val cCount = if (params.lightweight) 2 else 4
    val clouds = (0 until cCount).map { (2.8f + it * 0.95f) to it }.sortedByDescending { it.first }
    for ((z, i) in clouds) {
        val fi = i.toFloat()
        val span = 6.0f
        val cx = remEuclid(fi * 1.65f + t * (0.013f + (2.5f / z) * 0.006f), span) - span * 0.5f
        val cy = 0.44f + (i % 2) * 0.18f
        val fog = Camera3D.depthFog(z, 2.4f, 6.8f)
        draw3dCloudVolume(
            cam,
            rect,
            Vec3(cx, cy, z),
            0.72f + fi * 0.10f,
            Offset(0.45f, 0.78f),
            rgba(104, 68, 124, (48f * fog).toInt(), scale),
            rgba(210, 118, 112, (48f * fog).toInt(), scale),
            rgba(253, 174, 92, (58f * fog).toInt(), scale),
            10,
        )
    }

    if (!params.overlayOnly) {
        for (rI in 0 until 3) {
            val hz = 2.6f + rI * 1.1f
            val hy = -0.52f - rI * 0.09f
            val shift = sin(t * (0.10f + rI * 0.03f)) * 0.18f
            cam.project(Vec3(0.35f + shift, hy, hz), rect)?.let { (hc, invZ) ->
                drawRadialGlow(hc, (190f * invZ).coerceAtLeast(80f), (14f * invZ).coerceAtLeast(5f), rgba(255, 206, 128, 34 - rI * 7, scale), 14)
            }
        }
    }

    val birdN = if (params.lightweight) 2 else 3
    for (i in 0 until birdN) {
        val fi = i.toFloat()
        val bx = remEuclid(fi * 0.52f + 0.15f - t * 0.04f, 4.4f) - 2.2f
        val by = 0.16f + fi * 0.06f + sin(t * 0.16f + fi) * 0.03f
        drawVectorBird3d(cam, rect, Vec3(bx, by, 3.3f + fi * 0.35f), t * 2.2f + fi * 1.9f, 0.048f, rgba(62, 32, 48, 130, scale))
    }

    val motes = if (params.lightweight) 10 else 24
    for (i in 0 until motes) {
        val (rx, ry) = hash21(i + 10500L)
        val z = 1.0f + hash11(i + 10600L) * 2.4f
        val mx = remEuclid((rx * 2f - 1f) * 1.7f - t * 0.015f, 3.4f) - 1.7f
        val my = (ry * 1.5f - 0.75f) + sin(t * 0.22f + rx * 9f) * 0.05f
        cam.project(Vec3(mx, my, z), rect)?.let { (pt, invZ) ->
            val pulse = 0.4f + 0.6f * abs(sin(t * 0.50f + ry * 12f))
            drawCircle(
                rgba(255, 212, 140, (pulse * 95f * Camera3D.depthFog(z, 1.0f, 4.0f)).toInt(), scale),
                radius = (1.1f + invZ * 1.3f).coerceIn(1.0f, 3.0f),
                center = pt,
            )
        }
    }
}

private fun DrawScope.drawCloudy(rect: Rect, params: WeatherFxParams, scale: Float) {
    val t = params.t
    val w = rect.width.coerceAtLeast(1f)
    val h = rect.height.coerceAtLeast(1f)
    val cam = Camera3D(t, params.motion)
    val wind = (params.windKmh / 18f).coerceIn(0.4f, 2.5f)

    val rayPos = Offset(
        rect.left + w * (0.45f + if (params.motion) sin(t * 0.022f) * 0.12f else 0f),
        rect.top + h * 0.16f,
    )
    val compact = params.lightweight || params.overlayOnly
    drawLightShaft(rayPos, 1.15f, h * 0.68f, 26f, 108f, rgba(220, 232, 250, 20, scale))
    if (!compact) {
        drawLightShaft(rayPos + Offset(110f, 20f), 1.28f, h * 0.64f, 22f, 92f, rgba(210, 226, 248, 16, scale))
    }

    // Pre-ordered descending by z (5.4 - (i%3)*1.35 + i*0.11) without allocating per frame
    val order = if (compact) CLOUD_ORDER_COMPACT else CLOUD_ORDER_FULL
    val lobeSegs = if (compact) 8 else 10
    for (i in order) {
        val fi = i.toFloat()
        val depth = (i % 3).toFloat()
        val z = 5.4f - depth * 1.35f + i * 0.11f
        val speed = (0.009f + depth * 0.008f) * wind
        val span = 6.8f
        val cx = remEuclid(fi * 1.45f + t * speed, span) - span * 0.5f
        val cy = 0.58f - depth * 0.16f + (i % 2) * 0.08f
        val fog = Camera3D.depthFog(z, 2.2f, 6.2f)
        draw3dCloudVolume(
            cam,
            rect,
            Vec3(cx, cy, z),
            (if (compact) 0.92f else 1.06f) + depth * 0.18f,
            Offset(-0.35f, -0.9f),
            rgba(224, 235, 250, ((32f + depth * 8f) * fog).toInt(), scale),
            rgba(148, 166, 196, ((30f + depth * 8f) * fog).toInt(), scale),
            rgba(68, 86, 118, ((34f + depth * 9f) * fog).toInt(), scale),
            lobeSegs,
            compact = compact,
        )
    }
}

private fun DrawScope.drawFog(rect: Rect, params: WeatherFxParams, scale: Float) {
    val t = params.t
    val w = rect.width.coerceAtLeast(1f)
    val h = rect.height.coerceAtLeast(1f)
    val cam = Camera3D(t, params.motion)
    val wind = (params.windKmh / 20f).coerceIn(0.35f, 1.8f)

    if (!params.overlayOnly) {
        drawRadialGlow(Offset(rect.center.x, rect.top + h * 0.25f), w * 0.68f, h * 0.36f, rgba(186, 204, 228, 36, scale), 16)
    }

    val bands = if (params.lightweight) 4 else 6
    val cols = if (params.lightweight) 10 else 14
    for (bI in (bands - 1) downTo 0) {
        val fi = bI.toFloat()
        val z = 1.6f + (fi / (bands - 1).coerceAtLeast(1).toFloat()) * 3.8f
        val fog = Camera3D.depthFog(z, 1.4f, 6.2f)
        val dir = if (bI % 2 == 0) 1.0f else -0.8f
        val baseY = -0.68f + fi * 0.22f
        val thick = 0.20f + (bI % 2) * 0.08f
        val xHalf = z * 1.45f
        val aPeak = ((42f - fi * 3f) * fog).coerceIn(12f, 48f).toInt()
        val coreC = rgba(206, 220, 238, aPeak, scale)
        val zeroArgb = Color(206, 220, 238, 0).toArgb()

        val vCount = (cols + 1) * 3
        val vFloats = vCount * 2
        val iCount = cols * 12
        ensureScratch(vFloats, vCount, iCount)
        val verts = scratchVerts
        val cArr = scratchCols
        val indices = scratchIndices
        for (cI in 0..cols) {
            val u = cI.toFloat() / cols.toFloat()
            val x = (u * 2f - 1f) * xHalf
            val wave = sin(u * 5.2f + t * 0.055f * wind * dir + fi * 1.7f) * 0.08f +
                cos(u * 2.4f - t * 0.035f * dir) * 0.05f
            val yc = baseY + wave
            val edgeFade = sin(u * F_PI).coerceAtLeast(0f).pow(0.75f)
            val rowMid = coreC.copy(alpha = (coreC.alpha * edgeFade).coerceIn(0f, 1f)).toArgb()
            val pTop = cam.project(Vec3(x, yc + thick, z), rect)?.first ?: Offset(rect.center.x, rect.top)
            val pMid = cam.project(Vec3(x, yc, z), rect)?.first ?: rect.center
            val pBot = cam.project(Vec3(x, yc - thick, z), rect)?.first ?: Offset(rect.center.x, rect.bottom)
            val k = cI * 3
            verts[k * 2] = pTop.x; verts[k * 2 + 1] = pTop.y; cArr[k] = zeroArgb
            verts[(k + 1) * 2] = pMid.x; verts[(k + 1) * 2 + 1] = pMid.y; cArr[k + 1] = rowMid
            verts[(k + 2) * 2] = pBot.x; verts[(k + 2) * 2 + 1] = pBot.y; cArr[k + 2] = zeroArgb
        }
        for (cI in 0 until cols) {
            val k = (cI * 3).toShort()
            val b = cI * 12
            indices[b] = k; indices[b + 1] = (k + 1).toShort(); indices[b + 2] = (k + 4).toShort()
            indices[b + 3] = k; indices[b + 4] = (k + 4).toShort(); indices[b + 5] = (k + 3).toShort()
            indices[b + 6] = (k + 1).toShort(); indices[b + 7] = (k + 2).toShort(); indices[b + 8] = (k + 5).toShort()
            indices[b + 9] = (k + 1).toShort(); indices[b + 10] = (k + 5).toShort(); indices[b + 11] = (k + 4).toShort()
        }
        drawTriangleMesh(verts, cArr, indices, vFloats, iCount)
    }

    val motes = if (params.lightweight) 8 else 16
    for (i in 0 until motes) {
        val (rx, ry) = hash21(i + 11200L)
        val z = 1.2f + hash11(i + 11400L) * 2.4f
        val mx = remEuclid((rx * 2f - 1f) * 1.7f + t * 0.013f * wind, 3.4f) - 1.7f
        val my = ry * 1.4f - 0.7f
        cam.project(Vec3(mx, my, z), rect)?.let { (pt, invZ) ->
            drawCircle(
                rgba(220, 232, 248, (48f * Camera3D.depthFog(z, 1.0f, 4.0f)).toInt(), scale),
                radius = (1.1f + invZ * 0.9f).coerceIn(1.0f, 2.4f),
                center = pt,
            )
        }
    }
}

private fun DrawScope.drawNightSky(rect: Rect, params: WeatherFxParams, scale: Float) {
    val t = params.t
    val w = rect.width.coerceAtLeast(1f)
    val h = rect.height.coerceAtLeast(1f)
    val cam = Camera3D(t, params.motion)
    val isEarth = params.scene == WeatherScene.LiveEarth

    if (isEarth && !params.overlayOnly) {
        val globeR = h * 0.47f
        val gc = rect.center + Offset(if (params.motion) sin(t * 0.02f) * 4f else 0f, -6f)
        drawRadialGlow(gc, globeR * 1.18f, globeR * 1.18f, rgba(56, 189, 248, 36, scale), 24)
        val segs = 40
        val tilt = 0.28f
        val rotY = if (params.motion) t * 0.055f else 0.4f
        val backCol = rgba(125, 211, 252, 42, scale)
        val frontCol = rgba(165, 232, 255, 86, scale)
        val ringR = globeR * 1.18f
        // Draw back arc segments then front arc segments individually to avoid straight chords across the globe
        for (pass in 0..1) {
            val drawFront = pass == 1
            val segCol = if (drawFront) frontCol else backCol
            val segSw = if (drawFront) 1.5f else 1.1f
            var prevPt = Offset.Zero
            var prevZ = 0f
            for (i in 0..segs) {
                val a = (i.toFloat() / segs.toFloat()) * F_TAU
                val rp = Vec3(cos(a) * 1.04f, 0f, sin(a) * 1.04f).rotateEuler(0.42f, rotY, tilt)
                val curPt = Offset(gc.x + rp.x * ringR, gc.y - rp.y * ringR)
                if (i > 0) {
                    val isFrontSeg = (prevZ + rp.z) >= 0f
                    if (isFrontSeg == drawFront) {
                        drawLine(segCol, prevPt, curPt, strokeWidth = segSw)
                    }
                }
                prevPt = curPt
                prevZ = rp.z
            }
        }
    }

    if (!isEarth && !params.overlayOnly) {
        for (k in 0 until 4) {
            val fk = k.toFloat() / 3f
            val mc = Offset(rect.left + w * (0.22f + fk * 0.56f), rect.top + h * (0.52f - fk * 0.34f))
            drawRadialGlow(mc, w * 0.22f, h * 0.18f, rgba(110, 136, 215, 18, scale), 14)
        }
        val moonC = Offset(rect.left + w * 0.29f, rect.top + h * 0.19f)
        drawVectorCrescentMoon(
            moonC,
            21f,
            rgba(244, 249, 255, 225, scale),
            rgba(182, 206, 245, 72, scale),
            rgba(185, 215, 255, 38, scale),
        )
    }

    val starN = if (params.lightweight) 38 else 78
    val yLimit = if (isEarth) -0.85f else -0.25f
    val skyYaw = if (params.motion) t * 0.0035f else 0f
    for (i in 0 until starN) {
        val (rx, ry) = hash21(i + 12000L)
        val zRaw = 2.6f + hash11(i + 12400L) * 3.8f
        val starW = Vec3((rx * 2f - 1f) * 4.4f, ry * (1.2f - yLimit) + yLimit, zRaw).rotateEuler(0f, skyYaw, 0f)
        val proj = cam.project(starW, rect) ?: continue
        val (c, invZ) = proj
        if (c.x < rect.left || c.x > rect.right || c.y < rect.top || c.y > rect.bottom) continue
        val twinkle = if (params.motion) {
            0.38f +
                0.42f * (sin(t * (0.55f + (i % 5) * 0.20f) + rx * 20f) * 0.5f + 0.5f) +
                0.20f * (cos(t * 1.2f + ry * 14f) * 0.5f + 0.5f)
        } else 0.78f
        val (sr, sg, sb) = when (i % 7) {
            0, 1 -> Triple(195, 224, 255)
            2, 3 -> Triple(240, 246, 255)
            4, 5 -> Triple(255, 244, 224)
            else -> Triple(255, 216, 175)
        }
        val rad = when {
            i % 11 == 0 -> (1.6f + invZ * 1.4f).coerceIn(1.6f, 2.6f)
            i % 4 == 0 -> 1.4f
            else -> 0.95f
        }
        drawCircle(rgba(sr, sg, sb, (twinkle * 210f).toInt(), scale), radius = rad, center = c)
        if (!params.lightweight && i % 11 == 0) {
            val spikeLen = 6.0f + twinkle * 4.5f
            val spC = rgba(sr, sg, sb, (twinkle * 125f).toInt(), scale)
            drawLine(spC, Offset(c.x - spikeLen, c.y), Offset(c.x + spikeLen, c.y), strokeWidth = 0.85f)
            drawLine(spC, Offset(c.x, c.y - spikeLen), Offset(c.x, c.y + spikeLen), strokeWidth = 0.85f)
            val dLen = spikeLen * 0.52f
            val dC = rgba(sr, sg, sb, (twinkle * 70f).toInt(), scale)
            drawLine(dC, Offset(c.x - dLen, c.y - dLen), Offset(c.x + dLen, c.y + dLen), strokeWidth = 0.65f)
            drawLine(dC, Offset(c.x + dLen, c.y - dLen), Offset(c.x - dLen, c.y + dLen), strokeWidth = 0.65f)
        }
    }

    if (params.motion) {
        val bucket = floor(t / 9.5f).toLong().coerceAtLeast(0L)
        val localT = t - bucket.toFloat() * 9.5f
        val startDelay = 1.4f + hash11(bucket * 17L + 3L) * 5.0f
        val dt = localT - startDelay
        if (dt in 0f..0.85f) {
            val pProg = dt / 0.85f
            val z0 = 2.8f + hash11(bucket * 11L + 2L) * 1.4f
            val dirX = if (hash11(bucket * 23L + 1L) > 0.45f) 1f else -1f
            val start3 = Vec3((hash11(bucket * 41L + 9L) - 0.5f) * 2.2f, 0.78f, z0)
            val vel3 = Vec3(dirX * 1.25f, -0.52f, -0.55f)
            val head3 = start3.add(vel3.scale(pProg))
            val tail3 = head3.add(vel3.scale(-(0.30f * (1f - pProg * 0.35f))))
            val head = cam.project(head3, rect)?.first
            val tail = cam.project(tail3, rect)?.first
            if (head != null && tail != null) {
                val mid = pProg * 2f - 1f
                val fade = (1f - mid * mid).coerceIn(0f, 1f)
                drawTaperedStreak(head, tail, 1.7f, 0.2f, rgba(245, 252, 255, (fade * 240f).toInt(), scale), Color(150, 210, 255, 0))
                drawRadialGlow(head, 6f, 6f, rgba(225, 245, 255, (fade * 155f).toInt(), scale), 10)
            }
        }
    }
}

private fun DrawScope.drawSculptedVectorCloud(
    c: Offset,
    s: Float,
    lit: Color,
    mid: Color,
    shadow: Color,
) {
    drawRadialGlow(c + Offset(0f, 3.6f * s), 9.5f * s, 3.2f * s, Color(6, 12, 26, 75), 10)
    val ldir = Offset(-0.45f, -0.89f)
    draw3dShadedLobe(c + Offset(-4.4f * s, 1.4f * s), 4.6f * s, 3.8f * s, ldir, mid, shadow, shadow, 10)
    draw3dShadedLobe(c + Offset(4.6f * s, 1.6f * s), 4.2f * s, 3.4f * s, ldir, mid, shadow, shadow, 10)
    draw3dShadedLobe(c + Offset(-0.2f * s, -0.6f * s), 6.2f * s, 5.2f * s, ldir, lit, mid, shadow, 12)
    drawRadialGlow(c + Offset(-1.8f * s, -3.2f * s), 2.6f * s, 1.5f * s, Color(255, 255, 255, 110), 8)
}

fun DrawScope.drawVectorWeatherIcon(
    c: Offset,
    condition: String,
    scale: Float,
    t: Float,
) {
    val low = condition.lowercase()
    val s = scale

    when {
        low.contains("night") || low.contains("moon") -> {
            drawVectorCrescentMoon(
                c + Offset(-0.8f * s, 0.4f * s),
                7.2f * s,
                Color(244, 248, 255),
                Color(150, 185, 245, 95),
                Color(165, 205, 255, 70),
            )
            val sc = Color(230, 244, 255)
            for ((ox, oy, r) in listOf(Triple(5.4f, -4.5f, 2.2f), Triple(3.8f, 3.6f, 1.5f))) {
                val sp = c + Offset(ox * s, oy * s)
                drawLine(sc, Offset(sp.x - r * s, sp.y), Offset(sp.x + r * s, sp.y), strokeWidth = 1.1f * s)
                drawLine(sc, Offset(sp.x, sp.y - r * s), Offset(sp.x, sp.y + r * s), strokeWidth = 1.1f * s)
            }
        }
        low.contains("clear") || low.contains("sun") -> {
            drawRadialGlow(c, 10.5f * s, 10.5f * s, Color(251, 191, 36, 75), 14)
            val baseRot = t * 0.12f
            for (k in 0 until 8) {
                val a = baseRot + k * F_TAU / 8f
                val tail = c + Offset(cos(a) * 6.4f * s, sin(a) * 6.4f * s)
                val head = c + Offset(cos(a) * 9.8f * s, sin(a) * 9.8f * s)
                drawTaperedStreak(head, tail, 0.55f * s, 1.05f * s, Color(253, 224, 71), Color(245, 158, 11))
            }
            draw3dShadedLobe(c, 5.6f * s, 5.6f * s, Offset(-0.5f, -0.86f), Color(254, 243, 199), Color(251, 191, 36), Color(217, 119, 6), 14)
        }
        low.contains("partly") || low.contains("mainly") -> {
            val sunC = c + Offset(-3.8f * s, -3.4f * s)
            drawRadialGlow(sunC, 7.2f * s, 7.2f * s, Color(251, 191, 36, 65), 12)
            draw3dShadedLobe(sunC, 4.2f * s, 4.2f * s, Offset(-0.5f, -0.86f), Color(254, 243, 199), Color(251, 191, 36), Color(217, 119, 6), 12)
            drawSculptedVectorCloud(c + Offset(1.5f * s, 1.8f * s), 0.88f * s, Color.White, Color(220, 232, 248), Color(148, 172, 206))
        }
        low.contains("thunder") || low.contains("storm") -> {
            drawSculptedVectorCloud(c + Offset(0f, -2.2f * s), 0.92f * s, Color(168, 184, 214), Color(108, 124, 158), Color(62, 74, 108))
            drawRadialGlow(c + Offset(-0.2f * s, 4.4f * s), 6.2f * s, 5.8f * s, Color(251, 191, 36, 95), 10)
            val boltPts = listOf(
                c + Offset(0.6f * s, -0.2f * s),
                c + Offset(-2.4f * s, 4.4f * s),
                c + Offset(0.2f * s, 4.4f * s),
                c + Offset(-1.5f * s, 8.8f * s),
                c + Offset(3.0f * s, 3.2f * s),
                c + Offset(0.4f * s, 3.2f * s),
            )
            val hub = c + Offset(0.2f * s, 3.8f * s)
            val verts = FloatArray((1 + boltPts.size) * 2)
            val cols = IntArray(1 + boltPts.size)
            verts[0] = hub.x; verts[1] = hub.y; cols[0] = Color(254, 249, 195).toArgb()
            val edgeC = Color(251, 191, 36).toArgb()
            boltPts.forEachIndexed { idx, pt ->
                verts[(idx + 1) * 2] = pt.x; verts[(idx + 1) * 2 + 1] = pt.y; cols[idx + 1] = edgeC
            }
            val n = boltPts.size
            val idxArr = ShortArray(n * 3)
            for (i in 0 until n) {
                idxArr[i * 3] = 0
                idxArr[i * 3 + 1] = (1 + i).toShort()
                idxArr[i * 3 + 2] = (1 + ((i + 1) % n)).toShort()
            }
            drawTriangleMesh(verts, cols, idxArr)
        }
        low.contains("rain") || low.contains("drizzle") || low.contains("shower") -> {
            drawSculptedVectorCloud(c + Offset(0f, -2.2f * s), 0.92f * s, Color(235, 244, 255), Color(180, 202, 232), Color(112, 140, 182))
            listOf(-3.4f, 0.2f, 3.8f).forEachIndexed { idx, dx ->
                val phase = fract(t * 0.72f + idx * 0.34f)
                val dy = 3.6f + phase * 3.8f
                val m = phase * 2f - 1f
                val fade = (1f - m * m).coerceIn(0.45f, 1.0f)
                val a = (fade * 235f).toInt()
                drawVectorTeardrop(
                    c + Offset((dx - phase * 0.8f) * s, dy * s),
                    1.65f * s,
                    0.20f,
                    Color(56, 189, 248, a),
                    Color(14, 116, 178, a),
                    Color(240, 252, 255, a),
                )
            }
        }
        low.contains("snow") -> {
            drawSculptedVectorCloud(c + Offset(0f, -2.4f * s), 0.88f * s, Color(245, 250, 255), Color(205, 224, 248), Color(138, 168, 206))
            listOf(Triple(-3.6f, 5.0f, 2.3f), Triple(2.8f, 5.8f, 2.6f)).forEachIndexed { idx, (ox, oy, rr) ->
                val fc = c + Offset(ox * s, oy * s)
                val spin = t * 0.28f + idx * 0.9f
                val sc = Color(238, 248, 255)
                for (k in 0 until 3) {
                    val a = spin + k * F_FRAC_PI_3
                    val v = Offset(cos(a) * rr * s, sin(a) * rr * s)
                    drawLine(sc, fc - v, fc + v, strokeWidth = 1.15f * s, cap = StrokeCap.Round)
                }
            }
        }
        low.contains("fog") || low.contains("mist") -> {
            listOf(-3.4f, 0f, 3.4f).forEachIndexed { idx, dy ->
                val shift = sin(t * 0.45f + idx * 1.2f) * 1.1f * s
                val path = Path()
                for (k in 0..6) {
                    val f = k.toFloat() / 6f
                    val lx = (f * 2f - 1f) * 6.8f * s + shift
                    val ly = dy * s + sin(f * F_TAU + t * 0.35f + idx) * 0.7f * s
                    val pt = c + Offset(lx, ly)
                    if (k == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                }
                drawPath(path, Color(212, 226, 244), style = Stroke(width = 1.75f * s, cap = StrokeCap.Round))
            }
        }
        else -> {
            drawSculptedVectorCloud(c + Offset(2.2f * s, -1.6f * s), 0.76f * s, Color(198, 214, 236), Color(148, 170, 202), Color(102, 126, 162))
            drawSculptedVectorCloud(c + Offset(-0.8f * s, 1.2f * s), 0.94f * s, Color(252, 254, 255), Color(216, 230, 248), Color(144, 168, 204))
        }
    }
}
