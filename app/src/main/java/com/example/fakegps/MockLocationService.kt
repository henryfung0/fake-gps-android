package com.example.fakegps

import android.Manifest
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import org.json.JSONArray
import kotlin.math.cos
import kotlin.math.max
import kotlin.random.Random

class MockLocationService : Service() {

    companion object {
        const val ACTION_START = "com.example.fakegps.ACTION_START"
        const val ACTION_START_ROUTE = "com.example.fakegps.ACTION_START_ROUTE"
        const val ACTION_UPDATE = "com.example.fakegps.ACTION_UPDATE"
        const val ACTION_STOP = "com.example.fakegps.ACTION_STOP"
        const val ACTION_SHOW_OVERLAY = "com.example.fakegps.ACTION_SHOW_OVERLAY"
        const val ACTION_HIDE_OVERLAY = "com.example.fakegps.ACTION_HIDE_OVERLAY"

        const val EXTRA_LAT = "extra_lat"
        const val EXTRA_LNG = "extra_lng"
        const val EXTRA_JITTER = "extra_jitter"
        const val EXTRA_ROUTE_POINTS = "extra_route_points"
        const val EXTRA_ROUTE_SPEED_MPS = "extra_route_speed_mps"
        const val EXTRA_ROUTE_RANDOM_MIN_MPS = "extra_route_random_min_mps"
        const val EXTRA_ROUTE_RANDOM_MAX_MPS = "extra_route_random_max_mps"

        private const val TAG = "MockLocationService"
        private const val CHANNEL_ID = "mock_location_channel"
        private const val NOTIFICATION_ID = 1001
        private const val UPDATE_INTERVAL_MS = 1000L
        private const val JOYSTICK_INTERVAL_MS = 250L
        private const val DEFAULT_ACCURACY_METERS = 3.0f
        private const val DEFAULT_ALTITUDE_METERS = 15.0
        private const val FLP_PROVIDER_NAME = "fused"
        private const val DEFAULT_ROUTE_SPEED_MPS = 15.0

        private fun providerNames(): List<String> {
            val providers = mutableListOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Platform fused provider (LocationManager.FUSED_PROVIDER), used by Criteria-based requests.
                providers.add(LocationManager.FUSED_PROVIDER)
            }
            return providers
        }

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

