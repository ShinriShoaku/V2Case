package ame.project.v2case.facetracking

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import ame.project.v2case.opencv.OpenCvFaceGate
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Pipeline utama n:2live dengan optimasi akurasi dan performa.
 */
class FaceTrackingEngine(
    private val context: Context,
    initialMode: TrackingMode = TrackingMode.BALANCE,
    private val listener: FaceTrackingListener
) {

    @Volatile
    var trackingMode: TrackingMode = initialMode
        private set

    @Volatile
    private var fullDetectionWidth = 480
    @Volatile
    private var fullDetectionHeight = 360
    @Volatile
    private var lastRoi: Rect? = null
    @Volatile
    private var optionalFeaturesEnabled = true

    private val frameCount = AtomicInteger(0)
    private val isDetecting = AtomicBoolean(false)
    private val consecutiveMisses = AtomicInteger(0)
    private val maxConsecutiveMissesBeforeReset = 10
    private val lastSentTimestampMs = AtomicLong(0L)

    private val openCvGate: OpenCvFaceGate by lazy { OpenCvFaceGate(context) }
    private val gateConsecutiveMisses = AtomicInteger(0)

    private val faceLandmarkerHelper: FaceLandmarkerHelper by lazy {
        FaceLandmarkerHelper(
            context = context,
            resultListener = { result, _ -> onDetectionResult(result) },
            errorListener = { msg ->
                isDetecting.set(false)
                listener.onError(msg)
            }
        )
    }

    private data class PendingFrame(
        val wasFullDetection: Boolean,
        val roiUsed: Rect?,
        val processedWidth: Int,
        val processedHeight: Int,
        val originalWidth: Int,
        val originalHeight: Int,
        val timestampMs: Long
    )

    @Volatile
    private var pendingFrame: PendingFrame? = null

    fun processFrame(bitmap: Bitmap, timestampMs: Long) {
        if (!isDetecting.compareAndSet(false, true)) {
            return
        }

        // OpenCV Gate: Hanya memblokir MediaPipe jika sudah yakin tidak ada wajah sama sekali.
        if (openCvGate.isReady) {
            val haarRect = openCvGate.detectFaceRect(bitmap)
            if (haarRect == null) {
                val misses = gateConsecutiveMisses.incrementAndGet()
                // Toleransi 5 frame sebelum MediaPipe di-skip total.
                if (misses >= 5 && lastRoi == null) {
                    isDetecting.set(false)
                    handleGateMiss()
                    return
                }
            } else {
                gateConsecutiveMisses.set(0)
                seedOrValidateRoiFromHaar(haarRect, bitmap.width, bitmap.height)
            }
        }

        val count = frameCount.getAndIncrement()
        val roi = lastRoi
        val forceFullDetection = roi == null || count % trackingMode.skipFrames == 0
        val safeTimestamp = nextMonotonicTimestamp(timestampMs)

        if (forceFullDetection) {
            runFullDetection(bitmap, safeTimestamp)
        } else {
            runFastTracking(bitmap, roi, safeTimestamp)
        }
    }

    private fun seedOrValidateRoiFromHaar(haarRect: Rect, imageWidth: Int, imageHeight: Int) {
        val currentRoi = lastRoi
        if (currentRoi == null) {
            // Cold start: pakai hasil OpenCV
            lastRoi = ROIUtils.buildRoiFromFace(
                RectF(
                    haarRect.left.toFloat() / imageWidth,
                    haarRect.top.toFloat() / imageHeight,
                    haarRect.right.toFloat() / imageWidth,
                    haarRect.bottom.toFloat() / imageHeight
                ),
                imageWidth,
                imageHeight
            )
        } else {
            // Steady state: cek apakah wajah pindah jauh.
            // Gunakan intersection area untuk validasi.
            val overlap = Rect()
            if (!overlap.setIntersect(currentRoi, haarRect) || overlap.width() * overlap.height() < (haarRect.width() * haarRect.height() * 0.2)) {
                // Wajah pindah jauh, reset ROI agar Full Detection MediaPipe terpicu.
                lastRoi = null
            }
        }
    }

    private fun handleGateMiss() {
        if (gateConsecutiveMisses.get() >= maxConsecutiveMissesBeforeReset) {
            lastRoi = null
            listener.onNoFaceDetected()
        }
    }

    private fun nextMonotonicTimestamp(candidate: Long): Long {
        val last = lastSentTimestampMs.get()
        val safe = if (candidate <= last) last + 1 else candidate
        lastSentTimestampMs.set(safe)
        return safe
    }

    private fun runFullDetection(bitmap: Bitmap, timestampMs: Long) {
        val downscaled = ROIUtils.downscale(bitmap, fullDetectionWidth, fullDetectionHeight)
        pendingFrame = PendingFrame(true, null, downscaled.width, downscaled.height, bitmap.width, bitmap.height, timestampMs)
        faceLandmarkerHelper.detectAsync(downscaled, timestampMs)
    }

    private fun runFastTracking(bitmap: Bitmap, roi: Rect, timestampMs: Long) {
        val cropped = ROIUtils.cropToRoi(bitmap, roi)
        pendingFrame = PendingFrame(false, roi, cropped.width, cropped.height, bitmap.width, bitmap.height, timestampMs)
        faceLandmarkerHelper.detectAsync(cropped, timestampMs)
    }

    private fun onDetectionResult(result: FaceLandmarkerResult) {
        val pending = pendingFrame
        isDetecting.set(false)
        if (pending == null) return

        if (result.faceLandmarks().isEmpty()) {
            handleMiss(pending)
            return
        }
        consecutiveMisses.set(0)

        val landmarks = result.faceLandmarks()[0]

        // PENTING: Gunakan titik Pupil (468, 473) untuk akurasi tinggi posisi mata.
        val leftEyeNorm = averagePoints(landmarks, FaceLandmarkerHelper.LEFT_EYE_INDICES)
        val rightEyeNorm = averagePoints(landmarks, FaceLandmarkerHelper.RIGHT_EYE_INDICES)

        // Hitung bounding box baru untuk ROI berikutnya
        var minX = 1f; var minY = 1f; var maxX = 0f; var maxY = 0f
        for (lm in landmarks) {
            minX = minOf(minX, lm.x()); minY = minOf(minY, lm.y())
            maxX = maxOf(maxX, lm.x()); maxY = maxOf(maxY, lm.y())
        }
        val faceBoxNormalized = RectF(minX, minY, maxX, maxY)

        val finalLeftEye: PointF
        val finalRightEye: PointF
        val finalFaceBox: RectF

        if (pending.wasFullDetection) {
            finalLeftEye = leftEyeNorm
            finalRightEye = rightEyeNorm
            finalFaceBox = faceBoxNormalized
            lastRoi = ROIUtils.buildRoiFromFace(faceBoxNormalized, pending.originalWidth, pending.originalHeight)
        } else {
            val roi = pending.roiUsed!!
            finalLeftEye = ROIUtils.remapRoiPointToFullImage(leftEyeNorm, roi, pending.originalWidth, pending.originalHeight)
            finalRightEye = ROIUtils.remapRoiPointToFullImage(rightEyeNorm, roi, pending.originalWidth, pending.originalHeight)

            val topLeft = ROIUtils.remapRoiPointToFullImage(PointF(faceBoxNormalized.left, faceBoxNormalized.top), roi, pending.originalWidth, pending.originalHeight)
            val bottomRight = ROIUtils.remapRoiPointToFullImage(PointF(faceBoxNormalized.right, faceBoxNormalized.bottom), roi, pending.originalWidth, pending.originalHeight)
            finalFaceBox = RectF(topLeft.x, topLeft.y, bottomRight.x, bottomRight.y)

            // ROI Smoothing: jangan ganti ROI secara drastis jika perubahan kecil.
            val newRoi = ROIUtils.buildRoiFromFace(finalFaceBox, pending.originalWidth, pending.originalHeight)
            lastRoi = smoothRoi(lastRoi, newRoi)
        }

        // Tambahkan Face Shape jika fitur opsional diaktifkan
        val faceShape = if (optionalFeaturesEnabled) {
            landmarks.map { lm ->
                if (pending.wasFullDetection) {
                    PointF(lm.x(), lm.y())
                } else {
                    ROIUtils.remapRoiPointToFullImage(
                        PointF(lm.x(), lm.y()),
                        pending.roiUsed!!,
                        pending.originalWidth,
                        pending.originalHeight
                    )
                }
            }
        } else null

        listener.onEyeLandmarksDetected(
            EyeLandmarks(
                finalLeftEye,
                finalRightEye,
                finalFaceBox,
                faceShape,
                pending.originalWidth,
                pending.originalHeight,
                pending.timestampMs
            )
        )
    }

    private fun smoothRoi(oldRoi: Rect?, newRoi: Rect): Rect {
        if (oldRoi == null) return newRoi
        // Jika perubahan posisi pusat ROI kurang dari 2%, pertahankan ROI lama untuk stabilitas deteksi.
        val oldCenterX = (oldRoi.left + oldRoi.right) / 2
        val oldCenterY = (oldRoi.top + oldRoi.bottom) / 2
        val newCenterX = (newRoi.left + newRoi.right) / 2
        val newCenterY = (newRoi.top + newRoi.bottom) / 2
        
        val dist = Math.sqrt(Math.pow((oldCenterX - newCenterX).toDouble(), 2.0) + Math.pow((oldCenterY - newCenterY).toDouble(), 2.0))
        return if (dist < oldRoi.width() * 0.05) oldRoi else newRoi
    }

    private fun handleMiss(pending: PendingFrame) {
        if (pending.wasFullDetection) {
            lastRoi = null
            listener.onNoFaceDetected()
            return
        }
        if (consecutiveMisses.incrementAndGet() >= maxConsecutiveMissesBeforeReset) {
            lastRoi = null
            listener.onNoFaceDetected()
        }
    }

    private fun averagePoints(landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>, indices: IntArray): PointF {
        var sumX = 0f; var sumY = 0f
        indices.forEach { idx -> sumX += landmarks[idx].x(); sumY += landmarks[idx].y() }
        return PointF(sumX / indices.size, sumY / indices.size)
    }

    fun setTrackingMode(mode: TrackingMode) { trackingMode = mode }
    fun setDetectionResolution(w: Int, h: Int) { fullDetectionWidth = w; fullDetectionHeight = h }
    fun setOptionalFeaturesEnabled(e: Boolean) { optionalFeaturesEnabled = e }
    fun release() { faceLandmarkerHelper.close() }

    companion object { }
}
