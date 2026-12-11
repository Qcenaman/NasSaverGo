package com.qcenaman.nassavergo.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.qcenaman.nassavergo.Account
import com.qcenaman.nassavergo.Client
import com.qcenaman.nassavergo.UploadService
import com.qcenaman.nassavergo.core.Go
import java.util.concurrent.Executors

/** "Share → NasSaver Go" from any app: pick a folder on the TV, then the files upload in the background. */
class ShareActivity : Activity() {
    private lateinit var account: Account
    private val io = Executors.newSingleThreadExecutor()
    @Volatile private var client: Client? = null
    @Volatile private var base = ""
    private var path = "/"
    private var folders = listOf<Client.Folder>()
    private var uris = listOf<Uri>()
    private lateinit var where: TextView
    private lateinit var status: TextView
    private lateinit var list: ListView
    private lateinit var up: TextView
    private lateinit var here: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        account = Account(this)
        uris = streams(intent)
        when {
            uris.isEmpty() -> return quit("Nothing to upload: share files, not text.")
            !account.ready -> {
                startActivity(Intent(this, SetupActivity::class.java))
                return quit("Log in to NasSaver first.")
            }
        }
        where = text("", 15f, Ui.MUTED)
        status = text("", 15f, Ui.MUTED)
        list = ListView(this).apply { setOnItemClickListener { _, _, i, _ -> load(folders[i].path) } }
        up = button("↑ Up", primary = false).apply { setOnClickListener { load(Go.parent(path)) } }
        here = button("Upload here").apply { setOnClickListener { start() } }
        val cancel = button("Cancel", primary = false).apply { setOnClickListener { finish() } }
        val buttons = LinearLayout(this).apply {
            listOf(up, cancel, here).forEach { b ->
                addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
            }
        }
        val n = uris.size
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
            clearOfSystemBars(dp(16))
            addView(text("Upload $n ${if (n == 1) "file" else "files"} to NasSaver", 22f))
            addView(where)
            addView(status)
            addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(buttons)
        })
        load("/")
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun quit(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun load(p: String) {
        status.text = "Loading…"
        here.isEnabled = false
        io.execute {
            val r = runCatching {
                val c = client ?: account.reach().let { (c, b) -> base = b; client = c; c }
                c.folders(base, p)
            }
            runOnUiThread {
                r.onSuccess { f ->
                    path = p
                    folders = f
                    show()
                }.onFailure { status.text = it.message ?: "Can't reach NasSaver" }
            }
        }
    }

    private fun show() {
        val atRoot = path == "/"
        where.text = if (atRoot) "Pick a drive, then a folder" else path
        status.text = if (folders.isEmpty()) "No folders in here." else ""
        list.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, folders.map { (if (atRoot) "💽  " else "📁  ") + it.name }) {
            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup) =
                super.getView(position, convertView, parent).also { (it as TextView).setTextColor(Ui.FG) }
        }
        up.isEnabled = !atRoot
        here.isEnabled = !atRoot
    }

    private fun start() {
        val i = Intent(this, UploadService::class.java)
            .putExtra(UploadService.EXTRA_DIR, path)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The read permission this screen got for the files passes on to the upload service with the clip.
        i.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        startForegroundService(i)
        quit("Uploading to $path")
    }

    @Suppress("DEPRECATION")
    private fun streams(i: Intent): List<Uri> {
        val extra = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> emptyList()
        }
        val clip = i.clipData?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it).uri } }.orEmpty()
        return extra.ifEmpty { clip }
    }
}
