package com.astryxtv.composelauncher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.astryxtv.composelauncher.data.QrCodeGenerator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val F_PI = PI.toFloat()
private const val F_TAU = (2.0 * PI).toFloat()
private const val F_FRAC_PI_2 = (PI / 2.0).toFloat()
private const val F_FRAC_PI_4 = (PI / 4.0).toFloat()

inline fun DrawScope.inLogicalDp(block: DrawScope.(wDp: Float, hDp: Float) -> Unit) {
    val d = density.coerceAtLeast(1f)
    withTransform({ scale(d, d, Offset.Zero) }) {
        block(size.width / d, size.height / d)
    }
}

fun settingIconColor(kind: Int): Color = when (kind) {
    0 -> Color(56, 189, 248)
    1 -> Color(168, 85, 247)
    2 -> Color(129, 140, 248)
    3, 6 -> Color(96, 165, 250)
    4 -> Color(251, 191, 36)
    5 -> Color(244, 114, 182)
    7 -> Color(52, 211, 153)
    8 -> Color(192, 132, 252)
    9 -> Color(45, 212, 191)
    10 -> Color(148, 163, 184)
    11 -> Color(74, 222, 128)
    12 -> Color(251, 113, 133)
    13 -> Color(56, 189, 248)
    14 -> Color(52, 211, 153)
    15 -> Color(255, 221, 0)
    16 -> Color(56, 189, 248)
    100, 202 -> Color(251, 146, 60)
    101 -> Color(34, 211, 238)
    102 -> Color(52, 211, 153)
    200 -> Color(56, 189, 248)
    201 -> Color(192, 132, 252)
    else -> Color(125, 211, 252)
}

fun themeIconColor(idx: Int, accent: Color): Color = when (idx) {
    0 -> Color(168, 85, 247)
    1 -> Color(251, 191, 36)
    2 -> accent
    3 -> Color(34, 211, 238)
    4 -> Color(244, 114, 182)
    5 -> Color(56, 189, 248)
    6 -> Color(45, 212, 191)
    7 -> Color(129, 140, 248)
    else -> Color(192, 132, 252)
}

