package ame.project.v2case.facetracking

import android.graphics.PointF
import android.graphics.RectF

/**
 * Hasil deteksi yang relevan untuk n:2live: hanya titik mata kiri/kanan
 * (rata-rata dari beberapa landmark di sekitar mata) + bounding box wajah
 * yang dipakai untuk membangun ROI pada frame berikutnya.
 *
 * Koordinat dalam skala normalized (0f..1f) relatif terhadap gambar yang
 * diproses (bukan gambar asli kamera), supaya mudah di-scale ulang di layer UI.
 */
data class EyeLandmarks(
    val leftEye: PointF,
    val rightEye: PointF,
    val faceBoundingBox: RectF,
    val faceShape: List<PointF>? = null, // Opsional: garis bentuk wajah
    val sourceWidth: Int,
    val sourceHeight: Int,
    val timestampMs: Long
)

/**
 * Listener callback dari FaceTrackingEngine ke layer UI (mis. FaceOverlayView).
 */
interface FaceTrackingListener {
    fun onEyeLandmarksDetected(landmarks: EyeLandmarks)
    fun onNoFaceDetected()
    fun onError(message: String)
}