package com.example.gpsstampcamera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.location.Location
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Burns GPS coordinates into the bottom-left corner of a photo and saves it to the gallery. */
object PhotoStamper {

    private const val MAX_EDGE = 4096
    private const val ALBUM = "GPSStamp"

    /** Returns the gallery Uri of the stamped photo. Run off the main thread. */
    fun process(context: Context, rawPhoto: File, location: Location?, takenAt: Date): Uri {
        val bitmap = decodeUpright(rawPhoto)
        drawStamp(bitmap, stampLines(location, takenAt))

        // Write the stamped JPEG to a temp file, add EXIF GPS tags, then copy to MediaStore.
        val out = File(rawPhoto.parentFile, "stamped_${rawPhoto.name}")
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bitmap.recycle()
        writeExif(out, location, takenAt)

        val uri = saveToGallery(context, out, takenAt)
        out.delete()
        rawPhoto.delete()
        return uri
    }

    fun formatLat(lat: Double) = String.format(Locale.US, "%.6f° %s", abs(lat), if (lat >= 0) "N" else "S")
    fun formatLon(lon: Double) = String.format(Locale.US, "%.6f° %s", abs(lon), if (lon >= 0) "E" else "W")

    fun stampLines(location: Location?, takenAt: Date): List<String> {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(takenAt)
        if (location == null) return listOf("Location unavailable", time)
        val lines = mutableListOf(
            "Lat: ${formatLat(location.latitude)}",
            "Lon: ${formatLon(location.longitude)}",
        )
        val extra = mutableListOf<String>()
        if (location.hasAltitude()) extra += String.format(Locale.US, "Alt: %.0f m", location.altitude)
        if (location.hasAccuracy()) extra += String.format(Locale.US, "±%.0f m", location.accuracy)
        if (extra.isNotEmpty()) lines += extra.joinToString("   ")
        lines += time
        return lines
    }

    /** Decodes the JPEG (downsampled if huge) and rotates it per its EXIF orientation. */
    private fun decodeUpright(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE) sample *= 2

        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inMutable = true }
        val decoded = BitmapFactory.decodeFile(file.path, opts)
            ?: throw IllegalStateException("Could not read the photo")

        val matrix = Matrix()
        when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
        }
        val upright = if (matrix.isIdentity) decoded
        else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            .also { if (it !== decoded) decoded.recycle() }

        return if (upright.isMutable) upright
        else upright.copy(Bitmap.Config.ARGB_8888, true).also { upright.recycle() }
    }

    /** Draws the text lines on a translucent box anchored to the bottom-left corner. */
    private fun drawStamp(bitmap: Bitmap, lines: List<String>) {
        val canvas = Canvas(bitmap)
        val shortSide = min(bitmap.width, bitmap.height).toFloat()
        val textSize = shortSide / 30f
        val margin = shortSide / 40f
        val pad = textSize * 0.5f

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setShadowLayer(textSize / 10f, 0f, 0f, Color.BLACK)
        }
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 0, 0, 0) }

        val fm = textPaint.fontMetrics
        val lineHeight = fm.descent - fm.ascent
        val boxWidth = lines.maxOf { textPaint.measureText(it) } + 2 * pad
        val boxHeight = lineHeight * lines.size + 2 * pad

        val bottom = bitmap.height - margin
        val box = RectF(margin, bottom - boxHeight, margin + boxWidth, bottom)
        canvas.drawRoundRect(box, pad, pad, boxPaint)

        var baseline = box.top + pad - fm.ascent
        for (line in lines) {
            canvas.drawText(line, box.left + pad, baseline, textPaint)
            baseline += lineHeight
        }
    }

    private fun writeExif(file: File, location: Location?, takenAt: Date) {
        val exif = ExifInterface(file.path)
        val exifTime = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(takenAt)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifTime)
        exif.setAttribute(ExifInterface.TAG_DATETIME, exifTime)
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        if (location != null) exif.setGpsInfo(location)
        exif.saveAttributes()
    }

    private fun saveToGallery(context: Context, file: File, takenAt: Date): Uri {
        val name = "GPS_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(takenAt) + ".jpg"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.DATE_TAKEN, takenAt.time)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), ALBUM)
                dir.mkdirs()
                @Suppress("DEPRECATION")
                put(MediaStore.Images.Media.DATA, File(dir, name).absolutePath)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create gallery entry")
        try {
            resolver.openOutputStream(uri).use { out ->
                requireNotNull(out) { "Could not open gallery entry" }
                file.inputStream().use { it.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }
}
