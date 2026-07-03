package ame.project.v2case;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.pedro.common.ConnectChecker;
import com.pedro.encoder.input.sources.audio.MixAudioSource;
import com.pedro.encoder.input.sources.audio.MicrophoneSource;
import com.pedro.encoder.input.sources.video.ScreenSource;
import com.pedro.library.rtmp.RtmpStream;


/**
 * Foreground Service yang memegang instance RtmpStream (dari library RootEncoder,
 * dulu bernama rtmp-rtsp-stream-client-java).
 *
 * Alur:
 *  1. Ambil izin MediaProjection dari MainActivity (resultCode + data Intent).
 *  2. Siapkan encoder video (H.264 hardware) + audio (AAC hardware).
 *  3. Pasang ScreenSource sebagai sumber video (merekam layar) dan MicrophoneSource
 *     sebagai sumber audio.
 *  4. startStream(rtmpUrl) -> library melakukan RTMP handshake dan mulai push data.
 *
 * Catatan: nama/parameter method di library ini bisa berubah antar versi.
 * Kalau ada method yang tidak ditemukan saat build, cek contoh resmi di:
 * https://github.com/pedroSG94/RootEncoder/tree/master/app/src/main/java/com/pedro/streamer/screen
 */
public class StreamService extends Service implements ConnectChecker {

    public static final String ACTION_START = "com.example.tiktoklive.START";
    public static final String ACTION_STOP = "com.example.tiktoklive.STOP";
    public static final String EXTRA_RESULT_CODE = "resultCode";
    public static final String EXTRA_DATA = "data";
    public static final String EXTRA_RTMP_URL = "rtmpUrl";

    private static final String CHANNEL_ID = "tiktok_live_channel";
    private static final int NOTIFICATION_ID = 1;

    private RtmpStream rtmpStream;

    @Override
    public void onCreate() {
        super.onCreate();
        rtmpStream = new RtmpStream(this, this);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            return START_NOT_STICKY;
        }

        if (ACTION_START.equals(intent.getAction())) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                }
                startForeground(NOTIFICATION_ID, buildNotification(), type);
            } else {
                startForeground(NOTIFICATION_ID, buildNotification());
            }

            int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1);
            Intent data = intent.getParcelableExtra(EXTRA_DATA);
            String rtmpUrl = intent.getStringExtra(EXTRA_RTMP_URL);

            startStreaming(resultCode, data, rtmpUrl);
        } else if (ACTION_STOP.equals(intent.getAction())) {
            stopStreaming();
        }
        return START_STICKY;
    }

    private void startStreaming(int resultCode, Intent data, String rtmpUrl) {
        if (rtmpStream.isStreaming() || data == null || rtmpUrl == null || rtmpUrl.isEmpty()) {
            return;
        }

        // 720x1280 (portrait), 30fps, video bitrate 2.5 Mbps, audio 128 kbps/44.1kHz stereo
        boolean videoOk = rtmpStream.prepareVideo(720, 1280, 2500 * 1024, 30, 0);
        boolean audioOk = rtmpStream.prepareAudio(44100, true, 128 * 1024);

        if (!videoOk || !audioOk) {
            stopStreaming();
            return;
        }

        // Layar sebagai sumber video
        MediaProjectionManager manager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        MediaProjection mediaProjection = manager.getMediaProjection(resultCode, data);
        if (mediaProjection == null) {
            stopStreaming();
            return;
        }
        rtmpStream.changeVideoSource(new ScreenSource(this, mediaProjection));

        // Perbaikan: Gunakan MixAudioSource untuk menggabungkan Mic + Internal Audio (Android 10+)
        // atau MicrophoneSource saja jika di bawah Android 10.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            rtmpStream.changeAudioSource(new MixAudioSource(mediaProjection, null, MediaRecorder.AudioSource.MIC));
        } else {
            rtmpStream.changeAudioSource(new MicrophoneSource());
        }

        rtmpStream.startStream(rtmpUrl);
    }

    private void stopStreaming() {
        if (rtmpStream != null && rtmpStream.isStreaming()) {
            rtmpStream.stopStream();
        }
        stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stopStreaming();
        super.onDestroy();
    }

    private Notification buildNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "TikTok Live", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Live streaming aktif")
                .setContentText("Sedang mengirim layar ke server RTMP...")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true)
                .build();
    }

    // ==== ConnectChecker callbacks (status koneksi RTMP) ====
    @Override
    public void onConnectionStarted(String url) {
    }

    @Override
    public void onConnectionSuccess() {
    }

    @Override
    public void onConnectionFailed(String reason) {
        // Versi simple: langsung stop kalau gagal konek.
        // Untuk produksi, ini tempat yang pas untuk retry logic.
        stopStreaming();
    }

    @Override
    public void onNewBitrate(long bitrate) {
    }

    @Override
    public void onDisconnect() {
    }

    @Override
    public void onAuthError() {
    }

    @Override
    public void onAuthSuccess() {
    }
}
