package de.tom.dhltracker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class TrackWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        val key = store.loadKey()
        if (key.isBlank()) return Result.success()

        for (s in store.loadShipments()) {
            if (store.isDone(s.code)) continue
            val r = DhlApi.track(s.code, key).getOrNull() ?: continue
            val old = store.loadStatus(s.code)
            if (old != null && old != r.status) {
                notify(s, r)
            }
            store.saveStatus(s.code, r.status)
            if (r.delivered) store.markDone(s.code)
        }
        return Result.success()
    }

    private fun notify(s: Shipment, r: TrackResult) {
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("paket", "Paketstatus", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val n = Notification.Builder(ctx, "paket")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(s.name.ifBlank { "Paket ${s.code}" })
            .setContentText(r.description.ifBlank { r.status })
            .setAutoCancel(true)
            .build()
        nm.notify(s.code.hashCode(), n)
    }
}
