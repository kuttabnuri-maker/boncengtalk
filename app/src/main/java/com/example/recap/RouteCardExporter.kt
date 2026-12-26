package com.example.recap

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.cockpit.NormalizedPoint
import com.example.cockpit.RideSession
import com.example.cockpit.RouteCardMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

enum class RouteCardMode(val label: String, val widthPx: Int, val heightPx: Int) {
    POSTER_STORY("Poster Story", 1080, 1920),
    TRANSPARENT_STICKER("Stiker Transparan", 1080, 1080)
}

enum class RouteLineColor(val label: String, val hex: Int, val glowHex: Int) {
    CLEAN_WHITE("Putih Bersih", 0xFFFFFFFF.toInt(), 0x66FFFFFF),
    NEON_GREEN("Neon Hijau", 0xFF00E676.toInt(), 0x6600E676),
    SUNSET_ORANGE("Oranye Sunset", 0xFFFF6B2B.toInt(), 0x66FF6B2B),
    RACING_YELLOW("Kuning Balap", 0xFFFFD600.toInt(), 0x66FFD600)
}

data class RouteCardOptions(
    val mode: RouteCardMode = RouteCardMode.POSTER_STORY,
    val lineColor: RouteLineColor = RouteLineColor.NEON_GREEN,
    val showTopSpeed: Boolean = true,
    val showElevation: Boolean = true,
    val showVehicle: Boolean = true,
    val showDate: Boolean = true,
    val riderName: String = ""
)

/**
 * 100% offline Android [Canvas] PNG renderer & exporter for BoncengTalk Route Cards.
 * - Poster Story: 1080 x 1920 dark gradient graphic with grid, route glow, 6 stats, and elevation sparkline.
 * - Transparent Sticker: 1080 x 1080 true alpha-0 PNG with crisp dark-halo route & minimal stats.
 */
object RouteCardExporter {

    private const val SHARED_DIR_NAME = "shared_cards"
    private const val SHARED_FILE_NAME = "boncengtalk-route-card.png"
    private const val GALLERY_FOLDER = "BoncengTalk"

    suspend fun renderRouteCard(
        ride: RideSession,
        options: RouteCardOptions
    ): Bitmap = withContext(Dispatchers.Default) {
        when (options.mode) {
            RouteCardMode.POSTER_STORY -> renderPosterStory(ride, options)
            RouteCardMode.TRANSPARENT_STICKER -> renderTransparentSticker(ride, options)
        }
    }

