package ame.project.v2case.facetracking

import android.graphics.PointF

/**
 * Interpolasi linear supaya pergerakan titik mata tetap mulus di 60 FPS
 * walau hasil deteksi AI hanya update di ~5-10 FPS (tergantung TrackingMode).
 */
object LerpMath {
    fun lerp(start: Float, end: Float, fraction: Float): Float {
        return start + (end - start) * fraction
    }
}

/**
 * Smoother stateful untuk sepasang mata (kiri & kanan).
 * Panggil [setTarget] setiap kali ada hasil deteksi baru,
 * lalu panggil [step] tiap frame render (mis. dari Choreographer) untuk
 * mendapatkan posisi yang sudah di-lerp menuju target.
 */
class EyeLerpSmoother(private val smoothingFactor: Float = 0.2f) {

    private var currentLeft: PointF? = null
    private var currentRight: PointF? = null
    private var targetLeft: PointF? = null
    private var targetRight: PointF? = null

    fun setTarget(left: PointF, right: PointF) {
        targetLeft = left
        targetRight = right
        // Kalau ini update pertama, langsung snap ke target (hindari lerp dari 0,0)
        if (currentLeft == null) currentLeft = PointF(left.x, left.y)
        if (currentRight == null) currentRight = PointF(right.x, right.y)
    }

    /**
     * Dipanggil setiap frame render. Mengembalikan Pair(leftEye, rightEye)
     * yang sudah di-interpolasi menuju target terakhir.
     */
    fun step(): Pair<PointF, PointF>? {
        val tl = targetLeft ?: return null
        val tr = targetRight ?: return null
        val cl = currentLeft ?: PointF(tl.x, tl.y).also { currentLeft = it }
        val cr = currentRight ?: PointF(tr.x, tr.y).also { currentRight = it }

        cl.x = LerpMath.lerp(cl.x, tl.x, smoothingFactor)
        cl.y = LerpMath.lerp(cl.y, tl.y, smoothingFactor)
        cr.x = LerpMath.lerp(cr.x, tr.x, smoothingFactor)
        cr.y = LerpMath.lerp(cr.y, tr.y, smoothingFactor)

        return Pair(cl, cr)
    }

    fun reset() {
        currentLeft = null
        currentRight = null
        targetLeft = null
        targetRight = null
    }
}
