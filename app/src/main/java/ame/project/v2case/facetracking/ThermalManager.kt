package ame.project.v2case.facetracking

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log

/**
 * Memantau ThermalStatus perangkat (API 29+). Ketika status mencapai
 * SEVERE/CRITICAL, n:2live otomatis menurunkan beban kerja:
 *  1. Turunkan resolusi deteksi (lewat ROIUtils.downscale target lebih kecil)
 *  2. Turunkan TrackingMode (skip-frame lebih besar)
 *  3. Matikan fitur opsional (mulut/alis), fokus ke mata saja
 *
 * Di API < 29, listener thermal tidak tersedia -> class ini no-op (aman dipanggil).
 */
class ThermalManager(
    private val context: Context,
    private val onThermalAction: (ThermalAction) -> Unit
) {

    sealed class ThermalAction {
        data class DowngradeMode(val reason: String) : ThermalAction()
        data class UpgradeMode(val reason: String) : ThermalAction()
        data class ReduceDetectionResolution(val newWidth: Int, val newHeight: Int) : ThermalAction()
        object DisableOptionalFeatures : ThermalAction()
        object RestoreOptionalFeatures : ThermalAction()
    }

    private var powerManager: PowerManager? = null
    private var listener: PowerManager.OnThermalStatusChangedListener? = null
    private var lastStatus: Int = PowerManager.THERMAL_STATUS_NONE

    fun start() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Log.w(TAG, "ThermalStatus API butuh Android 10+ (API 29). Skip monitoring.")
            return
        }
        powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val l = PowerManager.OnThermalStatusChangedListener { status -> handleStatusChange(status) }
        listener = l
        powerManager?.addThermalStatusListener(l)
        // cek status awal
        powerManager?.currentThermalStatus?.let { handleStatusChange(it) }
    }

    fun stop() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        listener?.let { powerManager?.removeThermalStatusListener(it) }
        listener = null
    }

    private fun handleStatusChange(status: Int) {
        if (status == lastStatus) return
        val wasThrottled = lastStatus >= PowerManager.THERMAL_STATUS_SEVERE
        val isThrottled = status >= PowerManager.THERMAL_STATUS_SEVERE
        lastStatus = status

        Log.i(TAG, "Thermal status berubah -> $status")

        when {
            isThrottled && !wasThrottled -> {
                // Baru masuk kondisi panas: turunkan semuanya
                onThermalAction(ThermalAction.DowngradeMode("thermal=$status"))
                onThermalAction(ThermalAction.ReduceDetectionResolution(160, 120))
                onThermalAction(ThermalAction.DisableOptionalFeatures)
            }
            !isThrottled && wasThrottled -> {
                // Sudah dingin lagi: pulihkan bertahap
                onThermalAction(ThermalAction.UpgradeMode("thermal=$status"))
                onThermalAction(ThermalAction.ReduceDetectionResolution(320, 240))
                onThermalAction(ThermalAction.RestoreOptionalFeatures)
            }
            status == PowerManager.THERMAL_STATUS_CRITICAL -> {
                // Tetap panas & makin parah: turunkan lagi
                onThermalAction(ThermalAction.DowngradeMode("thermal=CRITICAL"))
            }
        }
    }

    companion object {
        private const val TAG = "ThermalManager"
    }
}
