package com.example.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.model.CrossingPhotoRecord
import com.example.data.model.formatRaceTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrossingPhotoExporter {

    suspend fun saveStampedCrossingPhoto(
        context: Context,
        rawFrame: Bitmap,
        crossingIndex: Int,
        elapsedMs: Double,
        wallClockMillis: Long,
        columnIndex: Int,
        eventName: String,
        fps: Double
    ): CrossingPhotoRecord = withContext(Dispatchers.IO) {
        val stamped = rawFrame.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(stamped)
        val w = stamped.width.toFloat()
        val h = stamped.height.toFloat()

        // Vertical finish-line guide matching center slit
        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, 255, 45, 70)
            strokeWidth = (w * 0.012f).coerceIn(6f, 16f)
        }
        canvas.drawLine(w / 2f, 0f, w / 2f, h, bandPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF2D46")
            strokeWidth = (w * 0.003f).coerceIn(2f, 4f)
        }
        canvas.drawLine(w / 2f, 0f, w / 2f, h, linePaint)

        val scale = (minOf(w, h) / 720f).coerceIn(0.65f, 1.5f)
        val pad = 16f * scale
        val wallStr = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(wallClockMillis))
        val splitStr = formatRaceTime(elapsedMs)
        val label = "Auto #$crossingIndex"

        // Top-left badge
        val badgeText = "SPLITLINE AUTO-LINE  •  #${crossingIndex}"
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D4FF2A")
            textSize = 20f * scale
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val badgeW = badgeTextPaint.measureText(badgeText) + 24f * scale
        val badgeH = 38f * scale
        val badgeRect = RectF(pad, pad, pad + badgeW, pad + badgeH)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 10, 13, 18)
        }
        canvas.drawRoundRect(badgeRect, 10f * scale, 10f * scale, bgPaint)
        canvas.drawText(badgeText, pad + 12f * scale, pad + 26f * scale, badgeTextPaint)

        // Bottom telemetry strip
        val barH = 74f * scale
        val barTop = h - barH - pad
        val barRect = RectF(pad, barTop, w - pad, h - pad)
        canvas.drawRoundRect(barRect, 12f * scale, 12f * scale, bgPaint)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF2D46")
        }
        canvas.drawRoundRect(
            RectF(pad, barTop, pad + 8f * scale, h - pad),
            4f * scale,
            4f * scale,
            accentPaint
        )

        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f * scale
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText(splitStr, pad + 22f * scale, barTop + 34f * scale, timePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#9AA7BD")
            textSize = 18f * scale
            typeface = Typeface.MONOSPACE
        }
        val metaLine = String.format(
            Locale.US,
            "%s  •  %s  •  %.0f FPS",
            eventName.ifBlank { "Photo Finish" }.take(20),
            wallStr,
            fps.coerceAtLeast(1.0)
        )
        canvas.drawText(metaLine, pad + 22f * scale, barTop + 60f * scale, subPaint)

        val crossingsDir = File(context.filesDir, "crossings").apply {
            if (!exists()) mkdirs()
        }
        val fileName = "cross_${wallClockMillis}_${crossingIndex}.jpg"
        val localFile = File(crossingsDir, fileName)
        FileOutputStream(localFile).use { out ->
            stamped.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }

        CrossingPhotoRecord(
            index = crossingIndex,
            timeMs = elapsedMs,
            wallClockMillis = wallClockMillis,
            columnIndex = columnIndex,
            photoFilePath = localFile.absolutePath,
            label = label
        )
    }

    suspend fun copyCrossingToGallery(context: Context, localFilePath: String) = withContext(Dispatchers.IO) {
        val localFile = File(localFilePath)
        if (!localFile.exists() || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, localFile.name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/SplitLine")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    localFile.inputStream().use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
        }
    }

    fun buildShareIntent(context: Context, filePath: String, title: String): Intent? {
        val file = File(filePath)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
