package com.sada.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.SharedPreferences
import android.net.Uri
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** type: CALL | MIC */
data class Rec(
    val id: String,
    val name: String,
    val path: String,
    val durationMs: Long,
    val createdAt: Long,
    val type: String,
    val silent: Boolean,
    val note: String = "",
    val audioSourceUsed: String = ""
)

object Repo {
    private val _items = MutableStateFlow<List<Rec>>(emptyList())
    val items: StateFlow<List<Rec>> = _items
    private lateinit var index: File
    lateinit var dir: File

    @Synchronized
    fun init(ctx: Context) {
        if (::index.isInitialized) return
        dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "recordings").apply { mkdirs() }
        index = File(ctx.filesDir, "index.json")
        if (index.exists()) runCatching {
            val a = JSONArray(index.readText())
            _items.value = (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Rec(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    path = o.getString("path"),
                    durationMs = o.getLong("d"),
                    createdAt = o.getLong("t"),
                    type = o.getString("type"),
                    silent = o.getBoolean("s"),
                    note = o.optString("note", ""),
                    audioSourceUsed = o.optString("src", "")
                )
            }.sortedByDescending { it.createdAt }
        }
    }

    @Synchronized
    private fun save(list: List<Rec>) {
        val sorted = list.sortedByDescending { it.createdAt }
        _items.value = sorted
        val a = JSONArray()
        sorted.forEach {
            a.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("path", it.path)
                    .put("d", it.durationMs)
                    .put("t", it.createdAt)
                    .put("type", it.type)
                    .put("s", it.silent)
                    .put("note", it.note)
                    .put("src", it.audioSourceUsed)
            )
        }
        index.writeText(a.toString())
    }

    fun addAll(r: List<Rec>) = save(_items.value + r)
    fun update(r: Rec) = save(_items.value.map { if (it.id == r.id) r else it })
    fun delete(r: Rec) { File(r.path).delete(); save(_items.value.filter { it.id != r.id }) }
    fun clear() { _items.value.forEach { File(it.path).delete() }; save(emptyList()) }
}

object Settings {
    private lateinit var p: SharedPreferences
    fun init(c: Context) { if (!::p.isInitialized) p = c.applicationContext.getSharedPreferences("sada", 0) }

    /** AUTO (يبدأ بـ VOICE_RECOGNITION ثم يجرّب بقية المصادر) | VOICE_RECOGNITION | VOICE_COMMUNICATION | MIC | UNPROCESSED */
    var source: String
        get() = p.getString("source", "AUTO")!!
        set(v) { p.edit().putString("source", v).apply() }

    var autoFallback: Boolean
        get() = p.getBoolean("fallback", true)
        set(v) { p.edit().putBoolean("fallback", v).apply() }

    var autoRecordCalls: Boolean
        get() = p.getBoolean("autocall", true)
        set(v) { p.edit().putBoolean("autocall", v).apply() }

    var sampleRate: Int
        get() = p.getInt("sr", 44100)
        set(v) { p.edit().putInt("sr", v).apply() }

    /** عتبة RMS (0..1) لاكتشاف التسجيلات الصامتة أو شديدة الانخفاض */
    const val SILENT_RMS = 0.0012
}

object Env {
    val tick = MutableStateFlow(0)

    fun hasPerm(c: Context, p: String) =
        ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

    fun a11yEnabled(c: Context): Boolean {
        val s = android.provider.Settings.Secure.getString(
            c.contentResolver,
            android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val me = ComponentName(c, CallAccessibilityService::class.java)
        return s.split(':').any {
            ComponentName.unflattenFromString(it)?.let { cn -> cn == me } ?: false
        }
    }

    fun batteryIgnored(c: Context) =
        c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

    fun openAccessibility(c: Context) = c.startActivity(
        Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )

    fun requestBattery(c: Context) = runCatching {
        c.startActivity(
            Intent(
                android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${c.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure { openAppInfo(c) }

    fun openAppInfo(c: Context) = c.startActivity(
        Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${c.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}
