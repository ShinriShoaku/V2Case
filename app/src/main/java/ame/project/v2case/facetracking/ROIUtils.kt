package ame.project.v2case.facetracking

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF

/**
 * Kumpulan fungsi untuk mengecilkan beban kerja model AI:
 * - downscale sebelum Full Detection
 * - crop ke ROI (area wajah/mata) untuk tracking ringan
 */
object ROIUtils {

    /**
     * Downscale bitmap ke ukuran kecil (mis. 320x240) sebelum masuk ke model.
     * Model tidak butuh resolusi tinggi untuk menemukan wajah.
     */
    fun downscale(bitmap: Bitmap, targetWidth: Int = 320, targetHeight: Int = 240): Bitmap {
        if (bitmap.width <= targetWidth && bitmap.height <= targetHeight) return bitmap
        return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
    }

    /**
     * Crop bitmap ke sebuah Rect (ROI), dengan clamping supaya tidak keluar batas gambar.
     */
    fun cropToRoi(bitmap: Bitmap, roi: Rect): Bitmap {
        val safeRect = Rect(
            roi.left.coerceIn(0, bitmap.width - 1),
            roi.top.coerceIn(0, bitmap.height - 1),
            roi.right.coerceIn(1, bitmap.width),
            roi.bottom.coerceIn(1, bitmap.height)
        )
        val width = (safeRect.right - safeRect.left).coerceAtLeast(1)
        val height = (safeRect.bottom - safeRect.top).coerceAtLeast(1)
        return Bitmap.createBitmap(bitmap, safeRect.left, safeRect.top, width, height)
    }

    /**
     * Bangun Rect ROI di sekitar bounding box wajah (dalam koordinat pixel),
     * ditambah padding (%) supaya wajah tidak "keluar frame" saat user bergerak dikit.
     * Perbaikan: padding ditambah (0.5f) agar saat wajah dekat, area sekitar mata tetap ter-crop lengkap.
     */
    fun buildRoiFromFace(
        faceBoxNormalized: RectF,
        imageWidth: Int,
        imageHeight: Int,
        paddingRatio: Float = 0.7f
    ): Rect {
        val left = faceBoxNormalized.left * imageWidth
        val top = faceBoxNormalized.top * imageHeight
        val right = faceBoxNormalized.right * imageWidth
        val bottom = faceBoxNormalized.bottom * imageHeight

        val w = right - left
        val h = bottom - top
        
        // Gunakan padding yang lebih besar secara vertikal karena area mata
        // butuh konteks dahi/alis agar MediaPipe akurat.
        val padX = w * paddingRatio
        val padY = h * (paddingRatio + 0.2f)

        return Rect(
            (left - padX).toInt().coerceIn(0, imageWidth - 1),
            (top - padY).toInt().coerceIn(0, imageHeight - 1),
            (right + padX).toInt().coerceIn(1, imageWidth),
            (bottom + padY).toInt().coerceIn(1, imageHeight)
        )
    }

    /**
     * Konversi koordinat hasil deteksi ROI (crop) kembali ke koordinat normalized
     * terhadap frame ASLI, supaya UI overlay tetap konsisten walau kita
     * mendeteksi dari gambar yang sudah di-crop.
     */
    fun remapRoiPointToFullImage(
        pointInRoiNormalized: android.graphics.PointF,
        roi: Rect,
        fullImageWidth: Int,
        fullImageHeight: Int
    ): android.graphics.PointF {
        val absoluteX = roi.left + pointInRoiNormalized.x * (roi.right - roi.left)
        val absoluteY = roi.top + pointInRoiNormalized.y * (roi.bottom - roi.top)
        return android.graphics.PointF(
            absoluteX / fullImageWidth,
            absoluteY / fullImageHeight
        )
    }

    /**
     * Rotasi bitmap sesuai rotationDegrees dari ImageProxy (kamera CameraX).
     */
    fun rotateBitmap(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
