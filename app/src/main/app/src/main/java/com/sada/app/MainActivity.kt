package com.sada.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it[Manifest.permission.RECORD_AUDIO] == true) RecorderService.start(this)
    }

    private fun toggleRecord() {
        if (RecorderService.state.value.recording) {
            RecorderService.stop(this)
            return
        }
        RecorderService.notice.value = null
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            RecorderService.start(this)
        } else {
            val p = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) p += Manifest.permission.POST_NOTIFICATIONS
            perms.launch(p.toTypedArray())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(this)
        Settings.init(this)
        setContent { SadaApp(onToggleRecord = ::toggleRecord) }
    }

    override fun onResume() {
        super.onResume()
        Env.tick.value++
    }

    override fun onDestroy() {
        Player.stop()
        super.onDestroy()
    }
}
