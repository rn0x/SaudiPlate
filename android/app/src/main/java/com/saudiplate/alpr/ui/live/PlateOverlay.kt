package com.saudiplate.alpr.ui.live

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Draws detections on top of a FILL_CENTER preview. Coordinates are in the
 * analysis bitmap's pixel space; the transform below reproduces the preview's
 * center-crop mapping.
 */
@Composable
fun PlateOverlay(
    detections: List<OverlayPlate>,
    frameWidth: Int,
    frameHeight: Int,
    modifier: Modifier = Modifier,
    fitMode: Boolean = false,
) {
    val density = LocalDensity.current
    val textSize = with(density) { 14.sp.toPx() }
    val smallSize = with(density) { 12.sp.toPx() }
    val padding = with(density) { 6.dp.toPx() }
    val lineGap = with(density) { 2.dp.toPx() }
    val stroke = with(density) { 2.5.dp.toPx() }
    val corner = with(density) { 6.dp.toPx() }

    val arabicPaint = remember(textSize) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            this.textSize = textSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    val latinPaint = remember(smallSize) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            this.textSize = smallSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
    }
    Canvas(modifier = modifier) {
        if (frameWidth <= 0 || frameHeight <= 0 || detections.isEmpty()) return@Canvas
        val scale = if (fitMode) {
            minOf(size.width / frameWidth, size.height / frameHeight)
        } else {
            max(size.width / frameWidth, size.height / frameHeight)
        }
        val dx = (size.width - frameWidth * scale) / 2f
        val dy = (size.height - frameHeight * scale) / 2f

        detections.take(4).forEach { det ->
            val left = det.box.left * scale + dx
            val top = det.box.top * scale + dy
            val right = det.box.right * scale + dx
            val bottom = det.box.bottom * scale + dy
            if (right <= left || bottom <= top) return@forEach

            val color = when {
                det.valid && det.stable -> Color(0xFF22C55E)
                det.valid -> Color(0xFF93C5FD)
                else -> Color(0xFFF59E0B)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(right - left, bottom - top),
                cornerRadius = CornerRadius(corner, corner),
                style = Stroke(width = stroke),
            )

            val arabic = det.arabic.ifBlank { det.latin }
            val latin = "${det.latin}  ${(det.confidence * 100).roundToInt()}%"
            val textWidth = max(
                arabicPaint.measureText(arabic),
                latinPaint.measureText(latin),
            )
            val labelWidth = textWidth + padding * 2
            val labelHeight = textSize + smallSize + padding * 2 + lineGap
            var labelLeft = left
            if (labelLeft + labelWidth > size.width) labelLeft = size.width - labelWidth
            labelLeft = labelLeft.coerceAtLeast(0f)
            var labelTop = top - labelHeight - with(density) { 4.dp.toPx() }
            if (labelTop < 0f) labelTop = (bottom + with(density) { 4.dp.toPx() })
                .coerceAtMost(size.height - labelHeight)

            drawRoundRect(
                color = Color(0xE60B1220),
                topLeft = Offset(labelLeft, labelTop),
                size = Size(labelWidth, labelHeight),
                cornerRadius = CornerRadius(corner, corner),
            )
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.drawText(arabic, labelLeft + padding, labelTop + padding + textSize, arabicPaint)
                latinPaint.color = android.graphics.Color.parseColor(
                    when {
                        det.valid && det.stable -> "#86EFAC"
                        det.valid -> "#BFDBFE"
                        else -> "#FCD34D"
                    },
                )
                native.drawText(
                    latin,
                    labelLeft + padding,
                    labelTop + padding + textSize + lineGap + smallSize,
                    latinPaint,
                )
            }
        }
    }
}
