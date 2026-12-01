package com.sada.app

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi
import kotlinx.coroutines.*

/**
 * خدمة إمكانية الوصول لتتبع حالة المكالمة وبدء/إيقاف تسجيل صدى بسلاسة.
 */
class CallAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var tm: TelephonyManager? = null
    private var registered = false
    private var callStarted = false
    private var direct: CallAudioRecorder? = null

    @Suppress("DEPRECATION")
    private val legacy = object : PhoneStateListener() {
        override fun onCallStateChanged(state: Int, phoneNumber: String?) = handle(state)
    }
    private var modern: Any? = null

    @RequiresApi(31)
    private inner class Cb : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) = handle(state)
    }

    override fun onServiceConnected() {
        Settings.init(this)
        Repo.init(this)
        tm = getSystemService(TelephonyManager::class.java)
        ensureRegistered()
        Env.tick.value++
    }

    @Suppress("DEPRECATION")
    private fun ensureRegistered() {
        if (registered || !Env.hasPerm(this, Manifest.permission.READ_PHONE_STATE)) return
        val t = tm ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val cb = Cb()
                modern = cb
                t.registerTelephonyCallback(mainExecutor, cb)
            } else {
                t.listen(legacy, PhoneStateListener.LISTEN_CALL_STATE)
            }
            registered = true
        } catch (_: Exception) {
            // سيُعاد المحاولة لاحقاً
        }
    }

    private fun handle(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (Settings.autoRecordCalls && !callStarted && !RecorderService.state.value.recording) {
                    callStarted = true
                    RecorderService.notice.value = null
                    scope.launch {
                        delay(800)
                        startRecording()
                    }
                }
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                if (callStarted) {
                    callStarted = false
                    direct?.running = false
                    RecorderService.stop(this)
                }
            }
        }
    }

    private fun startRecording() {
        if (!Env.hasPerm(this, Manifest.permission.RECORD_AUDIO)) {
            callStarted = false
            return
        }
        try {
            RecorderService.start(this, call = true)
        } catch (_: Exception) {
            val r = CallAudioRecorder(this, true)
            direct = r
            scope.launch(Dispatchers.IO) {
                try {
                    r.record()
                } finally {
                    direct = null
                    RecorderService.state.value = RecState()
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        ensureRegistered()
    }

    override fun onInterrupt() {}

    @Suppress("DEPRECATION")
    override fun onDestroy() {
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                (modern as? TelephonyCallback)?.let { tm?.unregisterTelephonyCallback(it) }
            } else {
                tm?.listen(legacy, PhoneStateListener.LISTEN_NONE)
            }
        }
        direct?.running = false
        scope.cancel()
        Env.tick.value++
        super.onDestroy()
    }
}
