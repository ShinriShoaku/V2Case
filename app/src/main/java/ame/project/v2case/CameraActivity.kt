package ame.project.v2case

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import ame.project.v2case.facetracking.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class CameraActivity : AppCompatActivity(), FaceTrackingListener {

    private lateinit var previewView: PreviewView
    private lateinit var faceOverlayView: FaceOverlayView
    private lateinit var textThermalStatus: TextView
    
    private var cameraExecutor: ExecutorService? = null
    private var trackingEngine: FaceTrackingEngine? = null
    private var thermalManager: ThermalManager? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_camera)

        previewView = findViewById(R.id.preview_view)
        faceOverlayView = findViewById(R.id.face_overlay_view)
        textThermalStatus = findViewById(R.id.text_thermal_status)

        if (allPermissionsGranted()) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(
                this, REQUIRED_PERMISSIONS, REQUEST_CODE_PERMISSIONS
            )
        }

        cameraExecutor = Executors.newSingleThreadExecutor()
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            val cameraProvider: ProcessCameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder()
                .build()
                .also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

            // Inisialisasi Engine
            val savedModeValue = Settings.getSavedTrackingModeValue(this)
            val initialMode = TrackingMode.fromSliderValue(savedModeValue)
            trackingEngine = FaceTrackingEngine(this, initialMode, this)
            
            // Baca preferensi Face Shape
            trackingEngine?.setOptionalFeaturesEnabled(Settings.isShowFaceShapeEnabled(this))
            
            // Inisialisasi Thermal Manager
            thermalManager = ThermalManager(this) { action ->
                when (action) {
                    is ThermalManager.ThermalAction.DowngradeMode -> {
                        val newMode = trackingEngine?.trackingMode?.downgrade()
                        newMode?.let { trackingEngine?.setTrackingMode(it) }
                    }
                    is ThermalManager.ThermalAction.UpgradeMode -> {
                        val newMode = trackingEngine?.trackingMode?.upgrade()
                        newMode?.let { trackingEngine?.setTrackingMode(it) }
                    }
                    is ThermalManager.ThermalAction.ReduceDetectionResolution -> {
                        trackingEngine?.setDetectionResolution(action.newWidth, action.newHeight)
                    }
                    is ThermalManager.ThermalAction.DisableOptionalFeatures -> {
                        trackingEngine?.setOptionalFeaturesEnabled(false)
                    }
                    is ThermalManager.ThermalAction.RestoreOptionalFeatures -> {
                        trackingEngine?.setOptionalFeaturesEnabled(true)
                    }
                }
                runOnUiThread { updateThermalUI() }
            }
            
            if (Settings.isAutoThermalEnabled(this)) {
                thermalManager?.start()
            }

            val imageAnalyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor!!, CameraFrameAnalyzer(trackingEngine!!))
                }

            val cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this, cameraSelector, preview, imageAnalyzer
                )
            } catch (exc: Exception) {
                Log.e(TAG, "Use case binding failed", exc)
            }

        }, ContextCompat.getMainExecutor(this))
    }

    override fun onEyeLandmarksDetected(landmarks: EyeLandmarks) {
        runOnUiThread {
            faceOverlayView.updateEyeTargets(landmarks)
            updateThermalUI()
        }
    }

    override fun onNoFaceDetected() {
        runOnUiThread {
            faceOverlayView.clear()
            updateThermalUI()
        }
    }

    override fun onError(message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateThermalUI() {
        val status = "Active" // ThermalManager doesn't expose status easily here, just indicate it's running
        textThermalStatus.text = "Tracking: ${trackingEngine?.trackingMode?.label}"
    }

    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            if (allPermissionsGranted()) {
                startCamera()
            } else {
                Toast.makeText(this, "Permissions not granted by the user.", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor?.shutdown()
        thermalManager?.stop()
        trackingEngine?.release()
    }

    companion object {
        private const val TAG = "CameraActivity"
        private const val REQUEST_CODE_PERMISSIONS = 10
        private val REQUIRED_PERMISSIONS = arrayOf(Manifest.permission.CAMERA)
    }
}
