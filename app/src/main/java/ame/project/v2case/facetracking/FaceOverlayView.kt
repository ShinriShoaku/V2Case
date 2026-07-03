package ame.project.v2case.facetracking

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View

/**
 * View transparan yang digambar DI ATAS PreviewView kamera.
 * Menerima target posisi mata (hasil deteksi, bisa update lambat di 5-10fps)
 * lalu me-render pergerakannya secara halus di 60fps memakai LERP,
 * supaya tidak terlihat "patah-patah" walau deteksi AI jarang.
 */
class FaceOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr), Choreographer.FrameCallback {

    private val smoother = EyeLerpSmoother(smoothingFactor = 0.25f)

    private var isRunning = false

    private val eyePaint = Paint().apply {
        color = Color.GREEN
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val boxPaint = Paint().apply {
        color = Color.YELLOW
        style = Paint.Style.STROKE
        strokeWidth = 5f
        isAntiAlias = true
    }

    private val shapePaint = Paint().apply {
        color = Color.CYAN
        style = Paint.Style.STROKE
        strokeWidth = 2f
        isAntiAlias = true
        alpha = 150
    }

    private var faceBox: android.graphics.RectF? = null
    private var faceShape: List<android.graphics.PointF>? = null

    /** Dipanggil dari listener FaceTrackingEngine tiap ada hasil deteksi baru. */
    fun updateEyeTargets(landmarks: EyeLandmarks) {
        // MediaPipe koordinat normalized (0..1)
        // Kita simpan saja, smoothing akan memprosesnya di step()
        smoother.setTarget(landmarks.leftEye, landmarks.rightEye)
        faceBox = landmarks.faceBoundingBox
        faceShape = landmarks.faceShape
        startRenderLoopIfNeeded()
    }

    fun clear() {
        smoother.reset()
        faceBox = null
        faceShape = null
        invalidate()
    }

    private fun startRenderLoopIfNeeded() {
        if (!isRunning) {
            isRunning = true
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        invalidate()
        if (isRunning) {
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        isRunning = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val (left, right) = smoother.step() ?: return

        val w = width.toFloat()
        val h = height.toFloat()

        // Perbaikan Penting: Kamera depan di Android sering "Mirrored".
        // Jika kotak tracking mengikuti wajah tapi terbalik kiri-kanan,
        // kita perlu membalik sumbu X: x_draw = (1.0 - x_detected) * width.
        // Karena ini kamera depan (front cam), kita coba mirror X secara default.
        val drawLeftX = (1f - left.x) * w
        val drawLeftY = left.y * h
        val drawRightX = (1f - right.x) * w
        val drawRightY = right.y * h

        val eyeRadius = (w * 0.02f).coerceAtLeast(12f)

        // Gambar mata (titik hijau)
        canvas.drawCircle(drawLeftX, drawLeftY, eyeRadius, eyePaint)
        canvas.drawCircle(drawRightX, drawRightY, eyeRadius, eyePaint)

        // Gambar bounding box wajah (kotak kuning)
        faceBox?.let { box ->
            canvas.drawRect(
                (1f - box.right) * w, // Mirror left dan right
                box.top * h,
                (1f - box.left) * w,
                box.bottom * h,
                boxPaint
            )
        }

        // Gambar Face Shape (titik-titik cyan)
        faceShape?.let { shape ->
            for (point in shape) {
                canvas.drawPoint((1f - point.x) * w, point.y * h, shapePaint)
            }
        }
    }
}
