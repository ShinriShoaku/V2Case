package ame.project.v2case.facetracking

import android.graphics.Bitmap
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

/**
 * Analyzer CameraX: mengubah tiap frame menjadi Bitmap,
 * merotasinya sesuai orientasi sensor, lalu meneruskannya ke FaceTrackingEngine.
 */
class CameraFrameAnalyzer(
    private val engine: FaceTrackingEngine
) : ImageAnalysis.Analyzer {

    override fun analyze(imageProxy: ImageProxy) {
        try {
            // Gunakan toBitmap() bawaan CameraX 1.3+ yang jauh lebih cepat & efisien.
            val bitmap = imageProxy.toBitmap()
            
            val rotated = ROIUtils.rotateBitmap(bitmap, imageProxy.imageInfo.rotationDegrees)

            val timestampMs = imageProxy.imageInfo.timestamp / 1_000_000L
            engine.processFrame(rotated, timestampMs)
        } catch (e: Exception) {
            Log.e("CameraFrameAnalyzer", "Error analyzing image", e)
        } finally {
            imageProxy.close()
        }
    }
}
