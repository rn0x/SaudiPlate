package com.saudiplate.alpr.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import com.saudiplate.alpr.R
import com.saudiplate.alpr.data.local.PlateEntity
import com.saudiplate.alpr.data.local.SightingEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

/**
 * Renders a single, share-ready PNG card for a plate. The card is intentionally
 * self-contained: plate image, Arabic/Latin plate, confidence, city/country,
 * GPS coordinates, time, camera source and watchlist state. Nothing is uploaded
 * anywhere; the bitmap is drawn and written to the app cache on the device.
 */
@Singleton
class ShareCardGenerator @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val dateFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy/MM/dd HH:mm", Locale("ar", "SA"))
    }

    private val tfRegular: Typeface =
        ResourcesCompat.getFont(context, R.font.tajawal_regular)
            ?: Typeface.create("sans-serif", Typeface.NORMAL)
    private val tfMedium: Typeface =
        ResourcesCompat.getFont(context, R.font.tajawal_medium)
            ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val tfBold: Typeface =
        ResourcesCompat.getFont(context, R.font.tajawal_bold)
            ?: Typeface.create("sans-serif", Typeface.BOLD)

    suspend fun generate(
        plate: PlateEntity,
        sightings: List<SightingEntity>,
    ): File = withContext(Dispatchers.IO) {
        val latest = sightings.firstOrNull()
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBackground(canvas)
        drawHeader(canvas)
        drawHero(canvas, latest)
        drawPlateCard(canvas, plate, latest)
        drawStats(canvas, plate)
        drawRecentStrip(canvas, sightings)
        drawDetails(canvas, sightings)
        drawFooter(canvas)

        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val safeKey = plate.plateKey.replace(Regex("[^A-Za-z0-9]"), "_").ifBlank { "plate" }
        val file = File(dir, "saudiplate_card_${safeKey}_${System.currentTimeMillis()}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        file
    }

    private fun drawBackground(canvas: Canvas) {
        canvas.drawColor(BG)
        canvas.drawRect(
            0f,
            0f,
            WIDTH.toFloat(),
            HEIGHT.toFloat(),
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    WIDTH * 0.92f,
                    HEIGHT * 0.06f,
                    WIDTH * 0.78f,
                    intArrayOf(0x3322C55E, 0x00070B14),
                    null,
                    Shader.TileMode.CLAMP,
                )
            },
        )
        canvas.drawRect(
            0f,
            0f,
            WIDTH.toFloat(),
            HEIGHT.toFloat(),
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    WIDTH * 0.02f,
                    HEIGHT * 0.96f,
                    WIDTH * 0.72f,
                    intArrayOf(0x331D4ED8, 0x00070B14),
                    null,
                    Shader.TileMode.CLAMP,
                )
            },
        )
        val dot = fill(0x0AFFFFFF)
        var y = 36f
        while (y < HEIGHT) {
            var x = 36f
            while (x < WIDTH) {
                canvas.drawCircle(x, y, 1.1f, dot)
                x += 48f
            }
            y += 48f
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), 6f, fill(ACCENT))
    }

    private fun drawHeader(canvas: Canvas) {
        val logo = RectF(56f, 38f, 110f, 92f)
        canvas.drawRoundRect(logo, 15f, 15f, fill(0xFF13251C.toInt()))
        canvas.drawRoundRect(logo, 15f, 15f, stroke(0x5522C55E, 1.5f))
        drawPlateGlyph(canvas, logo.centerX(), logo.centerY(), 36f)

        drawBlock(
            canvas,
            "SaudiPlate",
            textPaint(27f, TEXT, bold = true),
            124f,
            42f,
            520,
            Layout.Alignment.ALIGN_NORMAL,
            rtl = false,
        )
        drawBlock(
            canvas,
            "بطاقة قراءة لوحة",
            textPaint(17f, MUTED, medium = true),
            124f,
            76f,
            520,
            Layout.Alignment.ALIGN_NORMAL,
            rtl = true,
        )
    }

    private fun drawHero(canvas: Canvas, latest: SightingEntity?) {
        val rect = RectF(56f, 112f, 1024f, 636f)
        canvas.drawRoundRect(
            RectF(rect.left + 4f, rect.top + 9f, rect.right + 4f, rect.bottom + 9f),
            36f,
            36f,
            fill(0x66000000),
        )
        val clip = Path().apply { addRoundRect(rect, 36f, 36f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(rect, fill(SURFACE))

        val full = latest?.fullImagePath?.takeIf { it.isNotBlank() }
        val plateImage = latest?.plateImagePath?.takeIf { it.isNotBlank() }
        val path = full ?: plateImage
        val bitmap = path?.let { decode(it, 1200) }
        if (bitmap != null) {
            val crop = full != null
            val scale = if (crop) {
                max(rect.width() / bitmap.width, rect.height() / bitmap.height)
            } else {
                min(rect.width() / bitmap.width, rect.height() / bitmap.height)
            }
            val dw = bitmap.width * scale
            val dh = bitmap.height * scale
            val left = rect.left + (rect.width() - dw) / 2f
            val top = rect.top + (rect.height() - dh) / 2f
            canvas.drawBitmap(
                bitmap,
                null,
                RectF(left, top, left + dw, top + dh),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
            bitmap.recycle()
        } else {
            drawImagePlaceholder(canvas, rect)
        }

        val gradient = LinearGradient(
            rect.left,
            rect.bottom - 270f,
            rect.left,
            rect.bottom,
            intArrayOf(0x00070B14, 0xE6070B14.toInt()),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(
            rect.left,
            rect.bottom - 270f,
            rect.right,
            rect.bottom,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = gradient },
        )

        val badge = RectF(rect.right - 260f, rect.top + 24f, rect.right - 24f, rect.top + 78f)
        canvas.drawRoundRect(badge, 27f, 27f, fill(0xCC0B1220.toInt()))
        canvas.drawRoundRect(badge, 27f, 27f, stroke(0x3322C55E, 1.5f))
        drawIcon(canvas, Icon.CHECK, badge.right - 26f, badge.centerY(), 24f, ACCENT_SOFT)
        drawBlock(
            canvas,
            "تم التحليل محلياً",
            textPaint(18f, TEXT, medium = true),
            badge.left + 16f,
            badge.top + 12f,
            (badge.width() - 58).toInt(),
            Layout.Alignment.ALIGN_NORMAL,
            rtl = true,
        )

        val seen = latest?.let { dateFormat.get()!!.format(Date(it.seenAt)) } ?: "—"
        drawBlock(
            canvas,
            "آخر رؤية  •  $seen",
            textPaint(22f, 0xFFE2E8F0.toInt(), medium = true),
            rect.left + 28f,
            rect.bottom - 48f,
            900,
            Layout.Alignment.ALIGN_NORMAL,
            rtl = true,
        )
        canvas.restore()
    }

    private fun drawImagePlaceholder(canvas: Canvas, rect: RectF) {
        canvas.drawRect(rect, fill(0xFF0B1220.toInt()))
        drawPlateGlyph(canvas, rect.centerX(), rect.centerY() - 16f, 200f)
        drawBlock(
            canvas,
            "لا توجد صورة محفوظة",
            textPaint(26f, MUTED, medium = true),
            rect.left + 100f,
            rect.centerY() + 96f,
            (rect.width() - 200).toInt(),
            Layout.Alignment.ALIGN_CENTER,
            rtl = true,
        )
    }

    private fun drawPlateCard(
        canvas: Canvas,
        plate: PlateEntity,
        latest: SightingEntity?,
    ) {
        val rect = RectF(56f, 660f, 1024f, 884f)
        canvas.drawRoundRect(
            RectF(rect.left + 4f, rect.top + 8f, rect.right + 4f, rect.bottom + 8f),
            28f,
            28f,
            fill(0x66000000),
        )
        // A light card keeps the real plate crop readable while the rest of
        // the share image stays dark.
        canvas.drawRoundRect(rect, 28f, 28f, fill(0xFFF8FAFC.toInt()))
        canvas.drawRoundRect(rect, 28f, 28f, stroke(0xFFE2E8F0.toInt(), 1.5f))

        val imageRect = RectF(76f, 680f, 556f, 864f)
        val path = latest?.plateImagePath?.takeIf { it.isNotBlank() }
        val bitmap = path?.let { decode(it, 900) }
        if (bitmap != null) {
            val clip = Path().apply { addRoundRect(imageRect, 18f, 18f, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clip)
            canvas.drawRect(imageRect, fill(0xFF0B1220.toInt()))
            val scale = max(
                imageRect.width() / bitmap.width,
                imageRect.height() / bitmap.height,
            )
            val drawWidth = bitmap.width * scale
            val drawHeight = bitmap.height * scale
            val left = imageRect.left + (imageRect.width() - drawWidth) / 2f
            val top = imageRect.top + (imageRect.height() - drawHeight) / 2f
            canvas.drawBitmap(
                bitmap,
                null,
                RectF(left, top, left + drawWidth, top + drawHeight),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
            canvas.restore()
            bitmap.recycle()
        } else {
            canvas.drawRoundRect(imageRect, 18f, 18f, fill(0xFF0B1220.toInt()))
            drawBlock(
                canvas,
                "لا توجد صورة محفوظة للوحة",
                textPaint(20f, MUTED, medium = true),
                imageRect.left + 18f,
                imageRect.centerY() - 14f,
                (imageRect.width() - 36).toInt(),
                Layout.Alignment.ALIGN_CENTER,
                rtl = true,
            )
        }

        drawBlock(
            canvas,
            plate.displayArabic,
            textPaint(44f, 0xFF0F172A.toInt(), bold = true),
            584f,
            690f,
            412,
            Layout.Alignment.ALIGN_NORMAL,
            rtl = true,
        )
        drawBlock(
            canvas,
            plate.latin,
            textPaint(30f, 0xFF334155.toInt(), bold = true),
            584f,
            756f,
            412,
            Layout.Alignment.ALIGN_NORMAL,
            rtl = false,
        )

        val confidence = RectF(584f, 806f, 758f, 848f)
        canvas.drawRoundRect(confidence, 21f, 21f, fill(0xFFDCFCE7.toInt()))
        drawBlock(
            canvas,
            "دقة ${(plate.bestConfidence * 100).toInt()}%",
            textPaint(18f, 0xFF15803D.toInt(), medium = true),
            confidence.left + 14f,
            confidence.top + 9f,
            (confidence.width() - 28).toInt(),
            Layout.Alignment.ALIGN_NORMAL,
            rtl = true,
        )
        if (plate.isWatchlisted) {
            val pill = RectF(780f, 806f, 1002f, 848f)
            canvas.drawRoundRect(pill, 21f, 21f, fill(0xFFFEF3C7.toInt()))
            drawBlock(
                canvas,
                "★  لوحة مراقبة",
                textPaint(18f, 0xFFB45309.toInt(), medium = true),
                pill.left + 12f,
                pill.top + 9f,
                (pill.width() - 24).toInt(),
                Layout.Alignment.ALIGN_NORMAL,
                rtl = true,
            )
        }
    }

    private fun drawStats(canvas: Canvas, plate: PlateEntity) {
        val items = listOf(
            StatItem(Icon.EYE, "المشاهدات", plate.sightingCount.toString()),
            StatItem(Icon.REPEAT, "التكرار", plate.repeatCount.toString()),
            StatItem(Icon.STAR, "الحالة", if (plate.isWatchlisted) "مراقبة" else "عادية"),
            StatItem(Icon.CLOCK, "آخر رؤية", shortAgo(plate.lastSeen)),
        )
        val width = 226f
        val gap = 16f
        val startX = 64f
        val top = 908f
        val height = 88f
        items.forEachIndexed { index, item ->
            val x = startX + index * (width + gap)
            val rect = RectF(x, top, x + width, top + height)
            canvas.drawRoundRect(rect, 22f, 22f, fill(SURFACE))
            canvas.drawRoundRect(rect, 22f, 22f, stroke(BORDER, 1.5f))
            val iconColor = if (item.label == "الحالة" && plate.isWatchlisted) GOLD else ACCENT_SOFT
            canvas.drawCircle(rect.right - 40f, rect.centerY(), 22f, fill(0xFF13251C.toInt()))
            drawIcon(canvas, item.icon, rect.right - 40f, rect.centerY(), 24f, iconColor)
            drawBlock(
                canvas,
                item.label,
                textPaint(16f, MUTED),
                rect.left + 14f,
                rect.top + 17f,
                (width - 70).toInt(),
                Layout.Alignment.ALIGN_NORMAL,
                rtl = true,
            )
            drawBlock(
                canvas,
                item.value,
                textPaint(23f, TEXT, bold = true),
                rect.left + 14f,
                rect.top + 43f,
                (width - 70).toInt(),
                Layout.Alignment.ALIGN_NORMAL,
                rtl = true,
            )
        }
    }

    private fun drawRecentStrip(canvas: Canvas, sightings: List<SightingEntity>) {
        if (sightings.isEmpty()) return
        drawBlock(
            canvas,
            "آخر المشاهدات",
            textPaint(22f, TEXT, bold = true),
            56f,
            1018f,
            700,
            Layout.Alignment.ALIGN_NORMAL,
            rtl = true,
        )
        drawBlock(
            canvas,
            "آخر ${min(5, sightings.size)} من ${sightings.size}",
            textPaint(15f, MUTED, medium = true),
            760f,
            1022f,
            264,
            Layout.Alignment.ALIGN_NORMAL,
            rtl = true,
        )

        val thumbWidth = 180f
        val thumbHeight = 104f
        val gap = 12f
        val top = 1052f
        val count = min(5, sightings.size)
        for (index in 0 until count) {
            val sighting = sightings[index]
            val right = 1024f - index * (thumbWidth + gap)
            val rect = RectF(right - thumbWidth, top, right, top + thumbHeight)
            drawThumb(canvas, rect, sighting)
        }
    }

    private fun drawThumb(canvas: Canvas, rect: RectF, sighting: SightingEntity) {
        canvas.drawRoundRect(rect, 16f, 16f, fill(0xFF101A2C.toInt()))
        canvas.drawRoundRect(rect, 16f, 16f, stroke(BORDER, 1.5f))

        val path = sighting.fullImagePath?.takeIf { it.isNotBlank() }
            ?: sighting.plateImagePath?.takeIf { it.isNotBlank() }
        val bitmap = path?.let { decode(it, 360) }
        val clip = Path().apply { addRoundRect(rect, 16f, 16f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        if (bitmap != null) {
            val scale = max(rect.width() / bitmap.width, rect.height() / bitmap.height)
            val drawWidth = bitmap.width * scale
            val drawHeight = bitmap.height * scale
            val left = rect.left + (rect.width() - drawWidth) / 2f
            val top = rect.top + (rect.height() - drawHeight) / 2f
            canvas.drawBitmap(
                bitmap,
                null,
                RectF(left, top, left + drawWidth, top + drawHeight),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
            bitmap.recycle()
        } else {
            drawPlateGlyph(canvas, rect.centerX(), rect.centerY(), 72f)
        }

        val gradient = LinearGradient(
            rect.left,
            rect.bottom - 44f,
            rect.left,
            rect.bottom,
            intArrayOf(0x00070B14, 0xD9070B14.toInt()),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(
            rect.left,
            rect.bottom - 44f,
            rect.right,
            rect.bottom,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = gradient },
        )
        val time = dateFormat.get()!!.format(Date(sighting.seenAt)).substringAfter(" ")
        drawBlock(
            canvas,
            time,
            textPaint(14f, Color.WHITE, medium = true),
            rect.left + 12f,
            rect.bottom - 28f,
            (rect.width() - 24).toInt(),
            Layout.Alignment.ALIGN_OPPOSITE,
            rtl = false,
        )
        canvas.restore()
    }

    private fun drawDetails(canvas: Canvas, sightings: List<SightingEntity>) {
        val latest = sightings.firstOrNull()
        drawBlock(
            canvas,
            "تفاصيل الموقع والوقت",
            textPaint(26f, TEXT, bold = true),
            56f,
            1190f,
            968,
            Layout.Alignment.ALIGN_NORMAL,
            rtl = true,
        )
        canvas.drawLine(56f, 1234f, 1024f, 1234f, stroke(BORDER, 2f))
        canvas.drawLine(904f, 1234f, 1024f, 1234f, stroke(ACCENT, 4f))

        val labeled = latest?.takeIf { !it.city.isNullOrBlank() }
            ?: sightings.firstOrNull { !it.city.isNullOrBlank() }
        val city = labeled?.city?.takeIf { it.isNotBlank() } ?: "غير متاح"
        val country = labeled?.country?.takeIf { it.isNotBlank() }.orEmpty()
        val location = if (country.isBlank()) city else "${city}، $country"
        val coords = if (latest?.hasLocation == true) {
            String.format(Locale.US, "%.5f, %.5f", latest.latitude, latest.longitude)
        } else {
            "غير متاح"
        }
        val accuracy = latest?.locationAccuracy?.let { "دقة ±${it.toInt()} م" }.orEmpty()
        val seen = latest?.let { dateFormat.get()!!.format(Date(it.seenAt)) } ?: "غير متاح"
        val camera = latest?.cameraName?.takeIf { it.isNotBlank() } ?: "غير متاح"
        val confidence = latest?.let { "ثقة ${(it.confidence * 100).toInt()}%" }.orEmpty()

        val cells = listOf(
            Cell(Icon.PIN, "الموقع", location, ""),
            Cell(Icon.CROSSHAIR, "الإحداثيات", coords, accuracy, ltrValue = true),
            Cell(Icon.CALENDAR, "التاريخ والوقت", seen, ""),
            Cell(Icon.CAMERA, "الكاميرا", camera, confidence),
        )
        val width = 468f
        val height = 118f
        val gapX = 24f
        val gapY = 24f
        val startX = 56f
        val startY = 1256f
        cells.forEachIndexed { index, cell ->
            val column = index % 2
            val row = index / 2
            val x = startX + (1 - column) * (width + gapX)
            val y = startY + row * (height + gapY)
            drawCell(canvas, RectF(x, y, x + width, y + height), cell)
        }
    }

    private fun drawCell(canvas: Canvas, rect: RectF, cell: Cell) {
        canvas.drawRoundRect(rect, 22f, 22f, fill(SURFACE))
        canvas.drawRoundRect(rect, 22f, 22f, stroke(BORDER, 1.5f))
        canvas.drawCircle(rect.right - 42f, rect.top + 42f, 24f, fill(0xFF13251C.toInt()))
        drawIcon(canvas, cell.icon, rect.right - 42f, rect.top + 42f, 26f, ACCENT_SOFT)
        drawBlock(
            canvas,
            cell.label,
            textPaint(18f, MUTED, medium = true),
            rect.left + 18f,
            rect.top + 18f,
            (rect.width() - 82).toInt(),
            Layout.Alignment.ALIGN_NORMAL,
            rtl = true,
        )
        val valueSize = if (cell.value.length > 26) 19f else 23f
        drawBlock(
            canvas,
            cell.value,
            textPaint(valueSize, TEXT, bold = true),
            rect.left + 18f,
            rect.top + 48f,
            (rect.width() - 82).toInt(),
            Layout.Alignment.ALIGN_NORMAL,
            rtl = !cell.ltrValue,
        )
        if (cell.sub.isNotBlank()) {
            drawBlock(
                canvas,
                cell.sub,
                textPaint(16f, MUTED),
                rect.left + 18f,
                rect.top + 82f,
                (rect.width() - 82).toInt(),
                Layout.Alignment.ALIGN_NORMAL,
                rtl = true,
            )
        }
    }

    private fun drawFooter(canvas: Canvas) {
        canvas.drawLine(56f, 1576f, 1024f, 1576f, stroke(BORDER, 1.5f))

        val label = "SaudiPlate"
        val paint = textPaint(18f, 0xFF64748B.toInt(), medium = true)
        val glyphSize = 28f
        val gap = 14f
        val textWidth = paint.measureText(label)
        val total = glyphSize + gap + textWidth
        val startX = (WIDTH - total) / 2f
        val centerY = 1620f
        drawPlateGlyph(canvas, startX + glyphSize / 2f, centerY, glyphSize)
        drawBlock(
            canvas,
            label,
            paint,
            startX + glyphSize + gap,
            centerY - 11f,
            textWidth.toInt() + 4,
            Layout.Alignment.ALIGN_NORMAL,
            rtl = false,
        )
    }

    private fun shortAgo(timestamp: Long): String {
        val seconds = ((System.currentTimeMillis() - timestamp).coerceAtLeast(0)) / 1000
        return when {
            seconds < 60 -> "الآن"
            seconds < 3_600 -> "قبل ${seconds / 60} د"
            seconds < 86_400 -> "قبل ${seconds / 3_600} س"
            seconds < 2_592_000 -> "قبل ${seconds / 86_400} ي"
            else -> dateFormat.get()!!.format(Date(timestamp)).substringBefore(" ")
        }
    }

    private fun drawPlateGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val width = size
        val height = size * 0.62f
        val rect = RectF(cx - width / 2f, cy - height / 2f, cx + width / 2f, cy + height / 2f)
        canvas.drawRoundRect(rect, 8f, 8f, fill(Color.WHITE))
        canvas.drawRoundRect(rect, 8f, 8f, stroke(ACCENT, 3f))
        val strip = RectF(rect.left, rect.top, rect.left + width * 0.18f, rect.bottom)
        canvas.save()
        canvas.clipRect(strip)
        canvas.drawRoundRect(rect, 8f, 8f, fill(ACCENT))
        canvas.restore()
        val line = stroke(0xFF0F172A.toInt(), 3f)
        canvas.drawLine(
            rect.left + width * 0.3f,
            rect.top + height * 0.35f,
            rect.right - width * 0.15f,
            rect.top + height * 0.35f,
            line,
        )
        canvas.drawLine(
            rect.left + width * 0.3f,
            rect.top + height * 0.64f,
            rect.right - width * 0.3f,
            rect.top + height * 0.64f,
            line,
        )
    }

    private fun drawIcon(canvas: Canvas, icon: Icon, cx: Float, cy: Float, size: Float, color: Int) {
        val paint = stroke(color, size * 0.09f)
        val solid = fill(color)
        val s = size / 2f
        when (icon) {
            Icon.PIN -> {
                canvas.drawCircle(cx, cy - s * 0.25f, s * 0.42f, paint)
                canvas.drawCircle(cx, cy - s * 0.25f, s * 0.12f, solid)
                val path = Path().apply {
                    moveTo(cx - s * 0.35f, cy + s * 0.05f)
                    quadTo(cx, cy + s * 0.8f, cx + s * 0.35f, cy + s * 0.05f)
                }
                canvas.drawPath(path, paint)
            }
            Icon.CLOCK -> {
                canvas.drawCircle(cx, cy, s * 0.62f, paint)
                canvas.drawLine(cx, cy, cx, cy - s * 0.36f, paint)
                canvas.drawLine(cx, cy, cx + s * 0.3f, cy + s * 0.12f, paint)
            }
            Icon.CAMERA -> {
                val rect = RectF(cx - s * 0.75f, cy - s * 0.45f, cx + s * 0.75f, cy + s * 0.5f)
                canvas.drawRoundRect(rect, s * 0.2f, s * 0.2f, paint)
                canvas.drawCircle(cx, cy + s * 0.02f, s * 0.28f, paint)
                canvas.drawLine(cx - s * 0.3f, cy - s * 0.45f, cx - s * 0.15f, cy - s * 0.68f, paint)
                canvas.drawLine(cx - s * 0.15f, cy - s * 0.68f, cx + s * 0.15f, cy - s * 0.68f, paint)
                canvas.drawLine(cx + s * 0.15f, cy - s * 0.68f, cx + s * 0.3f, cy - s * 0.45f, paint)
            }
            Icon.CHART -> {
                canvas.drawRoundRect(
                    RectF(cx - s * 0.55f, cy, cx - s * 0.25f, cy + s * 0.6f),
                    3f,
                    3f,
                    solid,
                )
                canvas.drawRoundRect(
                    RectF(cx - s * 0.12f, cy - s * 0.35f, cx + s * 0.18f, cy + s * 0.6f),
                    3f,
                    3f,
                    solid,
                )
                canvas.drawRoundRect(
                    RectF(cx + s * 0.31f, cy - s * 0.6f, cx + s * 0.61f, cy + s * 0.6f),
                    3f,
                    3f,
                    solid,
                )
            }
            Icon.CHECK -> {
                val path = Path().apply {
                    moveTo(cx - s * 0.55f, cy)
                    lineTo(cx - s * 0.12f, cy + s * 0.4f)
                    lineTo(cx + s * 0.6f, cy - s * 0.45f)
                }
                canvas.drawPath(path, paint)
            }
            Icon.STAR -> {
                val path = Path()
                val outer = s * 0.65f
                val inner = s * 0.28f
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) outer else inner
                    val angle = Math.toRadians(-90.0 + i * 36.0)
                    val x = cx + (r * Math.cos(angle)).toFloat()
                    val y = cy + (r * Math.sin(angle)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                canvas.drawPath(path, solid)
            }
            Icon.SHIELD -> {
                val path = Path().apply {
                    moveTo(cx, cy - s * 0.7f)
                    lineTo(cx + s * 0.6f, cy - s * 0.4f)
                    lineTo(cx + s * 0.6f, cy + s * 0.1f)
                    quadTo(cx + s * 0.55f, cy + s * 0.55f, cx, cy + s * 0.75f)
                    quadTo(cx - s * 0.55f, cy + s * 0.55f, cx - s * 0.6f, cy + s * 0.1f)
                    lineTo(cx - s * 0.6f, cy - s * 0.4f)
                    close()
                }
                canvas.drawPath(path, paint)
                canvas.drawLine(cx - s * 0.25f, cy, cx - s * 0.02f, cy + s * 0.25f, paint)
                canvas.drawLine(cx - s * 0.02f, cy + s * 0.25f, cx + s * 0.32f, cy - s * 0.2f, paint)
            }
            Icon.CROSSHAIR -> {
                canvas.drawCircle(cx, cy, s * 0.55f, paint)
                canvas.drawCircle(cx, cy, s * 0.1f, solid)
                canvas.drawLine(cx, cy - s * 0.8f, cx, cy - s * 0.55f, paint)
                canvas.drawLine(cx, cy + s * 0.55f, cx, cy + s * 0.8f, paint)
                canvas.drawLine(cx - s * 0.8f, cy, cx - s * 0.55f, cy, paint)
                canvas.drawLine(cx + s * 0.55f, cy, cx + s * 0.8f, cy, paint)
            }
            Icon.CALENDAR -> {
                val rect = RectF(cx - s * 0.65f, cy - s * 0.5f, cx + s * 0.65f, cy + s * 0.65f)
                canvas.drawRoundRect(rect, s * 0.15f, s * 0.15f, paint)
                canvas.drawLine(cx - s * 0.65f, cy - s * 0.15f, cx + s * 0.65f, cy - s * 0.15f, paint)
                canvas.drawLine(cx - s * 0.3f, cy - s * 0.75f, cx - s * 0.3f, cy - s * 0.45f, paint)
                canvas.drawLine(cx + s * 0.3f, cy - s * 0.75f, cx + s * 0.3f, cy - s * 0.45f, paint)
                canvas.drawCircle(cx - s * 0.25f, cy + s * 0.2f, s * 0.07f, solid)
                canvas.drawCircle(cx + s * 0.25f, cy + s * 0.2f, s * 0.07f, solid)
            }
            Icon.EYE -> {
                val path = Path().apply {
                    moveTo(cx - s * 0.8f, cy)
                    quadTo(cx, cy - s * 0.7f, cx + s * 0.8f, cy)
                    quadTo(cx, cy + s * 0.7f, cx - s * 0.8f, cy)
                }
                canvas.drawPath(path, paint)
                canvas.drawCircle(cx, cy, s * 0.22f, solid)
            }
            Icon.REPEAT -> {
                val rect = RectF(cx - s * 0.6f, cy - s * 0.45f, cx + s * 0.6f, cy + s * 0.45f)
                canvas.drawArc(rect, 40f, 280f, false, paint)
                canvas.drawLine(cx + s * 0.6f, cy - s * 0.45f, cx + s * 0.6f, cy - s * 0.15f, paint)
                canvas.drawLine(cx + s * 0.6f, cy - s * 0.45f, cx + s * 0.3f, cy - s * 0.45f, paint)
            }
        }
    }

    private fun drawBlock(
        canvas: Canvas,
        text: String,
        paint: TextPaint,
        left: Float,
        top: Float,
        width: Int,
        align: Layout.Alignment,
        rtl: Boolean,
        maxLines: Int = 1,
    ): Float {
        if (text.isBlank()) return 0f
        paint.textLocale = if (rtl) Locale("ar", "SA") else Locale.US
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(align)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.08f)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
            .build()
        canvas.save()
        canvas.translate(left, top)
        layout.draw(canvas)
        canvas.restore()
        return layout.height.toFloat()
    }

    private fun decode(path: String, targetWidth: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetWidth) sample *= 2
            BitmapFactory.decodeFile(
                path,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun stroke(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun textPaint(
        size: Float,
        color: Int,
        bold: Boolean = false,
        medium: Boolean = false,
    ): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = when {
            bold -> tfBold
            medium -> tfMedium
            else -> tfRegular
        }
        isSubpixelText = true
    }

    private data class StatItem(val icon: Icon, val label: String, val value: String)
    private data class Cell(
        val icon: Icon,
        val label: String,
        val value: String,
        val sub: String,
        val ltrValue: Boolean = false,
    )

    private enum class Icon {
        PIN,
        CLOCK,
        CAMERA,
        CHART,
        CHECK,
        STAR,
        SHIELD,
        CROSSHAIR,
        CALENDAR,
        EYE,
        REPEAT,
    }

    private companion object {
        const val WIDTH = 1080
        const val HEIGHT = 1660

        val BG = 0xFF070B14.toInt()
        val SURFACE = 0xFF0F172A.toInt()
        val BORDER = 0xFF1E293B.toInt()
        val TEXT = 0xFFF8FAFC.toInt()
        val MUTED = 0xFF94A3B8.toInt()
        val ACCENT = 0xFF22C55E.toInt()
        val ACCENT_SOFT = 0xFF4ADE80.toInt()
        val ACCENT_DARK = 0xFF15803D.toInt()
        val GOLD = 0xFFF59E0B.toInt()
    }
}

