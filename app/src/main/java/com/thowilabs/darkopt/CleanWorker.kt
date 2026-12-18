package com.thowilabs.darkopt

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Limpieza programada: caché global vía Shizuku si está disponible. */
class CleanWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val result = ShizukuManager.exec("pm trim-caches 999999999999; am kill-all")
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("darkopt", "Dark OPT", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = NotificationCompat.Builder(applicationContext, "darkopt")
            .setSmallIcon(R.drawable.ic_header)
            .setContentTitle("Dark OPT")
            .setContentText(
                if (result != null) "Limpieza programada completada"
                else "Limpieza omitida: Shizuku no estaba activo"
            )
            .build()
        manager.notify(1, notification)
        return Result.success()
    }
}