        /** Show the floating joystick if mocking is running and overlay permission is granted. */
        fun showOverlay(context: Context) {
            val intent = Intent(context, MockLocationService::class.java).apply {
                action = ACTION_SHOW_OVERLAY
            }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, MockLocationService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun startRoute(
            context: Context,
            points: List<GeoPoint>,
            speedKmh: Int,
            jitter: Boolean,
            randomMinKmh: Int? = null,
            randomMaxKmh: Int? = null
        ) {
            if (points.size < 2) return
            val array = JSONArray()
            for (point in points) {
                array.put(JSONArray().put(point.latitude).put(point.longitude))
            }
            val start = points.first()
            val intent = Intent(context, MockLocationService::class.java).apply {
                action = ACTION_START_ROUTE
                putExtra(EXTRA_LAT, start.latitude)
                putExtra(EXTRA_LNG, start.longitude)
                putExtra(EXTRA_JITTER, jitter)
                putExtra(EXTRA_ROUTE_POINTS, array.toString())
                putExtra(EXTRA_ROUTE_SPEED_MPS, speedKmh.coerceAtLeast(1) / 3.6)
                if (randomMinKmh != null && randomMaxKmh != null && randomMaxKmh > randomMinKmh) {
                    putExtra(EXTRA_ROUTE_RANDOM_MIN_MPS, randomMinKmh.coerceAtLeast(1) / 3.6)
                    putExtra(EXTRA_ROUTE_RANDOM_MAX_MPS, randomMaxKmh.coerceAtLeast(1) / 3.6)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private lateinit var locationManager: LocationManager
    private lateinit var notificationManager: NotificationManager
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null

    private val activeProviders = mutableListOf<String>()

    @Volatile
    private var fusedClient: FusedLocationProviderClient? = null

    @Volatile
    private var flpMockModeRequested: Boolean = false

    @Volatile
    private var flpMockModeEnabled: Boolean = false

    @Volatile
    private var flpPushFailureLogged: Boolean = false

    @Volatile
    private var targetLat: Double = MockStatus.DEFAULT_LAT

    @Volatile
    private var targetLng: Double = MockStatus.DEFAULT_LNG

    @Volatile
    private var jitterEnabled: Boolean = false

    @Volatile
    private var running: Boolean = false

    @Volatile
    private var routeActive: Boolean = false

    @Volatile
    private var routePoints: List<GeoPoint> = emptyList()

    @Volatile
    private var routeCumulativeMeters: DoubleArray = DoubleArray(0)

    @Volatile
    private var routeTotalMeters: Double = 0.0

    @Volatile
    private var routeSpeedMps: Double = DEFAULT_ROUTE_SPEED_MPS

    @Volatile
    private var routeRandomMinMps: Double = 0.0

    @Volatile
    private var routeRandomMaxMps: Double = 0.0

    @Volatile
    private var routeRandomNextChangeMs: Long = 0L

    @Volatile
    private var routeLastTickMs: Long = 0L

    @Volatile
    private var routeTraveledMeters: Double = 0.0

    @Volatile
    private var currentSpeedMps: Float = 0f

    @Volatile
    private var currentBearingDeg: Float = 0f

    private var overlay: JoystickOverlay? = null

    @Volatile
    private var joyX: Double = 0.0

    @Volatile
    private var joyY: Double = 0.0

    @Volatile
    private var joySpeedMps: Double = 0.0

    @Volatile
    private var lastTickMs: Long = 0L

    private val joystickActive: Boolean
        get() = kotlin.math.hypot(joyX, joyY) > 0.05

    private val pushRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val ok = pushMockLocation()
            if (ok && running) {
                // Faster ticks while steering with the joystick so movement is smooth.
                val delay = if (joystickActive) JOYSTICK_INTERVAL_MS else UPDATE_INTERVAL_MS
                workerHandler?.postDelayed(this, delay)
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

            ACTION_SHOW_OVERLAY -> {
                if (!running) return START_NOT_STICKY
                showOverlay()
                return START_STICKY
            }

            ACTION_HIDE_OVERLAY -> {
                overlay?.hide()
                if (!running) stopSelf()
                return START_NOT_STICKY
            }

            ACTION_UPDATE -> {
                if (!running) {
                    return START_NOT_STICKY
                }
                applyExtras(intent)
                routeActive = false
                joyX = 0.0
                joyY = 0.0
                notificationManager.notify(NOTIFICATION_ID, buildNotification())
                workerHandler?.removeCallbacks(pushRunnable)
                workerHandler?.post(pushRunnable)
                MockLocationState.update {
                    it.copy(
                        isRunning = true,
                        latitude = targetLat,
                        longitude = targetLng,
                        jitterEnabled = jitterEnabled,
                        errorResId = null
                    )
                }
                return START_STICKY
            }

            ACTION_START_ROUTE -> {
                applyExtras(intent)
                val parsed = parseRoutePoints(intent.getStringExtra(EXTRA_ROUTE_POINTS))
                val requestedSpeed = intent.getDoubleExtra(EXTRA_ROUTE_SPEED_MPS, DEFAULT_ROUTE_SPEED_MPS)
                val speed = if (requestedSpeed.isFinite() && requestedSpeed > 0.0) {
                    requestedSpeed.coerceIn(0.5, 500.0 / 3.6)
                } else {
                    DEFAULT_ROUTE_SPEED_MPS
                }
                val requestedMin = intent.getDoubleExtra(EXTRA_ROUTE_RANDOM_MIN_MPS, 0.0)
                val requestedMax = intent.getDoubleExtra(EXTRA_ROUTE_RANDOM_MAX_MPS, 0.0)
                val randomActive = requestedMin.isFinite() && requestedMax.isFinite() &&
                    requestedMin > 0.0 && requestedMax > requestedMin
                val randomMin = if (randomActive) requestedMin.coerceIn(0.5, 500.0 / 3.6) else 0.0
                val randomMax = if (randomActive) requestedMax.coerceIn(0.5, 500.0 / 3.6) else 0.0
                val cumulative = if (parsed.size >= 2) buildRouteCumulative(parsed) else DoubleArray(0)
                if (parsed.size >= 2 && cumulative.last() > 0.0) {
                    val nowMs = SystemClock.elapsedRealtime()
                    routePoints = parsed
                    routeCumulativeMeters = cumulative
                    routeTotalMeters = cumulative.last()
                    routeRandomMinMps = randomMin
                    routeRandomMaxMps = if (randomMax > randomMin) randomMax else 0.0
                    routeSpeedMps = if (routeRandomMaxMps > 0.0) {
                        Random.nextDouble(routeRandomMinMps, routeRandomMaxMps)
                    } else {
                        speed
                    }
                    routeTraveledMeters = 0.0
                    routeLastTickMs = nowMs
                    routeRandomNextChangeMs = if (routeRandomMaxMps > 0.0) {
                        nowMs + Random.nextLong(3000L, 8001L)
                    } else {
                        Long.MAX_VALUE
                    }
                    routeActive = true
                } else {
                    routeActive = false
                    routeRandomMinMps = 0.0
                    routeRandomMaxMps = 0.0
                }

                startForegroundWithType(buildNotification())

                if (!startMocking()) {
                    stopSelf()
                    return START_NOT_STICKY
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
                routeActive = false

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
        enableFlpMockMode()
        AppLog.info("Mocking started (providers=${activeProviders.joinToString()}, jitter=$jitterEnabled)", tag = TAG)
        MockLocationState.update {
            it.copy(
                isRunning = true,
                latitude = targetLat,
                longitude = targetLng,
                jitterEnabled = jitterEnabled,
                errorResId = null
            )
        }

        if (workerThread == null) {
            workerThread = HandlerThread("MockLocationWorker").apply { start() }
            workerHandler = Handler(workerThread!!.looper)
        }

        workerHandler?.removeCallbacks(pushRunnable)
        workerHandler?.post(pushRunnable)
        showOverlay()
        return true
    }

    private fun showOverlay() {
        // Respect the Map page joystick tick on every path: Fly here /
        // route start reach here via startMocking(), so without this
        // gate unticking the joystick still showed it on Fly here.
        val joystickEnabled = getSharedPreferences("fake_gps_prefs", Context.MODE_PRIVATE)
            .getBoolean("joystick_enabled", false)
        if (!joystickEnabled) {
            overlay?.hide()
            return
        }
        if (!JoystickOverlay.canShow(this)) return
        if (overlay == null) {
            overlay = JoystickOverlay(this, object : JoystickOverlay.Callbacks {
                override fun onJoystick(x: Double, y: Double, speedMps: Double) {
                    val wasActive = joystickActive
                    joyX = x
                    joyY = y
                    joySpeedMps = speedMps
                    if (joystickActive) {
                        routeActive = false // manual steering overrides route mode
                        if (!wasActive) {
                            lastTickMs = SystemClock.elapsedRealtime()
                            workerHandler?.removeCallbacks(pushRunnable)
                            workerHandler?.post(pushRunnable)
                        }
                    } else if (wasActive) {
                        MockLocationState.saveLastLocation(
                            this@MockLocationService, targetLat, targetLng
                        )
                    }
                }

                override fun onTeleport(favorite: FavoritePlace) {
                    routeActive = false
                    joyX = 0.0
                    joyY = 0.0
                    targetLat = favorite.latitude
                    targetLng = favorite.longitude
                    MockLocationState.saveLastLocation(
                        this@MockLocationService, targetLat, targetLng
                    )
                    MockLocationState.recordRecentCoordinate(
                        this@MockLocationService, favorite.name, targetLat, targetLng
                    )
                    MockLocationState.update {
                        it.copy(latitude = targetLat, longitude = targetLng)
                    }
                    notificationManager.notify(NOTIFICATION_ID, buildNotification())
                    workerHandler?.removeCallbacks(pushRunnable)
                    workerHandler?.post(pushRunnable)
                }

                override fun onStop() {
                    stopMocking()
                    stopSelf()
                }

                override fun onOpenApp() {
                    startActivity(
                        Intent(this@MockLocationService, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                    )
                }
            })
        }
        overlay?.show()
        overlay?.setCoordinate(targetLat, targetLng)
    }

    private fun stopMocking() {
        if (running) {
            AppLog.info("Mocking stopped", tag = TAG)
        }
        running = false
        overlay?.hide()
        joyX = 0.0
        joyY = 0.0
        routeActive = false
        routePoints = emptyList()
        routeCumulativeMeters = DoubleArray(0)
        routeTotalMeters = 0.0
        routeRandomMinMps = 0.0
        routeRandomMaxMps = 0.0
        routeRandomNextChangeMs = 0L
        routeTraveledMeters = 0.0
        currentSpeedMps = 0f
        currentBearingDeg = 0f
        disableFlpMockMode()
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
        } catch (e: Exception) {
            AppLog.warn("AppOps mock location check failed", e, tag = TAG)
            false
        }
    }

    private fun setupTestProviders(): Boolean {
        if (!isMockLocationAllowed()) {
            AppLog.error("Mock location not enabled for app", tag = TAG)
            MockLocationState.update {
                it.copy(isRunning = false, errorResId = R.string.error_mock_not_enabled)
            }
            return false
        }

        removeTestProviders()
        var registeredAny = false
        var securityError = false

        for (provider in providerNames()) {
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
            val blocked = securityError || !isMockLocationAllowed()
            AppLog.error(
                "Failed to register mock providers: ${if (blocked) "mock_not_enabled" else "no_provider"}",
                tag = TAG
            )
            val messageRes = if (blocked) {
                R.string.error_mock_not_enabled
            } else {
                R.string.error_no_provider
            }
            MockLocationState.update {
                it.copy(isRunning = false, errorResId = messageRes)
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

    private fun fusedClientOrNull(): FusedLocationProviderClient? {
        fusedClient?.let { return it }
        return try {
            LocationServices.getFusedLocationProviderClient(applicationContext).also {
                fusedClient = it
            }
        } catch (e: Exception) {
            AppLog.error("Fused Location Provider unavailable", e, tag = TAG)
            null
        }
    }

    private fun enableFlpMockMode() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            AppLog.warn("FLP mock mode skipped: location permission not granted", tag = TAG)
            return
        }
        val client = fusedClientOrNull() ?: return
        if (flpMockModeRequested) return
        flpMockModeRequested = true
        flpPushFailureLogged = false
        try {
            client.setMockMode(true)
                .addOnSuccessListener {
                    if (running) {
                        flpMockModeEnabled = true
                        AppLog.info("FLP mock mode enabled", tag = TAG)
                    } else {
                        // Mocking stopped before mock mode was confirmed; clear it again.
                        flpMockModeRequested = false
                        flpMockModeEnabled = false
                        clearFlpMockMode(client)
                    }
                }
                .addOnFailureListener { e ->
                    flpMockModeRequested = false
                    AppLog.error("FLP setMockMode(true) failed", e, tag = TAG)
                }
        } catch (e: Exception) {
            flpMockModeRequested = false
            AppLog.error("FLP setMockMode(true) failed", e, tag = TAG)
        }
    }

    private fun disableFlpMockMode() {
        val client = fusedClient
        if (client == null) {
            flpMockModeRequested = false
            flpMockModeEnabled = false
            return
        }
        if (!flpMockModeRequested && !flpMockModeEnabled) return
        flpMockModeRequested = false
        flpMockModeEnabled = false
        clearFlpMockMode(client)
    }

    private fun clearFlpMockMode(client: FusedLocationProviderClient) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            client.setMockMode(false)
                .addOnFailureListener { e -> AppLog.warn("FLP setMockMode(false) failed", e, tag = TAG) }
        } catch (e: Exception) {
            AppLog.warn("FLP setMockMode(false) failed", e, tag = TAG)
        }
    }

    private fun parseRoutePoints(raw: String?): List<GeoPoint> {
        if (raw.isNullOrEmpty()) return emptyList()
        val result = mutableListOf<GeoPoint>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val pair = array.optJSONArray(i) ?: continue
                val lat = pair.optDouble(0, Double.NaN)
                val lng = pair.optDouble(1, Double.NaN)
                if (MockLocationState.isValidCoordinate(lat, lng)) {
                    result.add(GeoPoint(lat, lng))
                }
            }
        } catch (e: Exception) {
            AppLog.warn("Failed to parse route points", e, tag = TAG)
        }
        return result
    }

    private fun buildRouteCumulative(points: List<GeoPoint>): DoubleArray {
        val cumulative = DoubleArray(points.size)
        for (i in 1 until points.size) {
            cumulative[i] = cumulative[i - 1] + haversineMeters(
                points[i - 1].latitude, points[i - 1].longitude,
                points[i].latitude, points[i].longitude
            )
        }
        return cumulative
    }

    private fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val earthRadius = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLng / 2) * Math.sin(dLng / 2)
        val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(max(0.0, 1 - a)))
        return earthRadius * c
    }

