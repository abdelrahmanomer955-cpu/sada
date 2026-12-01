package com.sada.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

data class RecState(
    val recording: Boolean = false,
    val elapsedMs: Long = 0L,
    val level: Float = 0f,
    val source: String = "",
    val inCall: Boolean = false
)

class RecorderService : Service() {
    companion object {
        val state = MutableStateFlow(RecState())
        val notice = MutableStateFlow<String?>(null)

        fun start(c: Context, call: Boolean = false) = ContextCompat.startForegroundService(
            c,
            Intent(c, RecorderService::class.java).setAction("start").putExtra("call", call)
        )

        fun stop(c: Context) {
            c.startService(Intent(c, RecorderService::class.java).setAction("stop"))
        }
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var job: Job? = null
    @Volatile private var recorder: CallAudioRecorder? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        when (i?.action) {
            "start" -> begin(i.getBooleanExtra("call", false))
            "stop" -> recorder?.running = false
        }
        return START_NOT_STICKY
    }

    private fun begin(call: Boolean) {
        Repo.init(this)
        Settings.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("rec", "تسجيل صدى", NotificationManager.IMPORTANCE_LOW)
        )
        val n = NotificationCompat.Builder(this, "rec")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(if (call) "صدى — تسجيل مكالمة" else "صدى — جارٍ التسجيل")
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this,
            1,
            n,
            if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        )
        if (job != null) return
        job = scope.launch {
            try {
                CallAudioRecorder(this@RecorderService, call).also { recorder = it }.record()
            } finally {
                job = null
                recorder = null
                state.value = RecState()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }
}