fun DrawScope.drawDockIcon(center: Offset, idx: Int, color: Color) {
    val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (idx) {
        0 -> {
            drawCircle(color, radius = 1.8f, center = center + Offset(0f, 5.5f))
            for (r in listOf(5.5f, 9.5f)) {
                val path = Path()
                for (step in 0..20) {
                    val ang = -F_FRAC_PI_4 * 3f + (step / 20f) * F_FRAC_PI_2
                    val pt = center + Offset(cos(ang) * r, sin(ang) * r + 5.5f)
                    if (step == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                }
                drawPath(path, color, style = stroke)
            }
        }
        1 -> {
            val pts = listOf(
                center + Offset(0f, -7.5f),
                center + Offset(6.5f, -4.5f),
                center + Offset(5.5f, 2.5f),
                center + Offset(0f, 7.5f),
                center + Offset(-5.5f, 2.5f),
                center + Offset(-6.5f, -4.5f),
            )
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                close()
            }
            drawPath(path, color.copy(alpha = (color.alpha * (72f / 255f)).coerceIn(0f, 1f)), style = Fill)
            drawPath(path, color, style = Stroke(width = 2.0f, join = StrokeJoin.Round))
        }
        2 -> {
            drawCircle(color, radius = 5.2f, center = center + Offset(-1.5f, -1.5f), style = stroke)
            drawLine(color, center + Offset(2.3f, 2.3f), center + Offset(6.8f, 6.8f), strokeWidth = 2.0f, cap = StrokeCap.Round)
        }
        3 -> {
            val offsets = listOf(
                Offset(-3.4f, -3.4f),
                Offset(3.4f, -3.4f),
                Offset(-3.4f, 3.4f),
                Offset(3.4f, 3.4f),
            )
            for (off in offsets) {
                drawRoundRect(
                    color = color,
                    topLeft = center + off - Offset(2.3f, 2.3f),
                    size = Size(4.6f, 4.6f),
                    cornerRadius = CornerRadius(1.5f, 1.5f),
                )
            }
        }
        5 -> {
            val path = Path()
            for (step in 0..14) {
                val ang = -0.5f + (step / 14f) * 5.0f
                val pt = center + Offset(cos(ang) * 6.0f, sin(ang) * 6.0f)
                if (step == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            drawPath(path, color, style = stroke)
            val tip = center + Offset(cos(-0.5f) * 6.0f, sin(-0.5f) * 6.0f)
            drawLine(color, tip, tip + Offset(-3.8f, -0.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            drawLine(color, tip, tip + Offset(0.5f, -3.8f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        }
        8 -> {
            val left = center.x - 7.0f
            val top = center.y - 5.5f
            val right = center.x + 7.0f
            val bottom = center.y + 4.5f
            val boxPath = Path().apply {
                moveTo(left, top + 2.5f)
                lineTo(left, top)
                lineTo(right, top)
                lineTo(right, bottom)
                lineTo(left + 6.8f, bottom)
            }
            drawPath(boxPath, color, style = stroke)
            val orig = Offset(left + 0.4f, bottom - 0.2f)
            drawCircle(color, radius = 1.3f, center = orig)
            for (r in listOf(3.3f, 5.8f)) {
                val arcPath = Path()
                for (step in 0..6) {
                    val ang = -(step / 6f) * F_FRAC_PI_2
                    val pt = orig + Offset(cos(ang) * r, sin(ang) * r)
                    if (step == 0) arcPath.moveTo(pt.x, pt.y) else arcPath.lineTo(pt.x, pt.y)
                }
                drawPath(arcPath, color, style = Stroke(width = 1.5f, cap = StrokeCap.Round))
            }
            val tri = Path().apply {
                moveTo(center.x + 2.4f, bottom - 1.2f)
                lineTo(center.x + 5.2f, bottom + 2.6f)
                lineTo(center.x - 0.4f, bottom + 2.6f)
                close()
            }
            drawPath(tri, color, style = Fill)
        }
        else -> {
            drawCircle(color, radius = 4.2f, center = center, style = Stroke(width = 2.0f))
            for (k in 0 until 8) {
                val ang = k * F_TAU / 8f
                drawLine(
                    color,
                    center + Offset(cos(ang) * 5.2f, sin(ang) * 5.2f),
                    center + Offset(cos(ang) * 7.8f, sin(ang) * 7.8f),
                    strokeWidth = 2.1f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

fun DrawScope.drawActionIcon(c: Offset, id: String, color: Color) {
    val s = Stroke(width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (id) {
        "open" -> {
            val path = Path().apply {
                moveTo(c.x - 3.5f, c.y - 5.0f)
                lineTo(c.x + 5.0f, c.y)
                lineTo(c.x - 3.5f, c.y + 5.0f)
                close()
            }
            drawPath(path, color, style = Fill)
        }
        "pin" -> {
            val path = Path()
            for (k in 0 until 10) {
                val r = if (k % 2 == 0) 6.0f else 2.6f
                val a = -F_FRAC_PI_2 + k * F_TAU / 10f
                val pt = c + Offset(cos(a) * r, sin(a) * r)
                if (k == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            path.close()
            drawPath(path, color, style = s)
        }
        "left" -> {
            drawLine(color, c + Offset(4.5f, 0f), c + Offset(-4.5f, 0f), strokeWidth = 1.6f)
            val p = Path().apply {
                moveTo(c.x - 1.0f, c.y - 4.0f)
                lineTo(c.x - 4.8f, c.y)
                lineTo(c.x - 1.0f, c.y + 4.0f)
            }
            drawPath(p, color, style = s)
        }
        "right" -> {
            drawLine(color, c + Offset(-4.5f, 0f), c + Offset(4.5f, 0f), strokeWidth = 1.6f)
            val p = Path().apply {
                moveTo(c.x + 1.0f, c.y - 4.0f)
                lineTo(c.x + 4.8f, c.y)
                lineTo(c.x + 1.0f, c.y + 4.0f)
            }
            drawPath(p, color, style = s)
        }
        "rename" -> {
            drawLine(color, c + Offset(-4.5f, 4.5f), c + Offset(4.0f, -4.0f), strokeWidth = 2.0f, cap = StrokeCap.Round)
            drawLine(color, c + Offset(-5.0f, 5.0f), c + Offset(-2.0f, 5.0f), strokeWidth = 1.6f)
        }
        "hide" -> drawSettingIcon(c, 12, color)
        "info" -> {
            drawCircle(color, radius = 5.8f, center = c, style = s)
            drawCircle(color, radius = 1.1f, center = c + Offset(0f, -2.4f))
            drawLine(color, c + Offset(0f, -0.3f), c + Offset(0f, 3.2f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        }
        "force_stop" -> {
            drawCircle(color, radius = 5.8f, center = c, style = s)
            drawRoundRect(
                color,
                topLeft = c - Offset(2.4f, 2.4f),
                size = Size(4.8f, 4.8f),
                cornerRadius = CornerRadius(1f, 1f),
            )
        }
        "uninstall" -> {
            drawLine(color, c + Offset(-5.0f, -3.5f), c + Offset(5.0f, -3.5f), strokeWidth = 1.6f)
            drawRoundRect(
                color,
                topLeft = c + Offset(-3.75f, -2.9f),
                size = Size(7.5f, 8.2f),
                cornerRadius = CornerRadius(1f, 1f),
                style = s,
            )
            drawLine(color, c + Offset(-2.0f, -5.2f), c + Offset(2.0f, -5.2f), strokeWidth = 1.6f)
        }
        else -> drawCircle(color, radius = 4.5f, center = c, style = s)
    }
}

fun DrawScope.drawThemeIcon(c: Offset, row: Int, color: Color, accent: Color) {
    val s = Stroke(width = 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (row) {
        0 -> drawDockIcon(c, 3, color)
        1 -> drawSettingIcon(c, 4, color)
        2 -> {
            drawCircle(accent, radius = 4.5f, center = c)
            drawCircle(color, radius = 6.2f, center = c, style = Stroke(width = 1.3f))
        }
        3 -> {
            drawCircle(color, radius = 2.0f, center = c)
            drawCircle(color, radius = 4.5f, center = c, style = Stroke(width = 1.2f))
            drawCircle(color.copy(alpha = 150f / 255f * color.alpha), radius = 6.8f, center = c, style = Stroke(width = 1.0f))
        }
        4 -> {
            drawRoundRect(
                color.copy(alpha = 140f / 255f * color.alpha),
                topLeft = c + Offset(-5.75f, -1.75f),
                size = Size(8.5f, 6.5f),
                cornerRadius = CornerRadius(2f, 2f),
                style = Stroke(width = 1.2f),
            )
            drawRoundRect(
                color,
                topLeft = c + Offset(-2.75f, -4.75f),
                size = Size(8.5f, 6.5f),
                cornerRadius = CornerRadius(2f, 2f),
                style = s,
            )
        }
        5 -> {
            drawCircle(color, radius = 4.4f, center = c + Offset(-2.4f, 0f), style = s)
            drawCircle(color.copy(alpha = 90f / 255f * color.alpha), radius = 4.4f, center = c + Offset(2.4f, 0f))
            drawCircle(color, radius = 4.4f, center = c + Offset(2.4f, 0f), style = s)
        }
        6 -> {
            drawCircle(color, radius = 5.6f, center = c, style = s)
            drawRoundRect(color, topLeft = c + Offset(0f, -4.6f), size = Size(4.8f, 9.2f), cornerRadius = CornerRadius(2f, 2f))
        }
        7 -> {
            drawCircle(color.copy(alpha = 170f / 255f * color.alpha), radius = 2.8f, center = c + Offset(-3.0f, -2.0f))
            drawCircle(color.copy(alpha = 130f / 255f * color.alpha), radius = 2.2f, center = c + Offset(3.2f, -1.2f))
            drawCircle(color.copy(alpha = 210f / 255f * color.alpha), radius = 2.6f, center = c + Offset(0.2f, 3.2f))
        }
        else -> {
            drawLine(color, c + Offset(-5.5f, -2.8f), c + Offset(3.5f, -2.8f), strokeWidth = 1.5f, cap = StrokeCap.Round)
            drawLine(color, c + Offset(-3.5f, 0.2f), c + Offset(5.5f, 0.2f), strokeWidth = 1.5f, cap = StrokeCap.Round)
            drawLine(color, c + Offset(-5.0f, 3.2f), c + Offset(2.5f, 3.2f), strokeWidth = 1.5f, cap = StrokeCap.Round)
        }
    }
}

fun DrawScope.drawSettingIcon(c: Offset, kind: Int, color: Color) {
    val s = Stroke(width = 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (kind) {
        0 -> {
            drawRoundRect(color, topLeft = c - Offset(6f, 4.5f), size = Size(12f, 9f), cornerRadius = CornerRadius(2f, 2f), style = s)
            drawLine(color, c + Offset(-3.5f, 2.2f), c + Offset(3.5f, 2.2f), strokeWidth = 1.5f)
        }
        1 -> {
            drawCircle(color, radius = 5.5f, center = c, style = s)
            drawCircle(color, radius = 2.2f, center = c)
        }
        2 -> {
            drawLine(color, c + Offset(-5.0f, -3.5f), c + Offset(5.0f, -3.5f), strokeWidth = 1.5f)
            drawLine(color, c + Offset(-5.0f, 0f), c + Offset(2.5f, 0f), strokeWidth = 1.5f)
            drawLine(color, c + Offset(-5.0f, 3.5f), c + Offset(0f, 3.5f), strokeWidth = 1.5f)
        }
        3, 6 -> {
            drawCircle(color, radius = 5.5f, center = c, style = s)
            drawLine(color, c, c + Offset(0f, -3.2f), strokeWidth = 1.5f, cap = StrokeCap.Round)
            drawLine(color, c, c + Offset(2.6f, 1.0f), strokeWidth = 1.5f, cap = StrokeCap.Round)
        }
        4 -> {
            drawCircle(color, radius = 3.0f, center = c, style = s)
            for (k in 0 until 8) {
                val a = k * F_TAU / 8f
                drawLine(color, c + Offset(cos(a) * 4.5f, sin(a) * 4.5f), c + Offset(cos(a) * 6.2f, sin(a) * 6.2f), strokeWidth = 1.3f, cap = StrokeCap.Round)
            }
        }
        5 -> {
            drawLine(color, c + Offset(-4.5f, -4.0f), c + Offset(4.5f, -4.0f), strokeWidth = 1.7f, cap = StrokeCap.Round)
            drawLine(color, c + Offset(0f, -4.0f), c + Offset(0f, 4.8f), strokeWidth = 1.7f, cap = StrokeCap.Round)
        }
        7 -> {
            drawLine(color, c + Offset(-4.0f, 4.0f), c + Offset(-4.0f, 1.0f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            drawLine(color, c + Offset(0f, 4.0f), c + Offset(0f, -1.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            drawLine(color, c + Offset(4.0f, 4.0f), c + Offset(4.0f, -4.0f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        }
        8 -> {
            val path = Path()
            for (step in 0..24) {
                val ang = -0.8f + (step / 24f) * 4.2f
                val pt = c + Offset(cos(ang) * 5.0f, sin(ang) * 5.0f)
                if (step == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            drawPath(path, color, style = Stroke(width = 1.7f, cap = StrokeCap.Round))
        }
        9 -> {
            drawRoundRect(color, topLeft = c - Offset(3.75f, 5.75f), size = Size(7.5f, 11.5f), cornerRadius = CornerRadius(2f, 2f), style = s)
            drawCircle(color, radius = 1.0f, center = c + Offset(0f, 3.6f))
        }
        10, 101 -> {
            drawRoundRect(color, topLeft = c - Offset(3.6f, 3.6f), size = Size(7.2f, 7.2f), cornerRadius = CornerRadius(1f, 1f), style = s)
            for (d in listOf(-2.0f, 2.0f)) {
                drawLine(color, c + Offset(d, -3.8f), c + Offset(d, -5.8f), strokeWidth = 1.5f)
                drawLine(color, c + Offset(d, 3.8f), c + Offset(d, 5.8f), strokeWidth = 1.5f)
                drawLine(color, c + Offset(-3.8f, d), c + Offset(-5.8f, d), strokeWidth = 1.5f)
                drawLine(color, c + Offset(3.8f, d), c + Offset(5.8f, d), strokeWidth = 1.5f)
            }
        }
        11 -> {
            val roof = Path().apply {
                moveTo(c.x - 5.5f, c.y)
                lineTo(c.x, c.y - 5.2f)
                lineTo(c.x + 5.5f, c.y)
            }
            drawPath(roof, color, style = s)
            drawRoundRect(color, topLeft = c + Offset(-3.7f, -0.2f), size = Size(7.4f, 5.2f), cornerRadius = CornerRadius(1f, 1f), style = s)
        }
        12 -> {
            val topArc = Path().apply {
                moveTo(c.x - 5.8f, c.y)
                lineTo(c.x, c.y - 3.8f)
                lineTo(c.x + 5.8f, c.y)
            }
            val botArc = Path().apply {
                moveTo(c.x - 5.8f, c.y)
                lineTo(c.x, c.y + 3.8f)
                lineTo(c.x + 5.8f, c.y)
            }
            drawPath(topArc, color, style = s)
            drawPath(botArc, color, style = s)
            drawCircle(color, radius = 1.8f, center = c)
        }
        13 -> {
            drawLine(color, c + Offset(0f, -5.2f), c + Offset(0f, 1.8f), strokeWidth = 1.7f, cap = StrokeCap.Round)
            val arrow = Path().apply {
                moveTo(c.x - 3.2f, c.y - 0.8f)
                lineTo(c.x, c.y + 2.2f)
                lineTo(c.x + 3.2f, c.y - 0.8f)
            }
            drawPath(arrow, color, style = Stroke(width = 1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val tray = Path().apply {
                moveTo(c.x - 5.0f, c.y + 2.8f)
                lineTo(c.x - 5.0f, c.y + 5.0f)
                lineTo(c.x + 5.0f, c.y + 5.0f)
                lineTo(c.x + 5.0f, c.y + 2.8f)
            }
            drawPath(tray, color, style = s)
        }
        14 -> {
            val path = Path()
            for (step in 0..24) {
                val ang = F_PI * 0.85f + (step / 24f) * F_PI * 1.3f
                val pt = c + Offset(cos(ang) * 5.4f, sin(ang) * 5.4f)
                if (step == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            drawPath(path, color, style = s)
            drawLine(color, c + Offset(0f, 1.2f), c + Offset(3.6f, -2.8f), strokeWidth = 1.7f, cap = StrokeCap.Round)
            drawCircle(color, radius = 1.4f, center = c + Offset(0f, 1.2f))
        }
        15 -> {
            drawRoundRect(color, topLeft = c + Offset(-4.7f, -3.2f), size = Size(7.4f, 6.8f), cornerRadius = CornerRadius(2f, 2f), style = s)
            drawRoundRect(color, topLeft = c + Offset(2.6f, -1.9f), size = Size(2.8f, 3.8f), cornerRadius = CornerRadius(2f, 2f), style = s)
            drawLine(color, c + Offset(-5.2f, 5.0f), c + Offset(4.2f, 5.0f), strokeWidth = 1.5f)
            drawLine(color, c + Offset(-2.2f, -4.4f), c + Offset(-2.2f, -5.8f), strokeWidth = 1.3f, cap = StrokeCap.Round)
            drawLine(color, c + Offset(0.6f, -4.4f), c + Offset(0.6f, -5.8f), strokeWidth = 1.3f, cap = StrokeCap.Round)
        }
        100, 202 -> {
            drawRoundRect(color, topLeft = c + Offset(-5.75f, -4.8f), size = Size(11.5f, 7.6f), cornerRadius = CornerRadius(2f, 2f), style = s)
            drawLine(color, c + Offset(-3.2f, 4.8f), c + Offset(3.2f, 4.8f), strokeWidth = 1.5f, cap = StrokeCap.Round)
        }
        102 -> {
            drawRoundRect(color, topLeft = c - Offset(5.5f, 3.75f), size = Size(11.0f, 7.5f), cornerRadius = CornerRadius(2f, 2f), style = s)
            drawCircle(color, radius = 1.2f, center = c + Offset(3.0f, 0f))
            drawLine(color, c + Offset(-3.5f, 0f), c + Offset(0.5f, 0f), strokeWidth = 1.5f)
        }
        200 -> drawDockIcon(c, 0, color)
        201 -> drawDockIcon(c, 3, color)
        16 -> drawDockIcon(c, 8, color)
        else -> drawDockIcon(c, 6, color)
    }
}

@Composable
fun QrCodeView(
    matrix: QrCodeGenerator.QrMatrix,
    sizeDp: Dp = 152.dp,
    modifier: Modifier = Modifier,
) {
    // ISO/IEC 18004 standard 4-module quiet zone; build a single cached Path per (matrix, size)
    val cache = remember(matrix) {
        object {
            var lastW = -1f
            var lastH = -1f
            val path = Path()
        }
    }
    Canvas(modifier = modifier.size(sizeDp)) {
        val quiet = 4
        val total = matrix.size + quiet * 2
        val cell = minOf(size.width, size.height) / total.toFloat()
        val ox = (size.width - cell * total) * 0.5f
        val oy = (size.height - cell * total) * 0.5f
        if (cache.lastW != size.width || cache.lastH != size.height) {
            cache.lastW = size.width
            cache.lastH = size.height
            cache.path.reset()
            for (y in 0 until matrix.size) {
                val top = oy + (y + quiet) * cell
                val bottom = top + cell + 0.35f
                var x = 0
                while (x < matrix.size) {
                    if (matrix.get(x, y)) {
                        val startX = x
                        while (x + 1 < matrix.size && matrix.get(x + 1, y)) x++
                        val left = ox + (startX + quiet) * cell
                        val right = ox + (x + 1 + quiet) * cell + 0.35f
                        cache.path.addRect(Rect(left, top, right, bottom))
                    }
                    x++
                }
            }
        }
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(ox, oy),
            size = Size(cell * total, cell * total),
            cornerRadius = CornerRadius(cell * 1.6f, cell * 1.6f),
        )
        drawPath(cache.path, Color(15, 23, 42))
    }
}
