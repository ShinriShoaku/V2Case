package ame.project.v2case.opencv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfRect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.objdetect.CascadeClassifier
import java.io.File
import java.io.FileOutputStream

/**
 * Gatekeeper CEPAT & RINGAN sebelum frame masuk ke MediaPipe.
 *
 * MediaPipe FaceLandmarker itu berat (walau sudah di-skip-frame + ROI crop).
 * OpenCV Haar Cascade jauh lebih murah (~5-15ms di CPU, resolusi kecil
 * 160x120) dan cukup akurat cuma buat jawab pertanyaan sederhana:
 * "apakah ada wajah di frame ini, dan kira-kira di mana?"
 *
 * Dipakai sebagai FILTER, bukan pengganti MediaPipe:
 *  - Kalau OpenCV bilang TIDAK ADA wajah -> percaya, skip MediaPipe sepenuhnya
 *    untuk frame itu (hemat CPU/GPU, dan mencegah MediaPipe "nembak acak"
 *    pada frame kosong/blur yang biasanya bikin hasil flicker).
 *  - Kalau OpenCV bilang ADA wajah -> bounding box-nya dipakai untuk:
 *      a) seed ROI awal (cold start) -> lebih cepat dari nunggu Full
 *         Detection MediaPipe yang pakai resolusi lebih besar.
 *      b) sanity-check ROI lama dari MediaPipe -> kalau meleset jauh
 *         (wajah pindah cepat), paksa Full Detection ulang.
 *
 * Cascade file HARUS ditaruh di app/src/main/assets/haarcascade_frontalface_default.xml
 * (unduh dari repo resmi OpenCV, lihat catatan di bawah).
 */
class OpenCvFaceGate(context: Context) {

    private val appContext = context.applicationContext
    private var cascadeClassifier: CascadeClassifier? = null

    // Resolusi kerja Haar cascade: Sedikit lebih besar untuk akurasi lebih baik
    private val workWidth = 240

    @Volatile
    var isReady: Boolean = false
        private set

    init {
        isReady = try {
            if (!OpenCVLoader.initLocal()) {
                Log.e(TAG, "OpenCVLoader.initLocal() gagal")
                false
            } else {
                cascadeClassifier = loadCascadeFromAssets()
                cascadeClassifier != null
            }
        } catch (e: Throwable) {
            // Kalau dependency OpenCV belum ditambahkan / native lib gagal load,
            // jangan crash seluruh app -> engine akan otomatis fallback jalan
            // TANPA gate (lihat FaceTrackingEngine).
            Log.e(TAG, "OpenCV tidak tersedia, gate dinonaktifkan", e)
            false
        }
    }

    private fun loadCascadeFromAssets(): CascadeClassifier? {
        return try {
            val cascadeDir = File(appContext.cacheDir, "cascade")
            cascadeDir.mkdirs()
            val cascadeFile = File(cascadeDir, CASCADE_ASSET_NAME)

            if (!cascadeFile.exists()) {
                appContext.assets.open(CASCADE_ASSET_NAME).use { input ->
                    FileOutputStream(cascadeFile).use { output -> input.copyTo(output) }
                }
            }

            val classifier = CascadeClassifier(cascadeFile.absolutePath)
            if (classifier.empty()) {
                Log.e(TAG, "Cascade file kosong/corrupt: ${cascadeFile.absolutePath}")
                null
            } else {
                classifier
            }
        } catch (e: Exception) {
            Log.e(TAG, "Gagal load cascade dari assets/$CASCADE_ASSET_NAME", e)
            null
        }
    }

    /**
     * Cek cepat apakah ada wajah di [bitmap].
     * Return Rect dalam koordinat PIXEL relatif bitmap ASLI (sudah di-remap
     * dari resolusi kerja kecil), atau null kalau tidak ada wajah yang
     * cukup yakin terdeteksi (atau gate belum siap).
     */
    fun detectFaceRect(bitmap: Bitmap): Rect? {
        val classifier = cascadeClassifier ?: return null
        if ((bitmap.width <= 0) || (bitmap.height <= 0)) return null

        val srcMat = Mat()
        val gray = Mat()
        val small = Mat()
        val facesMat = MatOfRect()

        try {
            Utils.bitmapToMat(bitmap, srcMat)
            Imgproc.cvtColor(srcMat, gray, Imgproc.COLOR_RGBA2GRAY)

            val scale = workWidth.toFloat() / bitmap.width
            val targetHeight = (bitmap.height * scale).toInt()
            
            Imgproc.resize(gray, small, Size(workWidth.toDouble(), targetHeight.toDouble()))
            Imgproc.equalizeHist(small, small)

            classifier.detectMultiScale(
                small,
                facesMat,
                1.1,                 // scaleFactor: lebih kecil -> lebih teliti
                2,                   // minNeighbors: lebih rendah -> lebih sensitif
                0,
                Size(30.0, 30.0),    // minSize
                Size(),              // maxSize: tidak dibatasi
            )

            val results = facesMat.toArray()
            if (results.isEmpty()) return null

            // Ambil wajah terbesar (paling dominan/dekat) kalau ada lebih dari satu.
            val biggest = results.maxByOrNull { it.width * it.height } ?: return null

            val scaleX = workWidth.toFloat() / bitmap.width
            val scaleY = targetHeight.toFloat() / bitmap.height

            return Rect(
                (biggest.x / scaleX).toInt(),
                (biggest.y / scaleY).toInt(),
                ((biggest.x + biggest.width) / scaleX).toInt(),
                ((biggest.y + biggest.height) / scaleY).toInt()
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error saat detectFaceRect", e)
            return null
        } finally {
            srcMat.release()
            gray.release()
            small.release()
            facesMat.release()
        }
    }

    companion object {
        private const val TAG = "OpenCvFaceGate"
        private const val CASCADE_ASSET_NAME = "haarcascade_frontalface_default.xml"
    }
}
