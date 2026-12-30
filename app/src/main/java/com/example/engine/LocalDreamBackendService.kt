package com.example.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Owns the Local Dream native backend process while it is loaded.
 *
 * The Compose UI and generation flow remain in My AI. This foreground service
 * keeps the native Local Dream process alive when the Activity is backgrounded,
 * and is the only component allowed to launch or stop that process.
 */
class LocalDreamBackendService : Service() {

    @Volatile
    private var backendProcess: Process? = null

    @Volatile
    private var activeModelName: String? = null

    private val binder = LocalBinder()

    inner class LocalBinder : Binder() {
        fun startProcess(builder: ProcessBuilder, modelName: String): Process =
            startOwnedProcess(builder, modelName)
    }

    override fun onCreate() {
        super.onCreate()
        serviceRunning = true
        createNotificationChannel()
        enterForeground("Preparing Local Dream engine")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopOwnedProcess()
            if (backendProcess?.isAlive != true) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelfResult(startId)
            } else {
                updateNotification("Stopping Local Dream engine")
            }
            return START_NOT_STICKY
        }

        enterForeground(activeModelName?.let { "Running $it" } ?: "Local Dream engine is ready")
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    @Synchronized
    private fun startOwnedProcess(builder: ProcessBuilder, modelName: String): Process {
        val existing = backendProcess
        if (existing?.isAlive == true) {
            throw IllegalStateException("Local Dream backend is already serving a model.")
        }

        val process = builder.start()
        backendProcess = process
        activeModelName = modelName
        updateNotification("Running $modelName")

        Thread({
            runCatching { process.waitFor() }
            synchronized(this@LocalDreamBackendService) {
                if (backendProcess === process) {
                    backendProcess = null
                    activeModelName = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }, "MyAI-LocalDream-ProcessMonitor").apply {
            isDaemon = true
            start()
        }

        return process
    }

    @Synchronized
    private fun stopOwnedProcess() {
        val process = backendProcess ?: return
        try {
            if (process.isAlive) {
                process.destroy()
                if (!process.waitFor(1500, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                    process.waitFor(2500, TimeUnit.MILLISECONDS)
                }
            }
            if (!process.isAlive) {
                backendProcess = null
                activeModelName = null
            }
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "My AI local engine",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the Local Dream image-generation engine available."
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.example.R.drawable.abyss_launcher_monochrome)
            .setContentTitle("My AI")
            .setContentText(message)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun enterForeground(message: String) {
        val notification = buildNotification(message)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(message: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(message))
    }

    override fun onDestroy() {
        stopOwnedProcess()
        serviceRunning = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "myai_localdream_engine"
        private const val NOTIFICATION_ID = 7402
        private const val ACTION_STOP = "com.example.engine.action.STOP_LOCALDREAM"

        @Volatile
        private var serviceRunning = false

        /**
         * Starts the foreground host, binds to it, and asks the service to launch
         * the native Local Dream executable. The Process handle is returned to the
         * caller for log streaming and health checks; process ownership stays here.
         */
        suspend fun launch(
            context: Context,
            builder: ProcessBuilder,
            modelName: String
        ): Process = suspendCancellableCoroutine { continuation ->
            val appContext = context.applicationContext
            val intent = Intent(appContext, LocalDreamBackendService::class.java)
            try {
                ContextCompat.startForegroundService(appContext, intent)
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resumeWithException(error)
                return@suspendCancellableCoroutine
            }

            var bound = false
            val unbound = AtomicBoolean(false)
            lateinit var unbindSafely: () -> Unit
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    try {
                        val localBinder = service as? LocalDreamBackendService.LocalBinder
                            ?: throw IllegalStateException("Local Dream service returned an invalid binder.")
                        val process = localBinder.startProcess(builder, modelName)
                        if (continuation.isActive) {
                            continuation.resume(process)
                        } else {
                            runCatching { process.destroy() }
                            requestStop(appContext)
                        }
                    } catch (error: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                        requestStop(appContext)
                    } finally {
                        unbindSafely()
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            IllegalStateException("Local Dream backend service disconnected.")
                        )
                    }
                    unbindSafely()
                }
            }

            unbindSafely = {
                if (bound && unbound.compareAndSet(false, true)) {
                    runCatching { appContext.unbindService(connection) }
                }
            }

            try {
                bound = appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                if (!bound) {
                    throw IllegalStateException("Could not bind to Local Dream backend service.")
                }
            } catch (error: Exception) {
                unbindSafely()
                requestStop(appContext)
                if (continuation.isActive) continuation.resumeWithException(error)
            }

            continuation.invokeOnCancellation {
                unbindSafely()
                requestStop(appContext)
            }
        }

        /** Requests a graceful host shutdown after the caller has stopped its process. */
        fun requestStop(context: Context) {
            if (!serviceRunning) return
            val intent = Intent(context.applicationContext, LocalDreamBackendService::class.java)
                .setAction(ACTION_STOP)
            runCatching { context.applicationContext.startService(intent) }
        }
    }
}
