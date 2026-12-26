package com.example.garage

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 100% offline PNG Vehicle Card generator (`1080 x 1350` px) using `android.graphics.Canvas`.
 * Saves to `cacheDir/shared_cards/boncengtalk-kartu-kendaraan.png` and shares via `FileProvider`.
 */
object VehicleCardExporter {

    private const val CARD_WIDTH = 1080
    private const val CARD_HEIGHT = 1350
    private const val SHARED_DIR_NAME = "shared_cards"
    private const val SHARED_FILE_NAME = "boncengtalk-kartu-kendaraan.png"

    suspend fun exportAndShareCard(
        context: Context,
        vehicle: Vehicle,
        totalServiceRecords: Int
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = renderVehicleCardBitmap(vehicle, totalServiceRecords)
            val outputDir = File(context.cacheDir, SHARED_DIR_NAME).apply {
                if (!exists()) mkdirs()
            }
            val outputFile = File(outputDir, SHARED_FILE_NAME)
            FileOutputStream(outputFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                stream.flush()
            }
            bitmap.recycle()
            outputFile
        }
    }

    fun launchShareIntent(context: Context, pngFile: File, vehicleName: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pngFile
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Kartu Kendaraan - $vehicleName")
            putExtra(Intent.EXTRA_TEXT, "Kartu Garasi Digital BoncengTalk • $vehicleName")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(shareIntent, "Bagikan Kartu Kendaraan").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun renderVehicleCardBitmap(
        vehicle: Vehicle,
        totalServiceRecords: Int
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val health = GarageCalculations.calculateMaintenanceHealth(vehicle)
        val tax = GarageCalculations.calculateTaxStatus(vehicle.taxDueDateMillis)

        // Colors matching OLED high-contrast riding cockpit palette
        val bgTop = Color.parseColor("#080B0F")
        val bgBottom = Color.parseColor("#111A24")
        val cardSurface = Color.parseColor("#11161E")
        val cardElevated = Color.parseColor("#1A222E")
        val borderStroke = Color.parseColor("#283446")
        val textWhite = Color.parseColor("#F4F7FA")
        val textMuted = Color.parseColor("#9AA8BC")
        val emerald = Color.parseColor("#00E676")
        val amber = Color.parseColor("#FFB300")
        val cyan = Color.parseColor("#00D4FF")
        val crimson = Color.parseColor("#FF3B30")

        val healthColor = when (health.status) {
            HealthStatus.SEHAT -> emerald
            HealthStatus.SEGERA_SERVIS -> amber
            HealthStatus.GANTI_SEKARANG -> crimson
        }

        val typeBadgeColor = when (vehicle.type) {
            VehicleType.MOTOR_BENSIN -> amber
            VehicleType.MOBIL -> cyan
            VehicleType.LISTRIK_EV -> emerald
        }

        val taxColor = when (tax.level) {
            TaxAlertLevel.AMAN -> emerald
            TaxAlertLevel.MENDEKATI -> amber
            TaxAlertLevel.LEWAT_JATUH_TEMPO -> crimson
            TaxAlertLevel.BELUM_DIISI -> textMuted
        }

        // Background gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(),
                bgTop, bgBottom, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(), bgPaint)

        // Subtle accent corner glow
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(26, Color.red(healthColor), Color.green(healthColor), Color.blue(healthColor))
        }
        canvas.drawCircle(940f, 140f, 260f, glowPaint)

        // Outer frame card
        val outerRect = RectF(48f, 48f, CARD_WIDTH - 48f, CARD_HEIGHT - 48f)
        val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cardSurface
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderStroke
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(outerRect, 42f, 42f, surfacePaint)
        canvas.drawRoundRect(outerRect, 42f, 42f, borderPaint)

        // Top accent bar
        val accentBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = typeBadgeColor }
        canvas.drawRoundRect(RectF(96f, 96f, 224f, 108f), 6f, 6f, accentBarPaint)

        // Branding header
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = emerald
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText("BONCENGTALK • GARASI DIGITAL", 96f, 166f, brandPaint)

        // Type badge pill
        val badgeText = vehicle.type.fullBadge
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#05080B")
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.06f
        }
        val badgeTextWidth = badgeTextPaint.measureText(badgeText)
        val badgeRect = RectF(96f, 210f, 96f + badgeTextWidth + 56f, 268f)
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = typeBadgeColor }
        canvas.drawRoundRect(badgeRect, 16f, 16f, badgeBgPaint)
        canvas.drawText(badgeText, badgeRect.left + 28f, badgeRect.top + 38f, badgeTextPaint)

        // Vehicle Name
        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textWhite
            textSize = if (vehicle.name.length > 18) 58f else 72f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val displayName = vehicle.name.take(28)
        canvas.drawText(displayName, 96f, 368f, namePaint)

        // Plate number
        val plateDisplay = vehicle.plateNumber.ifBlank { "PLAT BELUM DIISI" }
        val platePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 36f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.1f
        }
        canvas.drawText(plateDisplay, 96f, 428f, platePaint)

        // Divider
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderStroke
            strokeWidth = 2f
        }
        canvas.drawLine(96f, 476f, CARD_WIDTH - 96f, 476f, divPaint)

        // Odometer + Service Count metric row
        drawMetricBox(
            canvas = canvas,
            rect = RectF(96f, 520f, 520f, 690f),
            label = "ODOMETER SAAT INI",
            value = GarageCalculations.formatKm(vehicle.odometerKm),
            valueColor = textWhite,
            bgColor = cardElevated,
            borderColor = borderStroke
        )
        drawMetricBox(
            canvas = canvas,
            rect = RectF(560f, 520f, CARD_WIDTH - 96f, 690f),
            label = "RIWAYAT SERVIS",
            value = "$totalServiceRecords Catatan",
            valueColor = cyan,
            bgColor = cardElevated,
            borderColor = borderStroke
        )

        // Maintenance / Oil Health Card
        val healthCard = RectF(96f, 730f, CARD_WIDTH - 96f, 995f)
        val elevatedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardElevated }
        val healthBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = healthColor
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(healthCard, 28f, 28f, elevatedPaint)
        canvas.drawRoundRect(healthCard, 28f, 28f, healthBorderPaint)

        val sectionLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.06f
        }
        val healthTitle = if (vehicle.type.isOilFree) {
            "BEBAS OLI • SERVIS BERKALA EV"
        } else {
            "KESEHATAN OLI / SERVIS BERKALA"
        }
        canvas.drawText(healthTitle, 136f, 788f, sectionLabelPaint)

        val percentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = healthColor
            textSize = 54f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("${health.healthPercent}% • ${health.status.label}", 136f, 860f, percentPaint)

        // Progress bar track
        val barLeft = 136f
        val barRight = CARD_WIDTH - 136f
        val barTop = 890f
        val barBottom = 922f
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgTop }
        canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barBottom), 16f, 16f, trackPaint)

        val fillWidth = (barRight - barLeft) * (health.healthPercent / 100f)
        if (fillWidth > 4f) {
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = healthColor }
            canvas.drawRoundRect(
                RectF(barLeft, barTop, barLeft + fillWidth, barBottom),
                16f, 16f, fillPaint
            )
        }

        val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        canvas.drawText(
            "Terpakai: ${GarageCalculations.formatKm(health.usedKm)}   •   Sisa: ${GarageCalculations.formatKm(health.remainingKm)}",
            136f, 966f, detailPaint
        )

        // Tax STNK card
        val taxRect = RectF(96f, 1035f, CARD_WIDTH - 96f, 1185f)
        canvas.drawRoundRect(taxRect, 24f, 24f, elevatedPaint)
        canvas.drawRoundRect(taxRect, 24f, 24f, borderPaint)
        canvas.drawText("PAJAK STNK", 136f, 1088f, sectionLabelPaint)

        val taxMainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = taxColor
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val taxText = if (tax.level == TaxAlertLevel.BELUM_DIISI) {
            "Belum Diisi"
        } else {
            "${tax.dateLabel}  (${tax.label})"
        }
        canvas.drawText(taxText, 136f, 1144f, taxMainPaint)

        // Footer
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 24f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        canvas.drawText(
            "Dibuat secara offline oleh BoncengTalk • Interkom & Garasi Touring",
            CARD_WIDTH / 2f,
            1256f,
            footerPaint
        )

        return bitmap
    }

    private fun drawMetricBox(
        canvas: Canvas,
        rect: RectF,
        label: String,
        value: String,
        valueColor: Int,
        bgColor: Int,
        borderColor: Int
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(rect, 24f, 24f, bgPaint)
        canvas.drawRoundRect(rect, 24f, 24f, borderPaint)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#9AA8BC")
            textSize = 23f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.05f
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = valueColor
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(label, rect.left + 32f, rect.top + 62f, labelPaint)
        canvas.drawText(value, rect.left + 32f, rect.top + 124f, valuePaint)
    }
}
