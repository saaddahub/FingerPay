package pk.fingerpay.terminal.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

enum class Glyph { Home, Sell, List, Settings, Thumb, Snow, Thaw, Refresh, Close, Back, Lock,
    Send, Receive, Plus, Bill, Bell, User, Check, Electricity, Gas, Internet, Mobile, Eye, EyeOff, Wave }

/** The wallet's icons: the same paths as the web wallet (src/app/mobile/parts.tsx). */
private val svg = mapOf(
    Glyph.Send to "M6 18 18 6M7 6h11v11",
    Glyph.Receive to "M18 6 6 18M6 7v11h11",
    Glyph.Plus to "M12 5v14M5 12h14",
    Glyph.Bill to "M6 3h12v18l-3-2-3 2-3-2-3 2V3Zm3 5h6m-6 4h6",
    Glyph.Bell to "M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M10 21h4",
    Glyph.User to "M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8ZM4 21a8 8 0 0 1 16 0",
    Glyph.Check to "M5 12.5l4.5 4.5L19 7.5",
    Glyph.Electricity to "M13 3 5 14h6l-1 7 8-11h-6l1-7Z",
    Glyph.Gas to "M12 3c1 4 5 5.5 5 10.5a5 5 0 0 1-10 0c0-2 1-3.5 2-4.5.3 1.5 1 2.2 1.8 2.5C10.5 8.5 10.5 5.5 12 3Z",
    Glyph.Internet to "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18ZM3 12h18M12 3c3.5 4 3.5 14 0 18M12 3c-3.5 4-3.5 14 0 18",
    Glyph.Mobile to "M8 3h8a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Zm3 15h2",
    Glyph.Eye to "M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6-10-6-10-6ZM15 12a3 3 0 1 0-6 0 3 3 0 0 0 6 0Z",
    Glyph.EyeOff to "M3 3l18 18M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6-10-6-10-6ZM15 12a3 3 0 1 0-6 0 3 3 0 0 0 6 0Z",
    Glyph.Wave to "M6 9c1.8 1.5 1.8 4.5 0 6m4-8c2.9 2.7 2.9 7.3 0 10m4-12c4 3.8 4 10.2 0 14",
)

/** One drawn icon family, 1.5 dp strokes on a 24-unit grid (matches the web's Lucide weight, SYSTEM.md §8). */
@Composable
fun Icon(glyph: Glyph, tint: Color, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    if (glyph == Glyph.Thumb) return Coin(modifier.size(size), color = tint)
    svg[glyph]?.let { d ->
        val shape = remember(d) { PathParser().parsePathString(d).toPath() }
        return Canvas(modifier.size(size)) {
            scale(this.size.minDimension / 24f, Offset.Zero) { drawPath(shape, tint, style = Stroke(width = 1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        }
    }
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        val stroke = Stroke(width = 1.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(tint, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), stroke.width, StrokeCap.Round)
        fun path(block: Path.() -> Unit) = drawPath(Path().apply(block), tint, style = stroke)
        when (glyph) {
            Glyph.Home -> path { moveTo(4 * u, 11 * u); lineTo(12 * u, 4 * u); lineTo(20 * u, 11 * u); moveTo(6 * u, 9.5f * u); lineTo(6 * u, 20 * u); lineTo(18 * u, 20 * u); lineTo(18 * u, 9.5f * u) }
            Glyph.Sell -> { for (r in 0..2) for (c in 0..2) drawCircle(tint, 1.4f * u, Offset((7 + c * 5) * u, (7 + r * 5) * u)) }
            Glyph.List -> { line(8f, 7f, 20f, 7f); line(8f, 12f, 20f, 12f); line(8f, 17f, 20f, 17f); drawCircle(tint, 1f * u, Offset(4.5f * u, 7 * u)); drawCircle(tint, 1f * u, Offset(4.5f * u, 12 * u)); drawCircle(tint, 1f * u, Offset(4.5f * u, 17 * u)) }
            Glyph.Settings -> { line(4f, 8f, 20f, 8f); line(4f, 16f, 20f, 16f); drawCircle(tint, 2.4f * u, Offset(9 * u, 8 * u), style = stroke); drawCircle(tint, 2.4f * u, Offset(15 * u, 16 * u), style = stroke) }
            Glyph.Snow -> snow(u, tint, stroke)
            Glyph.Thaw -> { snow(u, tint.copy(alpha = 0.45f), stroke); line(5f, 19f, 19f, 5f) }
            Glyph.Refresh -> path { addArc(androidx.compose.ui.geometry.Rect(5 * u, 5 * u, 19 * u, 19 * u), -60f, 300f); moveTo(16 * u, 4 * u); lineTo(18.8f * u, 6.2f * u); lineTo(16 * u, 9 * u) }
            Glyph.Close -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            Glyph.Back -> path { moveTo(15 * u, 5 * u); lineTo(8 * u, 12 * u); lineTo(15 * u, 19 * u) }
            Glyph.Lock -> { path { addRoundRect(androidx.compose.ui.geometry.RoundRect(5 * u, 11 * u, 19 * u, 20 * u, 2 * u, 2 * u)) }; path { moveTo(8 * u, 11 * u); lineTo(8 * u, 8 * u); cubicTo(8 * u, 3 * u, 16 * u, 3 * u, 16 * u, 8 * u); lineTo(16 * u, 11 * u) } }
            else -> Unit // drawn above
        }
    }
}

private fun DrawScope.snow(u: Float, tint: Color, stroke: Stroke) {
    val c = Offset(12 * u, 12 * u)
    for (i in 0 until 6) {
        val a = i * Math.PI.toFloat() / 3f
        val end = Offset(c.x + cos(a) * 8 * u, c.y + sin(a) * 8 * u)
        drawLine(tint, c, end, stroke.width, StrokeCap.Round)
        val mid = Offset(c.x + cos(a) * 5 * u, c.y + sin(a) * 5 * u)
        drawLine(tint, mid, Offset(mid.x + cos(a + 0.8f) * 2.2f * u, mid.y + sin(a + 0.8f) * 2.2f * u), stroke.width, StrokeCap.Round)
        drawLine(tint, mid, Offset(mid.x + cos(a - 0.8f) * 2.2f * u, mid.y + sin(a - 0.8f) * 2.2f * u), stroke.width, StrokeCap.Round)
    }
}
