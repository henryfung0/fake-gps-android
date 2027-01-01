package com.example.fakegps

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import kotlin.math.cos
import kotlin.math.max
import kotlin.random.Random

class MockLocationService : Service() {

    companion object {
        const val ACTION_START = "com.example.fakegps.ACTION_START"
        const val ACTION_UPDATE = "com.example.fakegps.ACTION_UPDATE"
        const val ACTION_STOP = "com.example.fakegps.ACTION_STOP"

        const val EXTRA_LAT = "extra_lat"
        const val EXTRA_LNG = "extra_lng"
        const val EXTRA_JITTER = "extra_jitter"

        private const val CHANNEL_ID = "mock_location_channel"
        private const val NOTIFICATION_ID = 1001
        private const val UPDATE_INTERVAL_MS = 1000L
        private const val DEFAULT_ACCURACY_METERS = 3.0f
        private const val DEFAULT_ALTITUDE_METERS = 15.0

        private val PROVIDERS = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        )

        fun start(context: Context, lat: Double, lng: Double, jitter: Boolean) {
            val intent = Intent(context, MockLocationService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LAT, lat)
                putExtra(EXTRA_LNG, lng)
                putExtra(EXTRA_JITTER, jitter)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun updateLocation(context: Context, lat: Double, lng: Double, jitter: Boolean) {
            val intent = Intent(context, MockLocationService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_LAT, lat)
                putExtra(EXTRA_LNG, lng)
                putExtra(EXTRA_JITTER, jitter)
            }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, MockLocationService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private lateinit var locationManager: LocationManager
    private lateinit var notificationManager: NotificationManager
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null

    private val activeProviders = mutableListOf<String>()

    @Volatile
    private var targetLat: Double = MockStatus.DEFAULT_LAT

    @Volatile
    private var targetLng: Double = MockStatus.DEFAULT_LNG

    @Volatile
    private var jitterEnabled: Boolean = false

    @Volatile
    private var running: Boolean = false

    private val pushRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val ok = pushMockLocation()
            if (ok && running) {
                workerHandler?.postDelayed(this, UPDATE_INTERVAL_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopMocking()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_UPDATE -> {
                if (!running) {
                    return START_NOT_STICKY
                }
                applyExtras(intent)
                notificationManager.notify(NOTIFICATION_ID, buildNotification())
                workerHandler?.removeCallbacks(pushRunnable)
                workerHandler?.post(pushRunnable)
                MockLocationState.update {
                    it.copy(
                        isRunning = true,
                        latitude = targetLat,
                        longitude = targetLng,
                        jitterEnabled = jitterEnabled,
                        errorMessage = null
                    )
                }
                return START_STICKY
            }

            ACTION_START, null -> {
                if (intent != null) {
                    applyExtras(intent)
                } else {
                    val saved = MockLocationState.loadLastLocation(this)
                    targetLat = saved.latitude
                    targetLng = saved.longitude
                    jitterEnabled = MockLocationState.loadJitterEnabled(this)
                }

                startForegroundWithType(buildNotification())

                if (!startMocking()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopMocking()
        super.onDestroy()
    }

    private fun applyExtras(intent: Intent) {
        val lat = intent.getDoubleExtra(EXTRA_LAT, targetLat)
        val lng = intent.getDoubleExtra(EXTRA_LNG, targetLng)
        if (MockLocationState.isValidCoordinate(lat, lng)) {
            targetLat = lat
            targetLng = lng
            MockLocationState.saveLastLocation(this, lat, lng)
        }
        if (intent.hasExtra(EXTRA_JITTER)) {
            jitterEnabled = intent.getBooleanExtra(EXTRA_JITTER, jitterEnabled)
            MockLocationState.saveJitterEnabled(this, jitterEnabled)
        }
    }

    private fun startMocking(): Boolean {
        if (!setupTestProviders()) {
            return false
        }

        running = true
        MockLocationState.update {
            it.copy(
                isRunning = true,
                latitude = targetLat,
                longitude = targetLng,
                jitterEnabled = jitterEnabled,
                errorMessage = null
            )
        }

        if (workerThread == null) {
            workerThread = HandlerThread("MockLocationWorker").apply { start() }
            workerHandler = Handler(workerThread!!.looper)
        }

        workerHandler?.removeCallbacks(pushRunnable)
        workerHandler?.post(pushRunnable)
        return true
    }

    private fun stopMocking() {
        running = false
        workerHandler?.removeCallbacks(pushRunnable)
        workerThread?.quitSafely()
        workerThread = null
        workerHandler = null

        removeTestProviders()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }

        MockLocationState.update {
            it.copy(isRunning = false)
        }
    }

    private fun isMockLocationAllowed(): Boolean {
        return try {
            val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_MOCK_LOCATION,
                    Process.myUid(),
                    packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_MOCK_LOCATION,
                    Process.myUid(),
                    packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    private fun setupTestProviders(): Boolean {
        if (!isMockLocationAllowed()) {
            MockLocationState.update {
                it.copy(isRunning = false, errorMessage = getString(R.string.error_mock_not_enabled))
            }
            return false
        }

        removeTestProviders()
        var registeredAny = false
        var securityError = false

        for (provider in PROVIDERS) {
            try {
                try {
                    locationManager.removeTestProvider(provider)
                } catch (_: IllegalArgumentException) {
                    // Not previously registered.
                }

                addTestProviderCompat(provider)
                locationManager.setTestProviderEnabled(provider, true)
                activeProviders.add(provider)
                registeredAny = true
            } catch (_: SecurityException) {
                securityError = true
            } catch (_: IllegalArgumentException) {
                // Provider unavailable on this device; continue with the next one.
            }
        }

        if (!registeredAny) {
            val message = if (securityError || !isMockLocationAllowed()) {
                getString(R.string.error_mock_not_enabled)
            } else {
                getString(R.string.error_no_provider)
            }
            MockLocationState.update {
                it.copy(isRunning = false, errorMessage = message)
            }
            return false
        }

        return true
    }

    @Suppress("DEPRECATION")
    private fun addTestProviderCompat(provider: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val properties = ProviderProperties.Builder()
                .setHasNetworkRequirement(false)
                .setHasSatelliteRequirement(false)
                .setHasCellRequirement(false)
                .setHasMonetaryCost(false)
                .setHasAltitudeSupport(true)
                .setHasSpeedSupport(true)
                .setHasBearingSupport(true)
                .setPowerUsage(ProviderProperties.POWER_USAGE_LOW)
                .setAccuracy(ProviderProperties.ACCURACY_FINE)
                .build()
            locationManager.addTestProvider(provider, properties)
        } else {
            locationManager.addTestProvider(
                provider,
                false,
                false,
                false,
                false,
                true,
                true,
                true,
                Criteria.POWER_LOW,
                Criteria.ACCURACY_FINE
            )
        }
    }

    private fun removeTestProviders() {
        for (provider in activeProviders) {
            try {
                locationManager.setTestProviderEnabled(provider, false)
            } catch (_: Exception) {
            }
            try {
                locationManager.removeTestProvider(provider)
            } catch (_: Exception) {
            }
        }
        activeProviders.clear()
    }

    private fun pushMockLocation(): Boolean {
        val now = System.currentTimeMillis()
        val elapsedNanos = SystemClock.elapsedRealtimeNanos()

        var lat = targetLat
        var lng = targetLng
        if (jitterEnabled) {
            // Subtle ±2 meter drift for testing apps that expect moving samples.
            val metersLat = Random.nextDouble(-2.0, 2.0)
            val metersLng = Random.nextDouble(-2.0, 2.0)
            lat = (lat + metersLat / 111_111.0).coerceIn(-90.0, 90.0)
            val cosLat = max(0.01, cos(Math.toRadians(lat)))
            lng = ((lng + metersLng / (111_111.0 * cosLat) + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        }

        var pushedAny = false
        for (provider in activeProviders) {
            val location = Location(provider).apply {
                latitude = lat
                longitude = lng
                altitude = DEFAULT_ALTITUDE_METERS
                accuracy = if (provider == LocationManager.GPS_PROVIDER) {
                    DEFAULT_ACCURACY_METERS
                } else {
                    10.0f
                }
                speed = 0.0f
                bearing = 0.0f
                time = now
                elapsedRealtimeNanos = elapsedNanos
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    verticalAccuracyMeters = 2.0f
                    speedAccuracyMetersPerSecond = 0.5f
                    bearingAccuracyDegrees = 5.0f
                }
            }

            try {
                locationManager.setTestProviderLocation(provider, location)
                pushedAny = true
            } catch (_: SecurityException) {
                MockLocationState.update {
                    it.copy(isRunning = false, errorMessage = getString(R.string.error_mock_not_enabled))
                }
                running = false
                stopSelf()
                return false
            } catch (_: IllegalArgumentException) {
                // Provider removed externally; skip this tick.
            }
        }

        if (!pushedAny) {
            val msg = if (!isMockLocationAllowed()) {
                getString(R.string.error_mock_not_enabled)
            } else {
                getString(R.string.error_no_provider)
            }
            MockLocationState.update {
                it.copy(isRunning = false, errorMessage = msg)
            }
            running = false
            stopSelf()
            return false
        }
        return true
    }

    private fun startForegroundWithType(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, MockLocationService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val content = getString(
            R.string.notification_text,
            MockLocationState.formatCoord(targetLat),
            MockLocationState.formatCoord(targetLng)
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_pause),
            getString(R.string.action_stop),
            stopPending
        ).build()

        return builder
            .setSmallIcon(R.drawable.ic_pin)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(stopAction)
            .build()
    }
}