    private fun renderPosterStory(ride: RideSession, options: RouteCardOptions): Bitmap {
        val w = RouteCardMode.POSTER_STORY.widthPx
        val h = RouteCardMode.POSTER_STORY.heightPx
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 1. Dark cockpit gradient background
        val bgPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(0xFF070A0E.toInt(), 0xFF0F1722.toInt(), 0xFF070C12.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // Subtle tactical grid
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x16FFFFFF
            strokeWidth = 1.5f
        }
        val step = 90f
        var x = step
        while (x < w) {
            canvas.drawLine(x, 0f, x, h.toFloat(), gridPaint)
            x += step
        }
        var y = step
        while (y < h) {
            canvas.drawLine(0f, y, w.toFloat(), y, gridPaint)
            y += step
        }

        // Accent top glow bar
        val topGlow = Paint().apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(0x0000E676, options.lineColor.hex, 0x0000D4FF),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), 10f, topGlow)

        // Outer frame border
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = 0xFF233042.toInt()
        }
        canvas.drawRoundRect(RectF(42f, 42f, w - 42f, h - 42f), 40f, 40f, framePaint)

        // Branding Header
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF00E676.toInt()
            textSize = 30f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
        }
        canvas.drawText("BONCENGTALK • RECAP TOURING", 88f, 128f, brandPaint)

        // Ride Title
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF4F7FA.toInt()
            textSize = 64f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val titleText = ride.title.take(28)
        canvas.drawText(titleText, 88f, 214f, titlePaint)

        // Meta row: Date & Rider Name
        val metaParts = buildList {
            if (options.showDate) add(RouteCardMath.formatRideDateShort(ride.startTimeMillis))
            if (options.riderName.isNotBlank()) add("Rider: ${options.riderName.trim()}")
        }
        if (metaParts.isNotEmpty()) {
            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF9AA8BC.toInt()
                textSize = 32f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            canvas.drawText(metaParts.joinToString("  •  "), 88f, 268f, metaPaint)
        }

        // Vehicle pill
        var routeTopY = 330f
        if (options.showVehicle && ride.vehicleName.isNotBlank()) {
            val vehicleText = buildString {
                append(ride.vehicleName.uppercase())
                if (ride.plateNumber.isNotBlank()) append("  •  ${ride.plateNumber.uppercase()}")
            }
            val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFB300.toInt()
                textSize = 28f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            val textW = pillTextPaint.measureText(vehicleText)
            val pillRect = RectF(88f, 298f, 88f + textW + 52f, 356f)
            canvas.drawRoundRect(
                pillRect,
                16f,
                16f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2B1E05.toInt() }
            )
            canvas.drawRoundRect(
                pillRect,
                16f,
                16f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2f
                    color = 0xFFFFB300.toInt()
                }
            )
            canvas.drawText(vehicleText, pillRect.left + 26f, pillRect.top + 39f, pillTextPaint)
            routeTopY = 396f
        }

        // Route Box
        val routeRect = RectF(88f, routeTopY, w - 88f, 1110f)
        canvas.drawRoundRect(
            routeRect,
            34f,
            34f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA0C131C.toInt() }
        )
        canvas.drawRoundRect(
            routeRect,
            34f,
            34f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = 0xFF233042.toInt()
            }
        )

        drawRouteShape(
            canvas = canvas,
            ride = ride,
            rect = routeRect,
            paddingPx = 90f,
            lineColor = options.lineColor,
            mainStrokeWidth = 14f,
            glowStrokeWidth = 34f,
            useDarkOutlineHalo = false,
            drawMarkers = true
        )

        // 6-Stat Grid
        val statsTop = 1152f
        val statItems = buildList {
            add(Triple("JARAK", RouteCardMath.formatDistanceKmId(ride.distanceKm), 0xFF00D4FF.toInt()))
            add(Triple("DURASI", RouteCardMath.formatDurationId(ride.durationSec), 0xFFF4F7FA.toInt()))
            add(Triple("RATA-RATA", RouteCardMath.formatSpeedKmhId(ride.avgSpeedKmh), 0xFF00E676.toInt()))
            if (options.showTopSpeed) {
                add(Triple("TOP SPEED", RouteCardMath.formatSpeedKmhId(ride.topSpeedKmh), 0xFFFFB300.toInt()))
            } else {
                add(Triple("BERGERAK", RouteCardMath.formatDurationId(ride.movingDurationSec), 0xFFFFB300.toInt()))
            }
            if (options.showElevation) {
                add(Triple("ELEVASI NAIK", "+${ride.elevationGainM.toInt()} m", 0xFF00E676.toInt()))
                add(Triple("ELEVASI MAKS", "${ride.maxAltitudeM.toInt()} m dpl", 0xFF00D4FF.toInt()))
            }
        }

        val colCount = 2
        val gapX = 24f
        val gapY = 22f
        val cardW = (w - 176f - gapX) / colCount
        val cardH = 140f

        statItems.forEachIndexed { idx, (label, value, statColor) ->
            val col = idx % colCount
            val row = idx / colCount
            val left = 88f + col * (cardW + gapX)
            val top = statsTop + row * (cardH + gapY)
            val cardRect = RectF(left, top, left + cardW, top + cardH)

            canvas.drawRoundRect(
                cardRect,
                22f,
                22f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF131A24.toInt() }
            )
            canvas.drawRoundRect(
                cardRect,
                22f,
                22f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2f
                    this.color = 0xFF283446.toInt()
                }
            )
            canvas.drawText(
                label,
                left + 26f,
                top + 48f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = 0xFF9AA8BC.toInt()
                    textSize = 24f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                }
            )
            canvas.drawText(
                value,
                left + 26f,
                top + 108f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = statColor
                    textSize = 48f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
            )
        }

        // Mini Elevation Sparkline
        val sparkTop = statsTop + ((statItems.size + 1) / 2) * (cardH + gapY) + 14f
        if (options.showElevation && ride.trackPoints.size >= 2 && sparkTop + 160f < h - 100f) {
            val sparkRect = RectF(88f, sparkTop, w - 88f, sparkTop + 150f)
            drawElevationSparkline(canvas, ride, sparkRect, options.lineColor.hex)
        }

        // Footer watermark
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF6B788B.toInt()
            textSize = 24f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        canvas.drawText("Dibuat Offline dengan BoncengTalk", w / 2f, h - 72f, footerPaint)

        return bitmap
    }

    private fun renderTransparentSticker(ride: RideSession, options: RouteCardOptions): Bitmap {
        val size = RouteCardMode.TRANSPARENT_STICKER.widthPx
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(bitmap)

        // Route graphic fills the upper/middle transparent canvas
        val routeRect = RectF(80f, 90f, size - 80f, size - 250f)
        drawRouteShape(
            canvas = canvas,
            ride = ride,
            rect = routeRect,
            paddingPx = 48f,
            lineColor = options.lineColor,
            mainStrokeWidth = 16f,
            glowStrokeWidth = 30f,
            useDarkOutlineHalo = true,
            drawMarkers = true
        )

        // Compact shadowed text row (remains crisp on bright OR dark photos/videos)
        val statSegments = buildList {
            add(RouteCardMath.formatDistanceKmId(ride.distanceKm))
            add(RouteCardMath.formatDurationShortId(ride.durationSec))
            if (options.showTopSpeed) add("TOP ${ride.topSpeedKmh.toInt()} KM/H")
            if (options.showElevation) add("+${ride.elevationGainM.toInt()}M")
        }
        val mainStatText = statSegments.joinToString("  •  ")
        val statPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 42f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(14f, 0f, 4f, 0xCC000000.toInt())
        }
        canvas.drawText(mainStatText, size / 2f, size - 150f, statPaint)

        // Optional compact vehicle / date subtitle
        val subParts = buildList {
            if (options.showVehicle && ride.vehicleName.isNotBlank()) add(ride.vehicleName.uppercase())
            if (options.showDate) add(RouteCardMath.formatRideDateShort(ride.startTimeMillis))
        }
        if (subParts.isNotEmpty()) {
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFE6EDF3.toInt()
                textSize = 26f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setShadowLayer(10f, 0f, 3f, 0xCC000000.toInt())
            }
            canvas.drawText(subParts.joinToString("  •  "), size / 2f, size - 104f, subPaint)
        }

        // Small watermark
        val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = options.lineColor.hex
            textSize = 24f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.2f
            setShadowLayer(8f, 0f, 2f, 0xCC000000.toInt())
        }
        canvas.drawText("BONCENGTALK", size / 2f, size - 56f, wmPaint)

        return bitmap
    }

    private fun drawRouteShape(
        canvas: Canvas,
        ride: RideSession,
        rect: RectF,
        paddingPx: Float,
        lineColor: RouteLineColor,
        mainStrokeWidth: Float,
        glowStrokeWidth: Float,
        useDarkOutlineHalo: Boolean,
        drawMarkers: Boolean
    ) {
        val normalized = RouteCardMath.normalizeRoutePoints(
            points = ride.trackPoints,
            targetLeft = rect.left,
            targetTop = rect.top,
            targetWidth = rect.width(),
            targetHeight = rect.height(),
            paddingPx = paddingPx
        )

        // Safe edge case: 0 or 1 track points -> draw clean stylized placeholder emblem/dot
        if (normalized.size < 2) {
            val cx = rect.centerX()
            val cy = rect.centerY()
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 6f
                color = if (useDarkOutlineHalo) 0x99000000.toInt() else lineColor.glowHex
            }
            canvas.drawCircle(cx, cy, 110f, haloPaint)
            canvas.drawCircle(
                cx,
                cy,
                84f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 4f
                    color = lineColor.hex
                }
            )
            val fallbackLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = lineColor.hex
                textSize = 28f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                if (useDarkOutlineHalo) setShadowLayer(8f, 0f, 2f, 0xCC000000.toInt())
            }
            canvas.drawText(
                if (normalized.isEmpty()) "RUTE PENDEK" else "1 TITIK GPS",
                cx,
                cy + 10f,
                fallbackLabel
            )
            return
        }

        val path = buildSmoothPath(normalized)

        if (useDarkOutlineHalo) {
            canvas.drawPath(
                path,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = mainStrokeWidth + 10f
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    color = 0xAA000000.toInt()
                }
            )
        } else {
            // Soft outer glow on dark Poster Story
            canvas.drawPath(
                path,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = glowStrokeWidth
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    color = lineColor.glowHex
                }
            )
        }

        // Sharp main route stroke
        canvas.drawPath(
            path,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = mainStrokeWidth
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = lineColor.hex
            }
        )

        if (drawMarkers) {
            val start = normalized.first()
            val end = normalized.last()
            drawPin(canvas, start.x, start.y, 0xFF00E676.toInt(), "START", useDarkOutlineHalo)
            drawPin(canvas, end.x, end.y, 0xFFFF6B2B.toInt(), "FINISH", useDarkOutlineHalo)
        }
    }

    private fun drawPin(
        canvas: Canvas,
        x: Float,
        y: Float,
        color: Int,
        label: String,
        shadowLabel: Boolean
    ) {
        canvas.drawCircle(x, y, 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xAA000000.toInt() })
        canvas.drawCircle(x, y, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        canvas.drawCircle(x, y, 7f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF080B0F.toInt() })

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 20f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            if (shadowLabel) setShadowLayer(8f, 0f, 2f, 0xEE000000.toInt())
        }
        canvas.drawText(label, x, y - 30f, labelPaint)
    }

    private fun buildSmoothPath(points: List<NormalizedPoint>): Path {
        val path = Path()
        if (points.isEmpty()) return path
        path.moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
            val prev = points[i - 1]
            val curr = points[i]
            val midX = (prev.x + curr.x) / 2f
            val midY = (prev.y + curr.y) / 2f
            path.quadTo(prev.x, prev.y, midX, midY)
        }
        val last = points.last()
        path.lineTo(last.x, last.y)
        return path
    }

    private fun drawElevationSparkline(
        canvas: Canvas,
        ride: RideSession,
        rect: RectF,
        accentColor: Int
    ) {
        canvas.drawRoundRect(
            rect,
            22f,
            22f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF101722.toInt() }
        )
        canvas.drawRoundRect(
            rect,
            22f,
            22f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = 0xFF283446.toInt()
            }
        )

        val alts = ride.trackPoints.map { it.altitudeM }
        val minAlt = alts.minOrNull() ?: 0.0
        val maxAlt = alts.maxOrNull() ?: 0.0
        val span = max(1.0, maxAlt - minAlt)

        canvas.drawText(
            "PROFIL ELEVASI  •  ${minAlt.toInt()}m – ${maxAlt.toInt()}m dpl",
            rect.left + 26f,
            rect.top + 38f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF9AA8BC.toInt()
                textSize = 22f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
        )

        val graphLeft = rect.left + 26f
        val graphRight = rect.right - 26f
        val graphTop = rect.top + 54f
        val graphBottom = rect.bottom - 20f
        val graphW = graphRight - graphLeft
        val graphH = max(10f, graphBottom - graphTop)

        val linePath = Path()
        val fillPath = Path()
        alts.forEachIndexed { idx, alt ->
            val ratioX = idx.toFloat() / max(1, alts.lastIndex).toFloat()
            val ratioY = ((alt - minAlt) / span).toFloat().coerceIn(0f, 1f)
            val px = graphLeft + ratioX * graphW
            val py = graphBottom - ratioY * graphH
            if (idx == 0) {
                linePath.moveTo(px, py)
                fillPath.moveTo(px, graphBottom)
                fillPath.lineTo(px, py)
            } else {
                linePath.lineTo(px, py)
                fillPath.lineTo(px, py)
            }
            if (idx == alts.lastIndex) {
                fillPath.lineTo(px, graphBottom)
                fillPath.close()
            }
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, graphTop, 0f, graphBottom,
                (accentColor and 0x00FFFFFF) or 0x55000000,
                0x00000000,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(
            linePath,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = accentColor
            }
        )
    }

    suspend fun saveToGallery(
        context: Context,
        bitmap: Bitmap,
        rideTitle: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = rideTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24)
            val filename = "boncengtalk_${safeName.ifBlank { "rute" }}_${System.currentTimeMillis()}.png"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$GALLERY_FOLDER")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Gagal membuat entri MediaStore")

                resolver.openOutputStream(uri)?.use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        throw IllegalStateException("Gagal menulis PNG")
                    }
                    out.flush()
                } ?: throw IllegalStateException("Output stream tidak tersedia")

                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Tersimpan di Galeri / Pictures / $GALLERY_FOLDER"
            } else {
                @Suppress("DEPRECATION")
                val publicDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    GALLERY_FOLDER
                )
                val targetDir = if (publicDir.exists() || publicDir.mkdirs()) {
                    publicDir
                } else {
                    File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), GALLERY_FOLDER).apply {
                        if (!exists()) mkdirs()
                    }
                }
                val file = File(targetDir, filename)
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.flush()
                }
                "Tersimpan di ${file.parentFile?.name ?: GALLERY_FOLDER}/$filename"
            }
        }
    }

    suspend fun saveForSharing(context: Context, bitmap: Bitmap): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, SHARED_DIR_NAME).apply {
                if (!exists()) mkdirs()
            }
            val file = File(dir, SHARED_FILE_NAME)
            FileOutputStream(file).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("Gagal mengompres PNG")
                }
                out.flush()
            }
            file
        }
    }

    fun launchShareIntent(context: Context, pngFile: File, rideTitle: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pngFile
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "Recap Touring $rideTitle • BoncengTalk")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Bagikan Kartu Rute").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
