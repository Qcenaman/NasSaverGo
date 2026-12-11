package com.qcenaman.nassavergo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.os.SystemClock
import android.provider.OpenableColumns
import com.qcenaman.nassavergo.core.Go
import com.qcenaman.nassavergo.ui.MainActivity
import java.io.IOException
import java.util.concurrent.Executors

/** Uploads shared files to a NasSaver folder one after another, with the progress in a notification. */
class UploadService : Service() {
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var notes: NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notes = getSystemService(NotificationManager::class.java)
        notes.createNotificationChannel(NotificationChannel(CHANNEL, "Uploads", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(WORKING, working("Uploading to NasSaver…", null, -1), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val dir = intent?.getStringExtra(EXTRA_DIR)
        val uris = intent?.clipData?.let { clip -> (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } }.orEmpty()
        io.execute {
            if (dir != null && uris.isNotEmpty()) {
                val msg = runCatching { send(dir, uris) }.getOrElse { "Upload failed: ${it.message}" }
                notes.notify(DONE + startId, finished(msg))
            }
            // Stops only when no newer upload has started meanwhile.
            if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun send(dir: String, uris: List<Uri>): String {
        val (client, base) = Account(this).reach()
        val failed = mutableListOf<String>()
        uris.forEachIndexed { i, uri ->
            val item = describe(uri)
            runCatching { one(client, base, dir, item, "${i + 1}/${uris.size}") }
                .onFailure { failed += "${item.name}: ${it.message}" }
        }
        val ok = uris.size - failed.size
        return when {
            failed.isEmpty() && ok == 1 -> "Uploaded to $dir"
            failed.isEmpty() -> "Uploaded $ok files to $dir"
            else -> "$ok of ${uris.size} uploaded to $dir. Failed: " + failed.joinToString("; ")
        }
    }

    /** A shared file: [size] is -1 when the sharing app doesn't say. */
    private class Item(val uri: Uri, val name: String, val size: Long)

    private fun one(client: Client, base: String, dir: String, item: Item, which: String) {
        val target = Go.join(dir, Go.freeName(Go.safeName(item.name)) { client.exists(base, Go.join(dir, it)) })
        var last = 0L
        val input = contentResolver.openInputStream(item.uri) ?: throw IOException("can't read it")
        input.use {
            client.upload(base, target, it) { sent ->
                val now = SystemClock.uptimeMillis()
                if (now - last >= NOTE_EVERY_MS) {
                    last = now
                    val pct = if (item.size > 0) (sent * 100 / item.size).toInt().coerceIn(0, 100) else -1
                    notes.notify(WORKING, working("Uploading $which to NasSaver", item.name, pct))
                }
            }
        }
    }

    private fun describe(uri: Uri): Item {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val s = c.getColumnIndex(OpenableColumns.SIZE)
                if (c.moveToFirst() && n >= 0 && !c.getString(n).isNullOrBlank()) {
                    return Item(uri, c.getString(n), if (s >= 0 && !c.isNull(s)) c.getLong(s) else -1L)
                }
            }
        }
        return Item(uri, uri.lastPathSegment?.substringAfterLast('/') ?: "file", -1L)
    }

    private fun working(title: String, text: String?, pct: Int): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, pct.coerceAtLeast(0), pct < 0)
            .setOngoing(true)
            .build()

    private fun finished(text: String): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("NasSaver Go")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            .build()

    companion object {
        const val EXTRA_DIR = "dir"
        private const val CHANNEL = "uploads"
        private const val WORKING = 1
        private const val DONE = 100
        private const val NOTE_EVERY_MS = 700L
    }
}
