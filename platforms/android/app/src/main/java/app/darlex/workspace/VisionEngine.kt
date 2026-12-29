package app.darlex.workspace

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Solar 3.4.0 — the bundled on-device vision recognition suite (Google ML Kit, all models ship
 * inside the APK so every detector works offline and without Google Play Services):
 *
 *  - **OCR text recognition** (`com.google.mlkit:text-recognition`) — verbatim text, line order,
 *    blocks (screenshots, receipts, signs, notes, error messages, documents).
 *  - **Image labeling** (`com.google.mlkit:image-labeling`) — concrete labels + confidence %.
 *  - **Object detection** (`com.google.mlkit:object-detection`) — object labels, counts, boxes
 *    (converted to relative positions like top-left / center / bottom-right by [VisionFusion]).
 *  - **Barcode & QR scanning** (`com.google.mlkit:barcode-scanning`) — URLs, Wi-Fi payloads,
 *    emails, phone numbers, ISBN/EAN/UPC product codes, contact cards, raw text.
 *  - **Face detection** (`com.google.mlkit:face-detection`) — privacy-safe count + smiling /
 *    eyes-open summary ONLY; no face recognition and no identity.
 *
 * Every detector runs in parallel on its own thread with a per-detector timeout, and any
 * detector that errors, times out or returns empty is skipped cleanly without affecting the
 * others. [VisionFusion] fuses the results into one grounded block.
 */
object VisionEngine {

    /** Per-detector timeout — a slow/hung detector never blocks the rest of the suite. */
    const val DETECTOR_TIMEOUT_MS = 7_000L

    private const val LABEL_CONFIDENCE = 0.40f