    private fun bearingDegrees(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLng = Math.toRadians(lng2 - lng1)
        val y = Math.sin(dLng) * Math.cos(phi2)
        val x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLng)
        val deg = Math.toDegrees(Math.atan2(y, x))
        return (((deg % 360.0) + 360.0) % 360.0).toFloat()
    }

    private fun pushMockLocation(): Boolean {
        val now = System.currentTimeMillis()
        val elapsedNanos = SystemClock.elapsedRealtimeNanos()

        if (routeActive) {
            val points = routePoints
            val cumulative = routeCumulativeMeters
            if (points.size < 2 || cumulative.size != points.size || routeTotalMeters <= 0.0) {
                routeActive = false
                currentSpeedMps = 0f
                currentBearingDeg = 0f
            } else {
                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs >= routeRandomNextChangeMs) {
                    if (routeRandomMaxMps > routeRandomMinMps) {
                        routeSpeedMps = Random.nextDouble(routeRandomMinMps, routeRandomMaxMps)
                        routeRandomNextChangeMs = nowMs + Random.nextLong(3000L, 8001L)
                    } else {
                        routeRandomNextChangeMs = Long.MAX_VALUE
                    }
                }
                val dtSec = (nowMs - routeLastTickMs).coerceIn(0L, 5000L) / 1000.0
                routeLastTickMs = nowMs
                routeTraveledMeters += dtSec * routeSpeedMps
                val traveled = routeTraveledMeters
                if (traveled >= routeTotalMeters) {
                    val last = points.last()
                    targetLat = last.latitude
                    targetLng = last.longitude
                    routeActive = false
                    currentSpeedMps = 0f
                    AppLog.info("Route finished", tag = TAG)
                } else {
                    var index = 1
                    while (index < cumulative.size - 1 && cumulative[index] < traveled) index++
                    val segmentStart = cumulative[index - 1]
                    val segmentDistance = cumulative[index] - segmentStart
                    val fraction = if (segmentDistance > 0.0) {
                        ((traveled - segmentStart) / segmentDistance).coerceIn(0.0, 1.0)
                    } else {
                        0.0
                    }
                    val from = points[index - 1]
                    val to = points[index]
                    targetLat = from.latitude + (to.latitude - from.latitude) * fraction
                    targetLng = from.longitude + (to.longitude - from.longitude) * fraction
                    currentSpeedMps = routeSpeedMps.toFloat()
                    currentBearingDeg = bearingDegrees(from.latitude, from.longitude, to.latitude, to.longitude)
                }
                MockLocationState.update { it.copy(latitude = targetLat, longitude = targetLng) }
            }
        } else if (joystickActive) {
            val nowMs = SystemClock.elapsedRealtime()
            val dtSec = if (lastTickMs > 0L) {
                ((nowMs - lastTickMs) / 1000.0).coerceIn(0.0, 2.0)
            } else {
                0.0
            }
            val magnitude = kotlin.math.hypot(joyX, joyY).coerceAtMost(1.0)
            val distance = joySpeedMps * magnitude * dtSec
            if (distance > 0.0 && magnitude > 0.0) {
                val northMeters = joyY / magnitude * distance
                val eastMeters = joyX / magnitude * distance
                targetLat = (targetLat + northMeters / 111_111.0).coerceIn(-90.0, 90.0)
                val cosLat = max(0.01, cos(Math.toRadians(targetLat)))
                targetLng = ((targetLng + eastMeters / (111_111.0 * cosLat) + 180.0) % 360.0 +
                    360.0) % 360.0 - 180.0
            }
            currentSpeedMps = (joySpeedMps * magnitude).toFloat()
            val bearing = Math.toDegrees(kotlin.math.atan2(joyX, joyY))
            currentBearingDeg = (((bearing % 360.0) + 360.0) % 360.0).toFloat()
            MockLocationState.update { it.copy(latitude = targetLat, longitude = targetLng) }
            overlay?.setCoordinate(targetLat, targetLng)
        } else {
            currentSpeedMps = 0f
            currentBearingDeg = 0f
        }
        lastTickMs = SystemClock.elapsedRealtime()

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
                speed = currentSpeedMps
                bearing = currentBearingDeg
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
            } catch (e: SecurityException) {
                AppLog.error("setTestProviderLocation rejected", e, tag = TAG)
                MockLocationState.update {
                    it.copy(isRunning = false, errorResId = R.string.error_mock_not_enabled)
                }
                running = false
                stopSelf()
                return false
            } catch (_: IllegalArgumentException) {
                // Provider removed externally; skip this tick.
            }
        }

        if (!pushedAny) {
            val blocked = !isMockLocationAllowed()
            AppLog.error(
                "No provider accepted mock location: ${if (blocked) "mock_not_enabled" else "no_provider"}",
                tag = TAG
            )
            val msgRes = if (blocked) {
                R.string.error_mock_not_enabled
            } else {
                R.string.error_no_provider
            }
            MockLocationState.update {
                it.copy(isRunning = false, errorResId = msgRes)
            }
            running = false
            stopSelf()
            return false
        }

        pushFlpMockLocation(lat, lng, now, elapsedNanos)
        return true
    }

    private fun pushFlpMockLocation(lat: Double, lng: Double, now: Long, elapsedNanos: Long) {
        if (!flpMockModeEnabled) return
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val client = fusedClient ?: return
        val location = Location(FLP_PROVIDER_NAME).apply {
            latitude = lat
            longitude = lng
            altitude = DEFAULT_ALTITUDE_METERS
            accuracy = DEFAULT_ACCURACY_METERS
            speed = currentSpeedMps
            bearing = currentBearingDeg
            time = now
            elapsedRealtimeNanos = elapsedNanos
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                verticalAccuracyMeters = 2.0f
                speedAccuracyMetersPerSecond = 0.5f
                bearingAccuracyDegrees = 5.0f
            }
        }
        try {
            client.setMockLocation(location)
                .addOnSuccessListener { flpPushFailureLogged = false }
                .addOnFailureListener { e ->
                    if (!flpPushFailureLogged) {
                        flpPushFailureLogged = true
                        AppLog.error("FLP setMockLocation failed", e, tag = TAG)
                    }
                }
        } catch (e: Exception) {
            if (!flpPushFailureLogged) {
                flpPushFailureLogged = true
                AppLog.error("FLP setMockLocation failed", e, tag = TAG)
            }
        }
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

    private fun locString(resId: Int, vararg args: Any): String {
        val ctx = Loc.wrap(this)
        return if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                locString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = locString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        createNotificationChannel()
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

        val content = locString(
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
            locString(R.string.action_stop),
            stopPending
        ).build()

        return builder
            .setSmallIcon(R.drawable.ic_pin)
            .setContentTitle(locString(R.string.notification_title))
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(stopAction)
            .build()
    }
}
