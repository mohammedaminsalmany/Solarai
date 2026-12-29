package app.darlex.workspace.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import app.darlex.workspace.DarlexImage
import app.darlex.workspace.VisionFusion
import app.darlex.workspace.VisionImageStats
import app.darlex.workspace.VisionTools
import com.caverock.androidsvg.SVG
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/**
 * v2.3.5 — photo import + thumbnail helpers for the composer's Take photo / Upload photo flow.
 * Every picked or captured photo is downscaled (max 1600 px), re-encoded as JPEG and copied
 * into filesDir/attachments/ so chats keep their own local copy (no permission needed later).
 *
 * v2.5.0 — adds EXIF orientation correction at import (sideways phone photos are stored
 * upright so both the preview and the vision model see them correctly), a secret vision
 * payload builder (max 1024 px, JPEG 78, via VisionTools math) and a tiny local color
 * analysis used only when every online vision endpoint is unreachable.
 */
object ImageIo {
    private const val MAX_DIM = 1600
    private const val JPEG_QUALITY = 86

    fun mediaDir(ctx: Context): File = File(ctx.filesDir, "attachments").apply { mkdirs() }

    fun fileFor(ctx: Context, name: String): File = File(mediaDir(ctx), name)

    /** Copies an image from a content Uri (photo picker) into filesDir/attachments. */
    fun importImage(ctx: Context, uri: Uri, displayName: String): DarlexImage? {
        return try {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            importBytes(ctx, bytes, displayName)
        } catch (_: Exception) {
            null
        }
    }

    /** Copies a camera capture temp file into filesDir/attachments. */
    fun importImageFile(ctx: Context, src: File, displayName: String): DarlexImage? {
        return try {
            if (!src.exists() || src.length() == 0L) return null
            importBytes(ctx, src.readBytes(), displayName)
        } catch (_: Exception) {
            null
        }
    }

    /** v2.5.0 — used when a picture is picked through "Attach file" instead of the photo picker. */
    fun importImageBytes(ctx: Context, bytes: ByteArray, displayName: String): DarlexImage? =
        importBytes(ctx, bytes, displayName)

