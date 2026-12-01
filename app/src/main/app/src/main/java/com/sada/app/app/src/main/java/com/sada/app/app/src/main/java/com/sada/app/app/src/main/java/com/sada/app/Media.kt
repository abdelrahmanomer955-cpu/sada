package com.sada.app

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.util.UUID

object Player {
    private var mp: MediaPlayer? = null
    val playing = MutableStateFlow<String?>(null)

    fun toggle(r: Rec) {
        if (playing.value == r.id) {
            stop()
            return
        }
        stop()
        runCatching {
            mp = MediaPlayer().apply {
                setDataSource(r.path)
                prepare()
                setOnCompletionListener { stop() }
                start()
            }
            playing.value = r.id
        }.onFailure { stop() }
    }

    fun stop() {
        runCatching { mp?.release() }
        mp = null
        playing.value = null
    }
}

object Importer {
    val progress = MutableStateFlow<Pair<Int, Int>?>(null)

    suspend fun import(ctx: Context, uris: List<Uri>) = withContext(Dispatchers.IO) {
        var done = 0
        progress.value = 0 to uris.size
        uris.chunked(10).forEach { chunk ->
            val out = mutableListOf<Rec>()
            chunk.forEach { u ->
                runCatching {
                    var name = "تسجيل"
                    var modified = System.currentTimeMillis()
                    ctx.contentResolver.query(u, null, null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }
                                ?.let { idx -> if (!c.isNull(idx)) name = c.getString(idx) }
                            c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED).takeIf { it >= 0 }
                                ?.let { idx -> if (!c.isNull(idx)) modified = c.getLong(idx) }
                        }
                    }
                    val ext = name.substringAfterLast('.', "m4a")
                    val f = File(Repo.dir, "imp_${UUID.randomUUID()}.$ext")
                    ctx.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                    val mmr = MediaMetadataRetriever()
                    val dur = try {
                        mmr.setDataSource(f.path)
                        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    } catch (_: Exception) {
                        0L
                    } finally {
                        mmr.release()
                    }
                    val base = name.substringBeforeLast('.')
                    val isCall = base.contains("call", true) || base.contains("مكالمة")
                    out += Rec(
                        id = UUID.randomUUID().toString(),
                        name = base,
                        path = f.path,
                        durationMs = dur,
                        createdAt = modified,
                        type = if (isCall) "CALL" else "MIC",
                        silent = false
                    )
                }
                done++
                progress.value = done to uris.size
            }
            Repo.addAll(out)
            yield()
        }
        progress.value = null
    }
}
