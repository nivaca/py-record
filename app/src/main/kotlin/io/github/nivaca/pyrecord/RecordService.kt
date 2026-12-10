// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * El servicio que deja grabar con la pantalla apagada o con la app en
 * segundo plano: un servicio en primer plano de tipo micrófono, con su
 * notificación (el tiempo grabado, y los botones Pausa y Parar), y un
 * bloqueo parcial que mantiene despierto el procesador mientras graba.
 *
 * Quitar la app de las recientes no para la grabación: perder una toma es
 * peor. Se para desde la notificación o desde la ventana.
 */
package io.github.nivaca.pyrecord

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

class RecordService : Service() {
    companion object {
        private const val CHANNEL = "recording"
        private const val ID = 1
        private const val STOP = "io.github.nivaca.pyrecord.STOP"
        private const val PAUSE = "io.github.nivaca.pyrecord.PAUSE"
        private const val RESUME = "io.github.nivaca.pyrecord.RESUME"
        // Un tope para el bloqueo, por si algo falla y nadie lo suelta
        private const val WAKE_LIMIT = 24 * 60 * 60 * 1000L

        @Volatile private var running = false

        /** The notification shown again (nothing if the service is not running). */
        fun refresh(context: Context) {
            if (!running) return
            context.getSystemService(NotificationManager::class.java).notify(ID, notification(context))
        }

        private fun notification(context: Context): Notification {
            val r = Engine.recorder
            val paused = r?.paused == true
            val seconds = (r?.frames ?: 0) / (r?.pcm?.rate ?: 48000)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
            fun action(icon: Int, text: Int, what: String, code: Int) = Notification.Action.Builder(
                Icon.createWithResource(context, icon), context.getString(text),
                PendingIntent.getService(context, code, Intent(context, RecordService::class.java).setAction(what),
                    PendingIntent.FLAG_IMMUTABLE)).build()
            return Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(if (paused) R.string.notification_paused else R.string.notification_recording))
                .setContentText(Names.duration(seconds) + " · " + (r?.let { Text.short(context, it.settings) } ?: ""))
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(if (paused) action(R.drawable.ic_record, R.string.resume, RESUME, 2)
                    else action(R.drawable.ic_pause, R.string.pause, PAUSE, 2))
                .addAction(action(R.drawable.ic_stop, R.string.stop, STOP, 1))
                .build()
        }
    }

    private var wake: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())

    // Cada segundo: el tiempo en la notificación, y la grabación parada si falló
    private val tick = object : Runnable {
        override fun run() {
            val r = Engine.recorder
            if (r?.error != null) {
                Engine.stop(this@RecordService)
                return
            }
            refresh(this@RecordService)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // (el canal se crea cada vez: si ya existe, Android lo deja como está)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android pide startForeground siempre, también si solo viene a parar
        startForeground(ID, notification(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        when {
            !Engine.recording || intent?.action == STOP -> {
                Engine.stop(this)
                stopSelf()
                return START_NOT_STICKY
            }
            intent?.action == PAUSE -> Engine.pause(this, true)
            intent?.action == RESUME -> Engine.pause(this, false)
        }
        running = true
        // The processor kept awake while it records, so that no samples are lost
        if (wake == null) {
            wake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "py-record:recording").apply { acquire(WAKE_LIMIT) }
            handler.post(tick)
        }
        // (si el sistema mata el proceso, no vuelve a grabar solo; el archivo se arregla al volver)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(tick)
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        // (si el sistema lo cierra por su cuenta, la grabación se cierra bien)
        Engine.stop(this)
        super.onDestroy()
    }
}
