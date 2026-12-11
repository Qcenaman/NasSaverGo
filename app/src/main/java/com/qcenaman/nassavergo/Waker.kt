package com.qcenaman.nassavergo

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/** Wakes the PC through NasSaver and says how it went. */
object Waker {
    fun wake(ctx: Context, done: () -> Unit = {}) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        Thread {
            val account = Account(app)
            val msg = if (!account.ready) {
                "Open NasSaver Go and log in first"
            } else {
                runCatching { account.reach().let { (c, base) -> "Wake signal sent to " + c.wake(base) } }
                    .getOrElse { "Wake PC failed: ${it.message}" }
            }
            main.post {
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
                done()
            }
        }.start()
    }
}

/** Quick Settings tile: wakes the PC. */
class WakeTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() = Waker.wake(this)
}
