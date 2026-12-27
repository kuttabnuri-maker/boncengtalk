package com.example.recap

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.example.cockpit.NormalizedPoint
import com.example.cockpit.RideSession
import com.example.cockpit.RouteCardMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Single clean dark high-contrast offline Route Card PNG renderer & exporter:
 * - 1080 x 1350 px OLED dark graphic
 * - Route line drawn from GPS coordinates
 * - Bold stats with small labels below: JARAK, DURASI, RATA-RATA
 * - Compact footer line: "Nama Rider · Nama Motor"
 */
object RouteCardExporter {

    const val CARD_WIDTH_PX = 1080
    const val CARD_HEIGHT_PX = 1350
    private const val SHARED_DIR_NAME = "shared_cards"
    private const val SHARED_FILE_NAME = "boncengtalk-route-card.png"

    private const val ACCENT_GREEN = 0xFF00E676.toInt()
    private const val ACCENT_GREEN_GLOW = 0x5500E676
    private const val ACCENT_CYAN = 0xFF00D4FF.toInt()
    private const val ACCENT_ORANGE = 0xFFFF6B2B.toInt()
    private const val TEXT_PRIMARY = 0xFFF4F7FA.toInt()
    private const val TEXT_SECONDARY = 0xFF9AA8BC.toInt()
    private const val BORDER_COLOR = 0xFF233042.toInt()

    suspend fun renderRouteCard(
        ride: RideSession,
        riderName: String,
        motorName: String
    ): Bitmap = withContext(Dispatchers.Default) {
        val w = CARD_WIDTH_PX
        val h = CARD_HEIGHT_PX
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 1. Deep OLED dark background
        val bgPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(0xFF070A0E.toInt(), 0xFF0E1520.toInt(), 0xFF070A0E.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // Subtle outer border frame
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = BORDER_COLOR
        }
        canvas.drawRoundRect(RectF(40f, 40f, w - 40f, h - 40f), 36f, 36f, framePaint)

        // Top accent line
        val topAccent = Paint().apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(0x0000E676, ACCENT_GREEN, 0x0000D4FF),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(40f, 40f, w - 40f, 48f, topAccent)

        // 2. Branding & Title
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ACCENT_GREEN
            textSize = 28f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
        }
        canvas.drawText("BONCENGTALK", 84f, 122f, brandPaint)

        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SECONDARY
            textSize = 26f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        canvas.drawText(
            RouteCardMath.formatRideDateShort(ride.startTimeMillis),
            w - 84f,
            122f,
            datePaint
        )

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_PRIMARY
            textSize = 56f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(ride.title.take(26), 84f, 198f, titlePaint)

        // 3. Route Box (Canvas polyline from GPS coordinates)
        val routeRect = RectF(84f, 246f, w - 84f, 896f)
        canvas.drawRoundRect(
            routeRect,
            30f,
            30f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA0C131C.toInt() }
        )
        canvas.drawRoundRect(
            routeRect,
            30f,
            30f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = BORDER_COLOR
            }
        )

        drawRouteShape(canvas, ride, routeRect)

        // 4. Three Big Bold Stats with small labels below: JARAK, DURASI, RATA-RATA
        val statsTop = 960f
        val colWidth = (w - 168f) / 3f
        val stats = listOf(
            Triple(RouteCardMath.formatDistanceKmId(ride.distanceKm), "JARAK", ACCENT_CYAN),
            Triple(RouteCardMath.formatDurationShortId(ride.durationSec), "DURASI", TEXT_PRIMARY),
            Triple(RouteCardMath.formatSpeedKmhId(ride.avgSpeedKmh), "RATA-RATA", ACCENT_GREEN)
        )

        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 52f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SECONDARY
            textSize = 24f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
        }

        stats.forEachIndexed { idx, (value, label, color) ->
            val centerX = 84f + colWidth * idx + colWidth / 2f
            valuePaint.color = color
            canvas.drawText(value, centerX, statsTop + 68f, valuePaint)
            canvas.drawText(label, centerX, statsTop + 114f, labelPaint)

            if (idx < 2) {
                val divX = 84f + colWidth * (idx + 1)
                canvas.drawLine(
                    divX,
                    statsTop + 20f,
                    divX,
                    statsTop + 122f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.color = BORDER_COLOR
                        strokeWidth = 2f
                    }
                )
            }
        }

        // Divider above rider/motor line
        canvas.drawLine(
            84f,
            1160f,
            w - 84f,
            1160f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = BORDER_COLOR
                strokeWidth = 2f
            }
        )

        // 5. Clean footer line: "Nama Rider · Nama Motor"
        val cleanRider = riderName.trim()
        val cleanMotor = motorName.trim().ifBlank { ride.vehicleName.trim() }
        val riderMotorLine = listOfNotNull(
            cleanRider.takeIf { it.isNotBlank() },
            cleanMotor.takeIf { it.isNotBlank() }
        ).joinToString("  ·  ").ifBlank { "BoncengTalk Rider" }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SECONDARY
            textSize = 30f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(riderMotorLine, w / 2f, 1236f, footerPaint)

        bitmap
    }

    private fun drawRouteShape(
        canvas: Canvas,
        ride: RideSession,
        rect: RectF
    ) {
        val normalized = RouteCardMath.normalizeRoutePoints(
            points = ride.trackPoints,
            targetLeft = rect.left,
            targetTop = rect.top,
            targetWidth = rect.width(),
            targetHeight = rect.height(),
            paddingPx = 82f
        )

        if (normalized.size < 2) {
            val cx = rect.centerX()
            val cy = rect.centerY()
            canvas.drawCircle(
                cx, cy, 88f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 5f
                    color = ACCENT_GREEN_GLOW
                }
            )
            canvas.drawCircle(
                cx, cy, 66f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 4f
                    color = ACCENT_GREEN
                }
            )
            val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ACCENT_GREEN
                textSize = 26f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            canvas.drawText(
                if (normalized.isEmpty()) "RUTE PENDEK" else "1 TITIK GPS",
                cx,
                cy + 10f,
                fallbackPaint
            )
            return
        }

        val path = buildSmoothPath(normalized)

        // Outer soft glow
        canvas.drawPath(
            path,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 30f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = ACCENT_GREEN_GLOW
            }
        )

        // Crisp route line
        canvas.drawPath(
            path,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 12f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = ACCENT_GREEN
            }
        )

        val start = normalized.first()
        val end = normalized.last()
        drawPin(canvas, start.x, start.y, ACCENT_GREEN, "START")
        drawPin(canvas, end.x, end.y, ACCENT_ORANGE, "FINISH")
    }

    private fun drawPin(canvas: Canvas, x: Float, y: Float, color: Int, label: String) {
        canvas.drawCircle(x, y, 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xAA000000.toInt() })
        canvas.drawCircle(x, y, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        canvas.drawCircle(x, y, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF070A0E.toInt() })
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 20f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText(label, x, y - 28f, labelPaint)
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