    /** Runs all five on-device detectors in parallel over [bitmap] (already EXIF-upright). */
    fun analyze(bitmap: Bitmap, timeoutMs: Long = DETECTOR_TIMEOUT_MS): VisionOnDevice {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return VisionOnDevice()
        val image = try { InputImage.fromBitmap(bitmap, 0) } catch (_: Throwable) { return VisionOnDevice() }
        val pool = Executors.newFixedThreadPool(5) { r -> Thread(r, "solar-vision").apply { isDaemon = true } }
        val run = ArrayList<String>()
        val failed = ArrayList<String>()
        var ocrText = ""
        var ocrLines = 0
        var ocrBlocks = 0
        var labels: List<VisionLabel> = emptyList()
        var objects: List<DetectedObject> = emptyList()
        var barcodes: List<BarcodeReading> = emptyList()
        var faces: FaceSummary? = null
        try {
            val ocrTask = pool.submit(Callable {
                try {
                    val res = Tasks.await(TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(image), timeoutMs, TimeUnit.MILLISECONDS)
                    Triple(res.text ?: "", res.textBlocks.sumOf { it.lines.size }, res.textBlocks.size)
                } catch (_: Throwable) { null }
            })
            val labelTask = pool.submit(Callable {
                try {
                    val res = Tasks.await(
                        ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(LABEL_CONFIDENCE).build()).process(image),
                        timeoutMs, TimeUnit.MILLISECONDS
                    )
                    res.map { VisionLabel(it.text, (it.confidence * 100f).toInt().coerceIn(0, 100)) }
                        .sortedByDescending { it.confidence }
                } catch (_: Throwable) { null }
            })
            val objectTask = pool.submit(Callable {
                try {
                    val opts = ObjectDetectorOptions.Builder()
                        .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                        .enableMultipleObjects()
                        .enableClassification()
                        .build()
                    val res = Tasks.await(ObjectDetection.getClient(opts).process(image), timeoutMs, TimeUnit.MILLISECONDS)
                    res.mapNotNull { obj ->
                        val best = obj.labels.maxByOrNull { it.confidence } ?: return@mapNotNull null
                        val b = obj.boundingBox
                        DetectedObject(
                            label = best.text,
                            confidence = (best.confidence * 100f).toInt().coerceIn(0, 100),
                            left = b.left, top = b.top, right = b.right, bottom = b.bottom
                        )
                    }
                } catch (_: Throwable) { null }
            })
            val barcodeTask = pool.submit(Callable {
                try {
                    val opts = BarcodeScannerOptions.Builder().build()
                    val res = Tasks.await(BarcodeScanning.getClient(opts).process(image), timeoutMs, TimeUnit.MILLISECONDS)
                    res.mapNotNull { b ->
                        val raw = (b.rawValue ?: b.displayValue ?: "").trim()
                        if (raw.isEmpty()) null else BarcodeReading(barcodeFormatName(b.format), raw)
                    }
                } catch (_: Throwable) { null }
            })
            val faceTask = pool.submit(Callable {
                try {
                    val opts = FaceDetectorOptions.Builder()
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                        .setMinFaceSize(0.12f)
                        .build()
                    val res = Tasks.await(FaceDetection.getClient(opts).process(image), timeoutMs, TimeUnit.MILLISECONDS)
                    var smiling = 0
                    var eyes = 0
                    for (f in res) {
                        if ((f.smilingProbability ?: 0f) > 0.5f) smiling++
                        val gl = f.leftEyeOpenProbability ?: 1f
                        val gr = f.rightEyeOpenProbability ?: 1f
                        if (gl > 0.5f && gr > 0.5f) eyes++
                    }
                    FaceSummary(res.size, smiling, eyes)
                } catch (_: Throwable) { null }
            })

            val ocrRes = await(ocrTask, timeoutMs + 1500)
            if (ocrRes != null) {
                run.add("ocr")
                ocrText = ocrRes.first; ocrLines = ocrRes.second; ocrBlocks = ocrRes.third
            } else failed.add("ocr")

            val labelRes = await(labelTask, timeoutMs + 1500)
            if (labelRes != null) { run.add("labels"); labels = labelRes.take(12) } else failed.add("labels")

            val objectRes = await(objectTask, timeoutMs + 1500)
            if (objectRes != null) { run.add("objects"); objects = objectRes.take(60) } else failed.add("objects")

            val barcodeRes = await(barcodeTask, timeoutMs + 1500)
            if (barcodeRes != null) { run.add("barcodes"); barcodes = barcodeRes.take(12) } else failed.add("barcodes")

            val faceRes = await(faceTask, timeoutMs + 1500)
            if (faceRes != null) { run.add("faces"); faces = faceRes } else failed.add("faces")
        } finally {
            try { pool.shutdownNow() } catch (_: Throwable) {}
        }
        return VisionOnDevice(
            ocrText = VisionFusion.normalizeOcr(ocrText),
            ocrLines = ocrLines,
            ocrBlocks = ocrBlocks,
            labels = labels,
            objects = objects,
            barcodes = barcodes,
            faces = faces,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            enginesRun = run,
            enginesFailed = failed
        )
    }

    /**
     * OCR only — used for scanned / image-only PDF pages rendered by Android's PdfRenderer.
     * Returns "" when no text is found or the recognizer fails/times out (never throws).
     */
    fun recognizeText(bitmap: Bitmap, timeoutMs: Long = 9_000L): String {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return ""
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val res = Tasks.await(
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(image),
                timeoutMs, TimeUnit.MILLISECONDS
            )
            VisionFusion.normalizeOcr(res.text ?: "", 120_000)
        } catch (_: Throwable) { "" }
    }

    private fun <T> await(future: java.util.concurrent.Future<T>, waitMs: Long): T? {
        return try { future.get(waitMs, TimeUnit.MILLISECONDS) } catch (_: Throwable) {
            try { future.cancel(true) } catch (_: Throwable) {}
            null
        }
    }

    private fun barcodeFormatName(format: Int): String = when (format) {
        Barcode.FORMAT_QR_CODE -> "QR_CODE"
        Barcode.FORMAT_AZTEC -> "AZTEC"
        Barcode.FORMAT_CODABAR -> "CODABAR"
        Barcode.FORMAT_CODE_39 -> "CODE_39"
        Barcode.FORMAT_CODE_93 -> "CODE_93"
        Barcode.FORMAT_CODE_128 -> "CODE_128"
        Barcode.FORMAT_DATA_MATRIX -> "DATA_MATRIX"
        Barcode.FORMAT_EAN_13 -> "EAN_13"
        Barcode.FORMAT_EAN_8 -> "EAN_8"
        Barcode.FORMAT_ITF -> "ITF"
        Barcode.FORMAT_PDF417 -> "PDF417"
        Barcode.FORMAT_UPC_A -> "UPC_A"
        Barcode.FORMAT_UPC_E -> "UPC_E"
        else -> "UNKNOWN"
    }
}
