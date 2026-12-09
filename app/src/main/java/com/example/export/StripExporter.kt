package com.example.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.local.RaceCaptureWithMarkers
import com.example.data.model.CaptureTimingMetadata
import com.example.data.model.formatDeltaTime
import com.example.data.model.formatRaceTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExportResult(
    val galleryUri: Uri?,
    val shareUri: Uri,
    val fileName: String
)

object StripExporter {

    suspend fun renderVerificationBitmap(
        rawStrip: Bitmap,
        race: RaceCaptureWithMarkers,
        metadata: CaptureTimingMetadata
    ): Bitmap = withContext(Dispatchers.Default) {
        val capture = race.capture
        val sortedMarkers = race.markers.sortedBy { it.timeOffsetMs }

        // Scale wide strips sensibly if enormous while keeping narrow strips sharp
        val stripWidth = rawStrip.width.coerceAtLeast(800)
        val stripHeight = rawStrip.height.coerceIn(480, 900)
        val headerHeight = 112
        val rulerHeight = 48
        val footerRowHeight = 42
        val footerPadding = 36
        val footerHeight = if (sortedMarkers.isEmpty()) {
            110
        } else {
            92 + sortedMarkers.size * footerRowHeight + if (capture.notes.isNotBlank()) 44 else 0
        }

        val totalWidth = stripWidth
        val totalHeight = headerHeight + rulerHeight + stripHeight + footerHeight

        val outBitmap = Bitmap.createBitmap(totalWidth, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBitmap)

        // Background
        canvas.drawColor(Color.parseColor("#0A0D12"))

        // Header bar
        val headerPaint = Paint().apply { color = Color.parseColor("#121721") }
        canvas.drawRect(0f, 0f, totalWidth.toFloat(), headerHeight.toFloat(), headerPaint)

        val accentPaint = Paint().apply { color = Color.parseColor("#FF2D46") }
        canvas.drawRect(0f, 0f, 10f, headerHeight.toFloat(), accentPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F3F6FA")
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(capture.eventName.ifBlank { "Photo Finish" }, 30f, 48f, titlePaint)

        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            .format(Date(capture.createdAtMillis))
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#9AA7BD")
            textSize = 22f
            typeface = Typeface.MONOSPACE
        }
        val fpsText = String.format(
            Locale.US,
            "%.1f FPS  •  WIND %s  •  %s  •  %s",
            capture.actualFps,
            capture.windSpeed.ifBlank { "N/A" },
            capture.triggerMode,
            dateStr
        )
        canvas.drawText(fpsText, 30f, 86f, subPaint)

        // Brand badge on right
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D4FF2A")
            textSize = 24f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("SPLITLINE TIMING", totalWidth - 28f, 48f, brandPaint)

        // Time ruler band
        val rulerBg = Paint().apply { color = Color.parseColor("#161D2A") }
        val rulerTop = headerHeight.toFloat()
        val rulerBottom = (headerHeight + rulerHeight).toFloat()
        canvas.drawRect(0f, rulerTop, totalWidth.toFloat(), rulerBottom, rulerBg)

        // Draw photo-finish strip
        val stripTop = headerHeight + rulerHeight
        val destRect = Rect(0, stripTop, totalWidth, stripTop + stripHeight)
        val srcRect = Rect(0, 0, rawStrip.width, rawStrip.height)
        canvas.drawBitmap(rawStrip, srcRect, destRect, Paint(Paint.FILTER_BITMAP_FLAG))

        // Draw time ruler ticks across totalDurationMs
        val totalDuration = capture.totalDurationMs.coerceAtLeast(100.0)
        val tickStepMs = when {
            totalDuration <= 1500.0 -> 100.0
            totalDuration <= 4000.0 -> 250.0
            totalDuration <= 10000.0 -> 500.0
            else -> 1000.0
        }
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#69768E")
            strokeWidth = 2f
        }
        val gridPaint = Paint().apply {
            color = Color.argb(45, 255, 255, 255)
            strokeWidth = 1.5f
            pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
        }
        val tickLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D5DFEE")
            textSize = 18f
            typeface = Typeface.MONOSPACE
        }

        val scaleX = totalWidth.toFloat() / rawStrip.width.coerceAtLeast(1).toFloat()
        var tMs = 0.0
        while (tMs <= totalDuration) {
            val colIdx = columnForTimeMs(tMs, metadata.columnTimesMs, rawStrip.width, capture.slitWidthPx, totalDuration)
            val xPos = (colIdx * capture.slitWidthPx * scaleX).coerceIn(0f, totalWidth - 1f)
            canvas.drawLine(xPos, rulerBottom - 14f, xPos, rulerBottom, tickPaint)
            canvas.drawLine(xPos, stripTop.toFloat(), xPos, (stripTop + stripHeight).toFloat(), gridPaint)
            val label = formatRaceTime(tMs)
            val labelX = xPos.coerceIn(6f, (totalWidth - 88).toFloat())
            canvas.drawText(label, labelX + 4f, rulerTop + 26f, tickLabelPaint)
            tMs += tickStepMs
        }

        // Draw tagged athlete vertical hairlines & callout tags
        sortedMarkers.forEachIndexed { idx, marker ->
            val xPos = ((marker.columnIndex * capture.slitWidthPx) * scaleX)
                .coerceIn(2f, (totalWidth - 2).toFloat())
            val markerColor = marker.colorArgb.toInt()
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = markerColor
                strokeWidth = 3.5f
            }
            canvas.drawLine(xPos, stripTop.toFloat(), xPos, (stripTop + stripHeight).toFloat(), linePaint)

            val pillText = "L${marker.laneNumber} ${marker.athleteName} • ${formatRaceTime(marker.timeOffsetMs)}"
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0A0D12")
                textSize = 20f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val textWidth = textPaint.measureText(pillText)
            val pillW = textWidth + 24f
            val pillH = 34f
            val rowSlot = idx % 4
            val pillTop = stripTop + 16f + rowSlot * (pillH + 10f)
            val pillLeft = (xPos + 8f).coerceAtMost(totalWidth - pillW - 10f)
            val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
            val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = markerColor }
            canvas.drawRoundRect(pillRect, 8f, 8f, pillBgPaint)
            canvas.drawText(pillText, pillLeft + 12f, pillTop + 24f, textPaint)
        }

        // Footer results ledger
        val footerTop = (stripTop + stripHeight).toFloat()
        val footerBg = Paint().apply { color = Color.parseColor("#121721") }
        canvas.drawRect(0f, footerTop, totalWidth.toFloat(), totalHeight.toFloat(), footerBg)

        val footerHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#9AA7BD")
            textSize = 20f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText("OFFICIAL SPLIT RESULTS", 28f, footerTop + 36f, footerHeaderPaint)

        val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F3F6FA")
            textSize = 24f
            typeface = Typeface.MONOSPACE
        }
        if (sortedMarkers.isEmpty()) {
            canvas.drawText("No athlete lane markers placed.", 28f, footerTop + 76f, subPaint)
        } else {
            val leaderTime = sortedMarkers.first().timeOffsetMs
            sortedMarkers.forEachIndexed { rank, marker ->
                val y = footerTop + 78f + rank * footerRowHeight
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = marker.colorArgb.toInt() }
                canvas.drawCircle(36f, y - 8f, 8f, dotPaint)
                val delta = if (rank == 0) "WIN" else formatDeltaTime(marker.timeOffsetMs - leaderTime)
                val line = String.format(
                    Locale.US,
                    "#%d  L%-2d %-18s  %9s  (%s)",
                    rank + 1,
                    marker.laneNumber,
                    marker.athleteName.take(18),
                    formatRaceTime(marker.timeOffsetMs),
                    delta
                )
                canvas.drawText(line, 56f, y, rowPaint)
            }
        }

        if (capture.notes.isNotBlank()) {
            val notesY = totalHeight - footerPadding.toFloat() + 12f
            canvas.drawText("Notes: ${capture.notes}", 28f, notesY, subPaint)
        }

        outBitmap
    }

    private fun columnForTimeMs(
        targetMs: Double,
        columnTimesMs: List<Double>,
        rawWidth: Int,
        slitWidthPx: Int,
        totalDurationMs: Double
    ): Int {
        if (columnTimesMs.isNotEmpty()) {
            val idx = columnTimesMs.indexOfFirst { it >= targetMs }
            return if (idx >= 0) idx else columnTimesMs.lastIndex
        }
        val totalCols = (rawWidth / slitWidthPx.coerceAtLeast(1)).coerceAtLeast(1)
        return ((targetMs / totalDurationMs) * (totalCols - 1)).toInt().coerceIn(0, totalCols - 1)
    }

    suspend fun exportAndPrepareShare(
        context: Context,
        renderedBitmap: Bitmap,
        eventName: String
    ): ExportResult = withContext(Dispatchers.IO) {
        val safeName = eventName
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "photo_finish" }
        val fileName = "${safeName}_${System.currentTimeMillis()}.png"

        // Save shareable cache file via FileProvider
        val exportDir = File(context.cacheDir, "exports").apply { if (!exists()) mkdirs() }
        val shareFile = File(exportDir, fileName)
        FileOutputStream(shareFile).use { out ->
            renderedBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            shareFile
        )

        // Save to MediaStore Pictures/SplitLine (zero storage permissions needed on Android 10+)
        val galleryUri = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/SplitLine")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        renderedBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                uri
            } else {
                null
            }
        }.getOrNull()

        ExportResult(
            galleryUri = galleryUri,
            shareUri = shareUri,
            fileName = fileName
        )
    }

    fun buildShareIntent(shareUri: Uri, eventName: String): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, shareUri)
            putExtra(Intent.EXTRA_SUBJECT, "$eventName — Photo Finish")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
