package com.qcenaman.nassavergo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.qcenaman.nassavergo.ui.MainActivity

/** Home-screen widget: open NasSaver, or wake the PC. */
class WakeWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(ctx.packageName, R.layout.widget).apply {
            setOnClickPendingIntent(R.id.open, PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), FLAGS))
            val wake = Intent(ctx, WakeWidget::class.java).setAction(WAKE)
            setOnClickPendingIntent(R.id.wake, PendingIntent.getBroadcast(ctx, 1, wake, FLAGS))
        }
        manager.updateAppWidget(ids, views)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != WAKE) return super.onReceive(ctx, intent)
        val pending = goAsync()
        Waker.wake(ctx) { pending.finish() }
    }

    companion object {
        private const val WAKE = "com.qcenaman.nassavergo.WAKE"
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}
