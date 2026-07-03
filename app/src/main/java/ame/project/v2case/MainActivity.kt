package ame.project.v2case

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import ame.project.v2case.facetracking.Settings

class MainActivity : AppCompatActivity() {

    private lateinit var spinnerPlatform: Spinner
    private lateinit var etServerUrl: EditText
    private lateinit var etStreamKey: EditText
    private lateinit var tvFullUrlPreview: TextView
    private lateinit var tvStatus: TextView
    private lateinit var projectionManager: MediaProjectionManager

    private lateinit var serverPresets: Array<String>

    // Launcher untuk dialog izin "Start recording or casting?"
    private val screenCaptureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK && result.data != null) {
                startStreamService(result.resultCode, result.data!!)
            } else {
                Toast.makeText(this, "Izin screen capture ditolak", Toast.LENGTH_SHORT).show()
            }
        }

    // Launcher untuk minta izin RECORD_AUDIO (dan POST_NOTIFICATIONS di Android 13+)
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted.values.all { it }) {
                requestScreenCapture()
            } else {
                Toast.makeText(this, "Semua izin dibutuhkan untuk live streaming", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        spinnerPlatform = findViewById(R.id.spinnerPlatform)
        etServerUrl = findViewById(R.id.etServerUrl)
        etStreamKey = findViewById(R.id.etStreamKey)
        tvFullUrlPreview = findViewById(R.id.tvFullUrlPreview)
        tvStatus = findViewById(R.id.tvStatus)
        projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        serverPresets = resources.getStringArray(R.array.platform_server_urls)

        spinnerPlatform.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val preset = serverPresets.getOrElse(position) { "" }
                etServerUrl.setText(preset)
                updateUrlPreview()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { updateUrlPreview() }
        }
        etServerUrl.addTextChangedListener(watcher)
        etStreamKey.addTextChangedListener(watcher)

        findViewById<Button>(R.id.btnStart).setOnClickListener {
            val url = buildFullUrl()
            if (url.isEmpty()) {
                Toast.makeText(this, "Isi Server URL dan Stream Key dulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            checkPermissionsThenStart()
        }

        findViewById<Button>(R.id.btnStop).setOnClickListener {
            stopService(Intent(this, StreamService::class.java))
            tvStatus.text = "Status: stopped"
        }

        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, Settings::class.java))
        }

        findViewById<Button>(R.id.btnCamera).setOnClickListener {
            startActivity(Intent(this, CameraActivity::class.java))
        }
    }

    /** Gabungkan Server URL + Stream Key jadi satu URL RTMP penuh. */
    private fun buildFullUrl(): String {
        val server = etServerUrl.text.toString().trim()
        val key = etStreamKey.text.toString().trim()
        if (server.isEmpty()) return ""
        // Kalau server URL sudah lengkap (mengandung stream key sendiri, biasa dipakai
        // untuk TikTok yang kasih satu URL utuh), dan key kosong, pakai server apa adanya.
        if (key.isEmpty()) return server
        return if (server.endsWith("/")) server + key else "$server/$key"
    }

    private fun updateUrlPreview() {
        val url = buildFullUrl()
        tvFullUrlPreview.text = if (url.isEmpty()) "-" else maskKeyForDisplay(url)
    }

    /** Sembunyikan sebagian stream key di preview supaya gak ke-share gak sengaja (screenshot dsb). */
    private fun maskKeyForDisplay(url: String): String {
        val key = etStreamKey.text.toString().trim()
        if (key.length <= 4) return url
        val visible = key.take(4)
        return url.replace(key, "$visible****")
    }

    private fun checkPermissionsThenStart() {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            requestScreenCapture()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun requestScreenCapture() {
        screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    private fun startStreamService(resultCode: Int, data: Intent) {
        val url = buildFullUrl()
        val intent = Intent(this, StreamService::class.java).apply {
            action = StreamService.ACTION_START
            putExtra(StreamService.EXTRA_RESULT_CODE, resultCode)
            putExtra(StreamService.EXTRA_DATA, data)
            putExtra(StreamService.EXTRA_RTMP_URL, url)
        }
        ContextCompat.startForegroundService(this, intent)
        tvStatus.text = "Status: live streaming..."
    }
}