    private fun importBytes(ctx: Context, bytes: ByteArray, displayName: String): DarlexImage? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        // v3.4.0 — sample on the LONG edge (the old "both sides ≥ 1600" test decoded a 4000×3000
        // 12 MP photo at full resolution — an OOM risk). Never allocate more than ~2× MAX_DIM.
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_DIM) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        // v3.4.0 — EXIF orientation via ExifInterface + the pure-Kotlin VisionFusion transform math.
        try {
            val fixed = applyExifOrientation14(bytes, decoded)
            if (fixed !== decoded) { decoded.recycle(); decoded = fixed }
        } catch (_: Exception) {}
        val maxSide = maxOf(decoded.width, decoded.height)
        val scaled = if (maxSide > MAX_DIM) {
            val ratio = MAX_DIM.toFloat() / maxSide
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true
            ).also { if (it !== decoded) decoded.recycle() }
        } else decoded
        val fileName = "img_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().take(6) + ".jpg"
        val dest = File(mediaDir(ctx), fileName)
        try {
            FileOutputStream(dest).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.flush()
            }
        } catch (_: Exception) {
            try { dest.delete() } catch (_: Exception) {}
            return null
        }
        val w = scaled.width
        val h = scaled.height
        try { scaled.recycle() } catch (_: Exception) {}
        // v3.4.0 — keep the basic camera EXIF (make/model/lens/exposure/ISO/focal) next to the
        // stored copy so the vision block can include it — only when not in anonymous mode.
        try {
            val cam = readCameraSummary(bytes)
            if (cam.isNotBlank()) saveCameraSummary(ctx, fileName, cam)
        } catch (_: Exception) {}
        val cleanName = displayName.trim().ifBlank { "Photo.jpg" }
        return DarlexImage(file = fileName, name = cleanName, width = w, height = h, mime = "image/jpeg")
    }

    /**
     * v3.4.0 — applies the EXIF orientation of [bytes] to [bmp] using ExifInterface and the pure
     * [VisionFusion.exifTransformFor] mapping (rotate 0/90/180/270 + horizontal/vertical flip).
     */
    private fun applyExifOrientation14(bytes: ByteArray, bmp: Bitmap): Bitmap {
        val orientation = try {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: Throwable) { return bmp }
        return applyTransform(bmp, orientation)
    }

    private fun applyTransform(bmp: Bitmap, orientation: Int): Bitmap {
        val t = VisionFusion.exifTransformFor(orientation)
        if (t.rotateDegrees == 0 && !t.flipHorizontally && !t.flipVertically) return bmp
        val m = Matrix()
        if (t.rotateDegrees != 0) m.postRotate(t.rotateDegrees.toFloat())
        if (t.flipHorizontally) m.postScale(-1f, 1f)
        if (t.flipVertically) m.postScale(1f, -1f)
        return try {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        } catch (_: Throwable) { bmp }
    }

    // ---- v3.4.0 — camera EXIF (stored beside the upright JPEG, included only when non-anonymous) ----

    private fun metaFile(ctx: Context, fileName: String): File = File(mediaDir(ctx), fileName + ".meta")

    private fun saveCameraSummary(ctx: Context, fileName: String, summary: String) {
        try { metaFile(ctx, fileName).writeText(summary, Charsets.UTF_8) } catch (_: Exception) {}
    }

    fun loadCameraSummary(ctx: Context, fileName: String): String {
        if (fileName.isBlank()) return ""
        return try {
            val f = metaFile(ctx, fileName)
            if (f.exists()) f.readText(Charsets.UTF_8).trim() else ""
        } catch (_: Exception) { "" }
    }

    /**
     * v3.4.0 — basic camera EXIF summary from the original photo bytes: camera make/model, lens,
     * aperture, shutter, ISO, focal length and capture date. No GPS or personal data is read.
     */
    fun readCameraSummary(bytes: ByteArray): String {
        return try {
            val ex = ExifInterface(ByteArrayInputStream(bytes))
            val parts = ArrayList<String>()
            val make = ex.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
            val model = ex.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
            val cam = when {
                model.isNotBlank() && make.isNotBlank() && !model.startsWith(make, ignoreCase = true) -> "$make $model"
                model.isNotBlank() -> model
                make.isNotBlank() -> make
                else -> ""
            }
            if (cam.isNotBlank()) parts.add(cam.take(60))
            ex.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim()?.takeIf { it.isNotBlank() }?.let { parts.add(it.take(40)) }
            ex.getAttribute(ExifInterface.TAG_F_NUMBER)?.trim()?.takeIf { it.isNotBlank() }?.let { v ->
                val n = v.toDoubleOrNull(); if (n != null && n > 0) parts.add("f/" + trimNum(n))
            }
            ex.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.trim()?.takeIf { it.isNotBlank() }?.let { v ->
                val n = v.toDoubleOrNull()
                parts.add(when {
                    n == null || n <= 0 -> v
                    n < 1 -> "1/" + Math.round(1.0 / n) + " s"
                    else -> trimNum(n) + " s"
                })
            }
            ex.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.trim()?.takeIf { it.isNotBlank() }?.let { parts.add("ISO $it") }
            ex.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.trim()?.takeIf { it.isNotBlank() }?.let { v ->
                val n = v.toDoubleOrNull(); if (n != null && n > 0) parts.add(trimNum(n) + " mm") else parts.add(v)
            }
            // Capture date only when the camera wrote a real date (never file-system times).
            val dt = ex.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.trim().orEmpty()
            if (dt.length >= 16 && dt.contains(':')) {
                val iso = dt.take(16).replaceFirst(Regex("^(\\d{4}):(\\d{2}):(\\d{2})"), "$1-$2-$3")
                parts.add("taken $iso")
            }
            parts.joinToString(" · ").take(220)
        } catch (_: Throwable) { "" }
    }

    private fun trimNum(d: Double): String {
        val r = (d * 100).toInt() / 100.0
        return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString().trimEnd('0').trimEnd('.')
    }

    /**
     * v3.4.0 — decodes the stored photo at full vision resolution (long side ≤ [maxSide], default
     * 1536 px), EXIF-upright, with bilinear filtering — never a blurry thumbnail.
     */
    fun decodeForVision(file: File, maxSide: Int = VisionTools.MAX_VISION_SIDE): Bitmap? {
        return try {
            if (!file.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = VisionTools.sampleSizeFor(bounds.outWidth, bounds.outHeight, maxSide)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
            var decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            // EXIF orientation of the stored file (usually already upright; handled when not).
            try {
                val ori = ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                val fixed = applyTransform(decoded, ori)
                if (fixed !== decoded) { decoded.recycle(); decoded = fixed }
            } catch (_: Throwable) {}
            val (tw, th) = VisionTools.scaledDims(decoded.width, decoded.height, maxSide)
            if (tw > 0 && th > 0 && (tw != decoded.width || th != decoded.height)) {
                val scaled = Bitmap.createScaledBitmap(decoded, tw, th, true)
                if (scaled !== decoded) decoded.recycle()
                decoded = scaled
            }
            decoded
        } catch (_: Throwable) { null }
    }

    /**
     * v3.4.0 — bitmap-level image statistics: dominant color palette (top 5), brightness and
     * contrast from a 96 px sample (pure-Kotlin VisionFusion math), plus dimensions, file size
     * and the optional camera EXIF summary.
     */
    fun imageStats(bitmap: Bitmap, fileSizeBytes: Long, cameraSummary: String = ""): VisionImageStats {
        var palette: List<app.darlex.workspace.PaletteColor> = emptyList()
        var brightness = 0
        var contrast = 0
        try {
            val sample = Bitmap.createScaledBitmap(bitmap, 96, 96, true)
            val px = IntArray(sample.width * sample.height)
            sample.getPixels(px, 0, sample.width, 0, 0, sample.width, sample.height)
            palette = VisionFusion.extractPalette(px, 5)
            brightness = VisionFusion.brightnessPercent(px)
            contrast = VisionFusion.contrastPercent(px)
            if (sample !== bitmap) sample.recycle()
        } catch (_: Throwable) {}
        return VisionImageStats(bitmap.width, bitmap.height, fileSizeBytes, palette, brightness, contrast, cameraSummary)
    }

    /** Legacy v2.5.0 helper kept for callers that still use android.media.ExifInterface path. */
    @Suppress("unused")
    private fun applyExifOrientation(bytes: ByteArray, bmp: Bitmap): Bitmap = applyExifOrientation14(bytes, bmp)

    /**
     * v2.5.0 — builds the downscaled JPEG bytes sent to the vision model: longest side
     * ≤ [VisionTools.MAX_VISION_SIDE] (1024 px), JPEG [VisionTools.VISION_JPEG_QUALITY],
     * decoded with inSampleSize so big photos never OOM or exceed API payload limits.
     */
    fun visionJpegBytes(
        file: File,
        maxSide: Int = VisionTools.MAX_VISION_SIDE,
        quality: Int = VisionTools.VISION_JPEG_QUALITY
    ): ByteArray? {
        return try {
            if (!file.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = VisionTools.sampleSizeFor(bounds.outWidth, bounds.outHeight, maxSide)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            // v3.4.0 — apply any EXIF orientation still on the stored file before resizing.
            try {
                val ori = ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                val fixed = applyTransform(decoded, ori)
                if (fixed !== decoded) { decoded.recycle(); decoded = fixed }
            } catch (_: Throwable) {}
            val (tw, th) = VisionTools.scaledDims(decoded.width, decoded.height, maxSide)
            val scaled = if (tw > 0 && th > 0 && (tw != decoded.width || th != decoded.height)) {
                Bitmap.createScaledBitmap(decoded, tw, th, true).also { if (it !== decoded) decoded.recycle() }
            } else decoded
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(40, 95), out)
            if (scaled !== decoded) { try { scaled.recycle() } catch (_: Exception) {} }
            try { decoded.recycle() } catch (_: Exception) {}
            out.toByteArray().takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        }
    }

    /** v2.5.0 — honest local stats (dominant hex color, 0–100 brightness) for the offline fallback. */
    fun localStats(file: File): Pair<String, Int>? {
        return try {
            if (!file.exists()) return null
            val bmp = loadBitmap(file, 32) ?: return null
            val scaled = Bitmap.createScaledBitmap(bmp, 8, 8, true)
            var r = 0L; var g = 0L; var b = 0L; var n = 0
            for (y in 0 until scaled.height) for (x in 0 until scaled.width) {
                val c = scaled.getPixel(x, y)
                r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++
            }
            if (n == 0) return null
            val rr = (r / n).toInt(); val gg = (g / n).toInt(); val bb = (b / n).toInt()
            val hex = String.format(Locale.US, "#%02X%02X%02X", rr, gg, bb)
            val brightness = ((rr * 299 + gg * 587 + bb * 114) / 1000) * 100 / 255
            if (scaled !== bmp) { try { scaled.recycle() } catch (_: Exception) {} }
            try { bmp.recycle() } catch (_: Exception) {}
            hex to brightness
        } catch (_: Throwable) {
            null
        }
    }

    /** Decodes a safely downsampled bitmap for thumbnails and the fullscreen viewer. */
    fun loadBitmap(file: File, reqSize: Int = 512): Bitmap? {
        return try {
            if (!file.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            val half = (reqSize / 2).coerceAtLeast(64)
            while (bounds.outWidth / (sample * 2) >= half && bounds.outHeight / (sample * 2) >= half) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Exception) {
            null
        }
    }

    // =====================================================================================
    // v2.5.5 — SVG image rendering + saving as JPG to Pictures/Solar
    // =====================================================================================

    /** Max side of a saved JPG (crisp 1024×1024 for the 512×512 SVGs). */
    const val SVG_JPG_MAX_PX = 1024
    /** JPEG compression quality for saved images. */
    const val SVG_JPG_QUALITY = 95
    /** Gallery album folder under Pictures where saved JPGs land. */
    const val SVG_FOLDER_NAME = "Solar"

    /**
     * v2.5.5 — renders a sanitized SVG string with AndroidSVG to a crisp white-backed Bitmap
     * (aspect-preserving, max [maxPx] px; default 1024×1024 for the 512×512 viewBox). The solid
     * white background is required because JPG has no transparency.
     */
    fun renderSvgBitmap(svg: String, maxPx: Int = SVG_JPG_MAX_PX): Bitmap? {
        return try {
            val doc = SVG.getFromString(svg)
            val vb = try { doc.documentViewBox } catch (_: Throwable) { null }
            val dw = when {
                doc.documentWidth > 0f -> doc.documentWidth
                vb != null && vb.width() > 0f -> vb.width()
                else -> 512f
            }
            val dh = when {
                doc.documentHeight > 0f -> doc.documentHeight
                vb != null && vb.height() > 0f -> vb.height()
                else -> 512f
            }
            val scale = maxPx.toFloat() / maxOf(dw, dh)
            val outW = (dw * scale).roundToInt().coerceIn(1, maxPx)
            val outH = (dh * scale).roundToInt().coerceIn(1, maxPx)
            val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            val picture = doc.renderToPicture(outW, outH)
            canvas.drawPicture(picture)
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * v2.5.5 — saves an SVG image as a JPG to the device gallery: white background, 1024 px max
     * side, JPEG quality 95, `Pictures/Solar/Solar_<timestamp>.jpg` through MediaStore
     * (RELATIVE_PATH + IS_PENDING on Android 10+ — no storage permission needed). On Android
     * 8–9 it falls back to `getExternalFilesDir(PICTURES)/Solar`. Returns the saved uri / path,
     * or null on failure.
     */
    fun saveSvgAsJpg(ctx: Context, svg: String, displayName: String? = null): String? {
        val bmp = renderSvgBitmap(svg) ?: return null
        val name = displayName?.takeIf { it.isNotBlank() }
            ?: ("Solar_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = ctx.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/" + SVG_FOLDER_NAME)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
                var ok = false
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        ok = bmp.compress(Bitmap.CompressFormat.JPEG, SVG_JPG_QUALITY, out)
                        out.flush()
                    }
                } catch (_: Exception) {
                    ok = false
                }
                if (!ok) {
                    try { resolver.delete(uri, null, null) } catch (_: Exception) {}
                    return null
                }
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                try { resolver.update(uri, done, null, null) } catch (_: Exception) {}
                return uri.toString()
            }
            // Android 8–9: app's Pictures folder, no permission required.
            val base = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: ctx.filesDir
            val dir = File(base, SVG_FOLDER_NAME).apply { mkdirs() }
            val file = File(dir, name)
            FileOutputStream(file).use { out ->
                if (!bmp.compress(Bitmap.CompressFormat.JPEG, SVG_JPG_QUALITY, out)) return null
                out.flush()
            }
            return file.absolutePath
        } catch (_: Throwable) {
            return null
        } finally {
            try { bmp.recycle() } catch (_: Exception) {}
        }
    }

    // =====================================================================================
    // v2.6.0 — real AI-generated raster images: store on disk + save as JPG to Pictures/Solar
    // =====================================================================================

    /** JPEG quality used for the app's local copy of an AI-generated image. */
    const val GENERATED_JPG_QUALITY = 92
    /** Sub-folder of filesDir that holds generated images. */
    const val GENERATED_DIR_NAME = "generated"

    /**
     * v2.6.0 — saves AI-generated image [bytes] (JPEG / PNG / WebP from the image generator) as a
     * crisp JPEG (quality 92) under `filesDir/generated/img_<timestamp>_<rand>.jpg` and returns
     * the path relative to filesDir ("generated/img_….jpg"), so `darlex_data.json` stays tiny and
     * fast across restarts. Returns null when the bytes cannot be decoded as an image.
     */
    fun saveGeneratedImage(filesDir: File, bytes: ByteArray, mime: String = "image/jpeg"): String? {
        if (bytes.isEmpty()) return null
        return try {
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val dir = File(filesDir, GENERATED_DIR_NAME).apply { mkdirs() }
            val name = "img_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().take(6) + ".jpg"
            val dest = File(dir, name)
            try {
                FileOutputStream(dest).use { out ->
                    if (!decoded.compress(Bitmap.CompressFormat.JPEG, GENERATED_JPG_QUALITY, out)) return null
                    out.flush()
                }
            } catch (_: Exception) {
                try { dest.delete() } catch (_: Exception) {}
                return null
            } finally {
                try { decoded.recycle() } catch (_: Exception) {}
            }
            GENERATED_DIR_NAME + "/" + name
        } catch (_: Throwable) {
            null
        }
    }

    /** v2.6.0 — resolves a stored `generatedImagePath` (relative to filesDir, or absolute) to a File. */
    fun generatedImageFile(ctx: Context, path: String): File =
        if (path.startsWith("/")) File(path) else File(ctx.filesDir, path)

    /** Resolves a stored `generatedImagePath` against an explicit filesDir. */
    fun generatedImageFileIn(filesDir: File, path: String): File =
        if (path.startsWith("/")) File(path) else File(filesDir, path)

    /**
     * v2.6.0 — writes [bmp] as a JPEG quality-95 file to the device gallery:
     * `Pictures/Solar/Solar_<timestamp>.jpg` via MediaStore (RELATIVE_PATH + IS_PENDING on
     * Android 10+, no storage permission needed). Returns the saved uri / path, or null.
     */
    private fun saveBitmapAsJpg(ctx: Context, bmp: Bitmap, name: String): String? {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = ctx.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/" + SVG_FOLDER_NAME)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
                var ok = false
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        ok = bmp.compress(Bitmap.CompressFormat.JPEG, SVG_JPG_QUALITY, out)
                        out.flush()
                    }
                } catch (_: Exception) {
                    ok = false
                }
                if (!ok) {
                    try { resolver.delete(uri, null, null) } catch (_: Exception) {}
                    return null
                }
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                try { resolver.update(uri, done, null, null) } catch (_: Exception) {}
                return uri.toString()
            }
            val base = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: ctx.filesDir
            val dir = File(base, SVG_FOLDER_NAME).apply { mkdirs() }
            val file = File(dir, name)
            FileOutputStream(file).use { out ->
                if (!bmp.compress(Bitmap.CompressFormat.JPEG, SVG_JPG_QUALITY, out)) return null
                out.flush()
            }
            return file.absolutePath
        } catch (_: Throwable) {
            return null
        }
    }

    /**
     * v2.6.0 — saves an AI-generated image (stored at [path] under filesDir) as a crisp JPEG
     * quality 95 into `Pictures/Solar/Solar_<timestamp>.jpg` through MediaStore — zero storage
     * permission needed. Returns the saved uri / path, or null on failure.
     */
    fun saveGeneratedImageAsJpg(ctx: Context, path: String, displayName: String? = null): String? {
        val file = generatedImageFile(ctx, path)
        if (!file.exists()) return null
        val bmp = try { BitmapFactory.decodeFile(file.absolutePath) } catch (_: Throwable) { null } ?: return null
        val name = displayName?.takeIf { it.isNotBlank() }
            ?: ("Solar_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg")
        try {
            return saveBitmapAsJpg(ctx, bmp, name)
        } finally {
            try { bmp.recycle() } catch (_: Exception) {}
        }
    }
}
