package ame.project.v2case.facetracking

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult

/**
 * Wrapper tipis di atas MediaPipe FaceLandmarker.
 *
 * Model yang dipakai: face_landmarker_v2_with_blendshapes.task
 * (taruh file .task ini di app/src/main/assets/)
 *
 * - GPU delegate diaktifkan by default (fallback ke CPU kalau gagal).
 * - Blendshapes DIMATIKAN karena n:2live hanya butuh titik mata -> lebih ringan.
 * - RunningMode.LIVE_STREAM supaya hasil dikirim lewat callback async,
 *   tidak blocking thread kamera.
 */
class FaceLandmarkerHelper(
    private val context: Context,
    private val resultListener: (FaceLandmarkerResult, MPImage) -> Unit,
    private val errorListener: (String) -> Unit,
    modelName: String = "face_landmarker_v2_with_blendshapes.task",
    minFaceDetectionConfidence: Float = 0.3f,
    minFacePresenceConfidence: Float = 0.3f,
    minTrackingConfidence: Float = 0.3f
) {

    private var faceLandmarker: FaceLandmarker? = null

    init {
        setup(modelName, minFaceDetectionConfidence, minFacePresenceConfidence, minTrackingConfidence)
    }

    private fun setup(
        modelName: String,
        minFaceDetectionConfidence: Float,
        minFacePresenceConfidence: Float,
        minTrackingConfidence: Float
    ) {
        try {
            val baseOptionsBuilder = BaseOptions.builder()
                .setModelAssetPath(modelName)
                .setDelegate(Delegate.GPU) // GPU delegate: hemat CPU & baterai

            val optionsBuilder = FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(baseOptionsBuilder.build())
                .setMinFaceDetectionConfidence(minFaceDetectionConfidence)
                .setMinFacePresenceConfidence(minFacePresenceConfidence)
                .setMinTrackingConfidence(minTrackingConfidence)
                .setOutputFaceBlendshapes(false) // tidak perlu, fokus mata saja
                .setOutputFacialTransformationMatrixes(false)
                .setNumFaces(1)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setResultListener { result, image -> resultListener(result, image) }
                .setErrorListener { e -> errorListener(e.message ?: "FaceLandmarker error") }

            faceLandmarker = FaceLandmarker.createFromOptions(context, optionsBuilder.build())
        } catch (e: Exception) {
            Log.e(TAG, "Gagal inisialisasi FaceLandmarker (GPU), coba fallback CPU", e)
            setupCpuFallback(modelName, minFaceDetectionConfidence, minFacePresenceConfidence, minTrackingConfidence)
        }
    }

    private fun setupCpuFallback(
        modelName: String,
        minFaceDetectionConfidence: Float,
        minFacePresenceConfidence: Float,
        minTrackingConfidence: Float
    ) {
        try {
            val baseOptionsBuilder = BaseOptions.builder()
                .setModelAssetPath(modelName)
                .setDelegate(Delegate.CPU)

            val optionsBuilder = FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(baseOptionsBuilder.build())
                .setMinFaceDetectionConfidence(minFaceDetectionConfidence)
                .setMinFacePresenceConfidence(minFacePresenceConfidence)
                .setMinTrackingConfidence(minTrackingConfidence)
                .setOutputFaceBlendshapes(false)
                .setOutputFacialTransformationMatrixes(false)
                .setNumFaces(1)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setResultListener { result, image -> resultListener(result, image) }
                .setErrorListener { e -> errorListener(e.message ?: "FaceLandmarker error") }

            faceLandmarker = FaceLandmarker.createFromOptions(context, optionsBuilder.build())
        } catch (e: Exception) {
            errorListener("Gagal inisialisasi FaceLandmarker: ${e.message}")
        }
    }

    /**
     * Deteksi async. bitmap sebaiknya SUDAH di-downscale/di-crop (ROI)
     * sebelum dipanggil di sini -> lihat ROIUtils.
     */
    fun detectAsync(bitmap: Bitmap, timestampMs: Long) {
        val mpImage: MPImage = BitmapImageBuilder(bitmap).build()
        faceLandmarker?.detectAsync(mpImage, timestampMs)
    }

    fun close() {
        faceLandmarker?.close()
        faceLandmarker = null
    }

    companion object {
        private const val TAG = "FaceLandmarkerHelper"

        // Index landmark MediaPipe Face Mesh (478 titik) untuk area mata.
        // Gunakan titik Iris/Pupil untuk akurasi posisi mata yang lebih tinggi.
        val LEFT_EYE_INDICES = intArrayOf(468)
        val RIGHT_EYE_INDICES = intArrayOf(473)
    }
}