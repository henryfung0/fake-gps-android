package com.example.fakegps

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Live status of the Bluetooth GPS broadcast, read by Settings -> General.
 */
object BluetoothGpsState {
    @Volatile var running: Boolean = false
    @Volatile var bleAdvertising: Boolean = false
    @Volatile var sppListening: Boolean = false
    @Volatile var connectedNames: List<String> = emptyList()
    @Volatile var latitude: Double = 0.0
    @Volatile var longitude: Double = 0.0
    @Volatile var lastError: String? = null

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    fun notifyChanged() { for (l in listeners) try { l() } catch (_: Exception) {} }
}

/**
 * Experimental "iOS Bluetooth GPS" mode (like iAnyGo's Bluetooth mode):
 * this Android phone pretends to be an external Bluetooth GPS receiver and
 * broadcasts the app's current (mock) coordinate once per second, so a
 * paired iPhone can pick it up as its location source. No app is needed
 * on the iPhone - it just pairs in iOS Settings -> Bluetooth.
 *
 * Two standard GPS-over-Bluetooth profiles are served at the same time,
 * because different iOS versions / receivers use different ones:
 *  1. BLE Location and Navigation Service (0x1819) GATT peripheral:
 *     LN Feature 0x2A6A, Location and Speed 0x2A67 (notify),
 *     Navigation 0x2A68 (notify), Position Quality 0x2A69 (notify).
 *  2. Classic Bluetooth SPP (Serial Port Profile) streaming NMEA 0183
 *     sentences ($GPGGA/$GPRMC/$GPGLL/$GPGSA/$GPGSV/$GPVTG), the format
 *     classic Bluetooth GPS pucks send.
 *
 * The coordinate follows MockLocationState while mocking / joystick /
 * route is running, otherwise the last selected map coordinate, so
 * Fly there + Start mocking + joystick move the iPhone too.
 *
 * NOTE: whether iOS actually adopts the broadcast as the system location
 * is up to iOS (it officially only trusts MFi-certified GPS accessories);
 * this is a best-effort experiment on a feature branch.
 */
class BluetoothGpsService : Service() {

    companion object {
        private const val TAG = "BluetoothGps"
        private const val CHANNEL_ID = "bluetooth_gps_channel"
        private const val NOTIFICATION_ID = 2002
        const val ACTION_STOP = "com.example.fakegps.BT_GPS_STOP"
        private const val PREFS = "fake_gps_prefs"
        private const val KEY_ENABLED = "bt_gps_enabled"
        private const val KEY_ORIGINAL_BT_NAME = "bt_gps_original_name"
        const val DEVICE_NAME = "FakeGPS"

        // BLE Location and Navigation Service UUIDs (Bluetooth SIG).
        private fun sig(short: Int): UUID =
            UUID.fromString(String.format(Locale.US, "0000%04x-0000-1000-8000-00805f9b34fb", short))
        val UUID_LNS: UUID = sig(0x1819)
        private val UUID_LOCATION_AND_SPEED: UUID = sig(0x2A67)
        private val UUID_NAVIGATION: UUID = sig(0x2A68)
        private val UUID_POSITION_QUALITY: UUID = sig(0x2A69)
        private val UUID_LN_FEATURE: UUID = sig(0x2A6A)
        private val UUID_DEVICE_INFO: UUID = sig(0x180A)
        private val UUID_MANUFACTURER: UUID = sig(0x2A29)
        private val UUID_MODEL: UUID = sig(0x2A24)
        private val UUID_FIRMWARE: UUID = sig(0x2A26)
        private val UUID_CCCD: UUID = sig(0x2902)
        // Classic Serial Port Profile.
        private val UUID_SPP: UUID =
            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")

        fun isEnabledPref(context: Context): Boolean =
            context.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

        /** Permissions that must be granted before starting (API 31+). */
        fun missingPermissions(context: Context): List<String> {
            if (Build.VERSION.SDK_INT < 31) return emptyList()
            return listOf(
                android.Manifest.permission.BLUETOOTH_CONNECT,
                android.Manifest.permission.BLUETOOTH_ADVERTISE
            ).filter {
                context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
            }
        }

        fun start(context: Context) {
            context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, true).apply()
            val intent = Intent(context, BluetoothGpsService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, false).apply()
            context.stopService(Intent(context, BluetoothGpsService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var adapter: BluetoothAdapter? = null
    private var gattServer: BluetoothGattServer? = null
    private var locationChar: BluetoothGattCharacteristic? = null
    private var navigationChar: BluetoothGattCharacteristic? = null
    private var qualityChar: BluetoothGattCharacteristic? = null
    private val pendingServices = ArrayDeque<BluetoothGattService>()
    // device address -> subscribed characteristic UUIDs / negotiated MTU
    private val subscriptions = mutableMapOf<String, MutableSet<UUID>>()
    private val connectedDevices = mutableMapOf<String, BluetoothDevice>()
    private val mtuByDevice = mutableMapOf<String, Int>()

    @Volatile private var sppServerSocket: BluetoothServerSocket? = null
    @Volatile private var sppClientSocket: BluetoothSocket? = null
    @Volatile private var sppOut: OutputStream? = null
    @Volatile private var sppThread: Thread? = null
    @Volatile private var destroyed = false

    private var prevLat = Double.NaN
    private var prevLng = Double.NaN
    private var prevTimeMs = 0L
    private var speedMps = 0.0
    private var bearingDeg = 0.0
    private var tickCount = 0

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (destroyed) return
            try { tick() } catch (e: Exception) { AppLog.error("tick failed", e, TAG) }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        destroyed = false
        BluetoothGpsState.lastError = null
        startForegroundWithType(buildNotification())
        val manager = getSystemService(BluetoothManager::class.java)
        adapter = manager?.adapter
        val bt = adapter
        if (bt == null || !bt.isEnabled) {
            AppLog.warn("Bluetooth GPS start failed: Bluetooth is off", tag = TAG)
            BluetoothGpsState.lastError = "Bluetooth is off"
            BluetoothGpsState.running = false
            BluetoothGpsState.notifyChanged()
            stopSelf()
            return
        }
        renameAdapter(bt, DEVICE_NAME)
        startBlePeripheral(bt)
        startSppServer(bt)
        BluetoothGpsState.running = true
        BluetoothGpsState.notifyChanged()
        AppLog.info("Bluetooth GPS broadcasting started as $DEVICE_NAME", tag = TAG)
        handler.post(tickRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stop(this)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacks(tickRunnable)
        try { adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback) } catch (_: Exception) {}
        try { gattServer?.close() } catch (_: Exception) {}
        gattServer = null
        closeSpp()
        adapter?.let { restoreAdapterName(it) }
        BluetoothGpsState.running = false
        BluetoothGpsState.bleAdvertising = false
        BluetoothGpsState.sppListening = false
        BluetoothGpsState.connectedNames = emptyList()
        BluetoothGpsState.notifyChanged()
        super.onDestroy()
    }

    // ---------- adapter name (so the iPhone sees "FakeGPS") ----------

    private fun renameAdapter(bt: BluetoothAdapter, name: String) {
        try {
            val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
            val current = bt.name
            if (!current.isNullOrEmpty() && current != name &&
                prefs.getString(KEY_ORIGINAL_BT_NAME, null) == null
            ) {
                prefs.edit().putString(KEY_ORIGINAL_BT_NAME, current).apply()
            }
            if (current != name) bt.name = name
        } catch (e: SecurityException) {
            AppLog.error("rename adapter denied", e, TAG)
        } catch (_: Exception) {}
    }

    private fun restoreAdapterName(bt: BluetoothAdapter) {
        try {
            val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
            val original = prefs.getString(KEY_ORIGINAL_BT_NAME, null)
            if (!original.isNullOrEmpty() && bt.name == DEVICE_NAME) bt.name = original
            prefs.edit().remove(KEY_ORIGINAL_BT_NAME).apply()
        } catch (_: Exception) {}
    }

    // ---------- BLE peripheral (Location and Navigation Service) ----------

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            AppLog.info("BLE advertising started (LNS 0x1819)", tag = TAG)
            BluetoothGpsState.bleAdvertising = true
            BluetoothGpsState.notifyChanged()
        }
        override fun onStartFailure(errorCode: Int) {
            AppLog.error("BLE advertising failed, errorCode=$errorCode", tag = TAG)
            BluetoothGpsState.bleAdvertising = false
            BluetoothGpsState.lastError = "BLE advertise failed ($errorCode)"
            BluetoothGpsState.notifyChanged()
        }
    }

    private fun notifyChar(uuid: UUID): BluetoothGattCharacteristic {
        val c = BluetoothGattCharacteristic(
            uuid,
            BluetoothGattCharacteristic.PROPERTY_READ or
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        c.addDescriptor(
            BluetoothGattDescriptor(
                UUID_CCCD,
                BluetoothGattDescriptor.PERMISSION_READ or
                    BluetoothGattDescriptor.PERMISSION_WRITE
            )
        )
        return c
    }

    private fun readChar(uuid: UUID, value: ByteArray): BluetoothGattCharacteristic {
        val c = BluetoothGattCharacteristic(
            uuid,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        @Suppress("DEPRECATION") c.value = value
        return c
    }

    private fun startBlePeripheral(bt: BluetoothAdapter) {
        try {
            val manager = getSystemService(BluetoothManager::class.java) ?: return
            val server = manager.openGattServer(this, gattCallback)
            if (server == null) {
                BluetoothGpsState.lastError = "BLE GATT server unavailable"
                return
            }
            gattServer = server

            val lns = BluetoothGattService(UUID_LNS, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            // LN Feature: speed + location + elevation + heading + UTC time
            // + EHPE + HDOP + position status.
            val feature = (1 shl 0) or (1 shl 2) or (1 shl 3) or (1 shl 4) or
                (1 shl 6) or (1 shl 13) or (1 shl 15) or (1 shl 20)
            lns.addCharacteristic(
                readChar(UUID_LN_FEATURE, ByteBuffer.allocate(4)
                    .order(ByteOrder.LITTLE_ENDIAN).putInt(feature).array())
            )
            locationChar = notifyChar(UUID_LOCATION_AND_SPEED)
            navigationChar = notifyChar(UUID_NAVIGATION)
            qualityChar = notifyChar(UUID_POSITION_QUALITY)
            lns.addCharacteristic(locationChar)
            lns.addCharacteristic(navigationChar)
            lns.addCharacteristic(qualityChar)

            val info = BluetoothGattService(UUID_DEVICE_INFO, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            info.addCharacteristic(readChar(UUID_MANUFACTURER, "FakeGPS".toByteArray(Charsets.UTF_8)))
            info.addCharacteristic(readChar(UUID_MODEL, "BT GPS".toByteArray(Charsets.UTF_8)))
            info.addCharacteristic(readChar(UUID_FIRMWARE, "1.0".toByteArray(Charsets.UTF_8)))

            pendingServices.addLast(lns)
            pendingServices.addLast(info)
            addNextService()

            val advertiser = bt.bluetoothLeAdvertiser
            if (advertiser == null) {
                BluetoothGpsState.lastError = "BLE advertising not supported on this phone"
                return
            }
            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setConnectable(true)
                .setTimeout(0)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .build()
            // Service UUID in the main packet, name in the scan response:
            // both together can exceed the 31-byte advertising limit if
            // the phone's Bluetooth name is long.
            val data = AdvertiseData.Builder()
                .addServiceUuid(ParcelUuid(UUID_LNS))
                .build()
            val scanResponse = AdvertiseData.Builder()
                .setIncludeDeviceName(true)
                .build()
            advertiser.startAdvertising(settings, data, scanResponse, advertiseCallback)
        } catch (e: SecurityException) {
            BluetoothGpsState.lastError = "Bluetooth permission missing"
            AppLog.error("BLE start denied", e, TAG)
        } catch (e: Exception) {
            BluetoothGpsState.lastError = "BLE start failed: ${e.message}"
            AppLog.error("BLE start failed", e, TAG)
        }
    }

    private fun addNextService() {
        val next = pendingServices.removeFirstOrNull() ?: return
        try {
            if (gattServer?.addService(next) != true) addNextService()
        } catch (_: Exception) { addNextService() }
    }

    private fun currentPosition(): GeoPoint {
        val status = MockLocationState.status
        return if (status.isRunning) {
            GeoPoint(status.latitude, status.longitude)
        } else {
            MockLocationState.loadLastLocation(this)
        }
    }

    private val gattCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService?) {
            addNextService()
        }

        override fun onConnectionStateChange(device: BluetoothDevice?, status: Int, newState: Int) {
            if (device == null) return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connectedDevices[device.address] = device
                AppLog.info("BLE device connected: ${device.address}", tag = TAG)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                AppLog.info("BLE device disconnected: ${device.address}", tag = TAG)
                connectedDevices.remove(device.address)
                subscriptions.remove(device.address)
                mtuByDevice.remove(device.address)
            }
            publishConnectedNames()
        }

        override fun onMtuChanged(device: BluetoothDevice?, mtu: Int) {
            if (device != null) mtuByDevice[device.address] = mtu
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice?, requestId: Int,
            descriptor: BluetoothGattDescriptor?, preparedWrite: Boolean,
            responseNeeded: Boolean, offset: Int, value: ByteArray?
        ) {
            if (device != null && descriptor?.uuid == UUID_CCCD) {
                val charUuid = descriptor.characteristic?.uuid
                val enabled = value != null && value.isNotEmpty() && value[0].toInt() != 0
                val set = subscriptions.getOrPut(device.address) { mutableSetOf() }
                if (charUuid != null) {
                    if (enabled) set.add(charUuid) else set.remove(charUuid)
                    AppLog.info(
                        "BLE ${if (enabled) "subscribed" else "unsubscribed"} " +
                            "$charUuid by ${device.address}", tag = TAG)
                }
                // Push one fix immediately so the iPhone does not wait a second.
                handler.post { try { tick() } catch (_: Exception) {} }
            }
            if (responseNeeded && device != null) {
                try {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, value)
                } catch (_: Exception) {}
            }
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice?, requestId: Int, offset: Int,
            characteristic: BluetoothGattCharacteristic?
        ) {
            if (device == null || characteristic == null) return
            val pos = currentPosition()
            val value = when (characteristic.uuid) {
                UUID_LOCATION_AND_SPEED ->
                    encodeLocationAndSpeed(pos, (mtuByDevice[device.address] ?: 23) >= 27)
                UUID_NAVIGATION -> encodeNavigation()
                UUID_POSITION_QUALITY -> encodePositionQuality()
                else -> @Suppress("DEPRECATION") (characteristic.value ?: ByteArray(0))
            }
            try {
                gattServer?.sendResponse(
                    device, requestId, BluetoothGatt.GATT_SUCCESS, offset,
                    if (offset in 0 until value.size) value.copyOfRange(offset, value.size) else ByteArray(0)
                )
            } catch (_: Exception) {}
        }
    }

    private fun publishConnectedNames() {
        val names = connectedDevices.values.map { dev ->
            try { dev.name ?: dev.address } catch (_: SecurityException) { dev.address }
        }.toMutableList()
        try {
            sppClientSocket?.remoteDevice?.let { dev ->
                val n = try { dev.name ?: dev.address } catch (_: SecurityException) { dev.address }
                if (n !in names) names.add(n)
            }
        } catch (_: Exception) {}
        BluetoothGpsState.connectedNames = names
        BluetoothGpsState.notifyChanged()
    }

    // ---------- LNS characteristic encoding (little-endian, SIG spec) ----------

    /** Location and Speed 0x2A67. Full form adds elevation + UTC time. */
    private fun encodeLocationAndSpeed(pos: GeoPoint, full: Boolean): ByteArray {
        // Flags: speed(0) location(2) elevation(3) heading(4) UTC(6),
        // position status OK = 01 at bits 7-8.
        var flags = (1 shl 0) or (1 shl 2) or (1 shl 4) or (1 shl 7)
        if (full) flags = flags or (1 shl 3) or (1 shl 6)
        val buf = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(flags.toShort())
        buf.putShort((speedMps * 100).toInt().coerceIn(0, 65535).toShort()) // 0.01 m/s
        buf.putInt((pos.latitude * 1e7).toInt())   // sint32, 1e-7 degree
        buf.putInt((pos.longitude * 1e7).toInt())
        if (full) { // elevation sint24, 0.01 m -> 0 m
            buf.put(0); buf.put(0); buf.put(0)
        }
        buf.putShort(((bearingDeg % 360.0) * 100).toInt().coerceIn(0, 35999).toShort()) // 0.01 deg
        if (full) {
            val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC"))
            buf.putShort(cal.get(java.util.Calendar.YEAR).toShort())
            buf.put((cal.get(java.util.Calendar.MONTH) + 1).toByte())
            buf.put(cal.get(java.util.Calendar.DAY_OF_MONTH).toByte())
            buf.put(cal.get(java.util.Calendar.HOUR_OF_DAY).toByte())
            buf.put(cal.get(java.util.Calendar.MINUTE).toByte())
            buf.put(cal.get(java.util.Calendar.SECOND).toByte())
        }
        return buf.array().copyOf(buf.position())
    }

    /** Navigation 0x2A68: bearing + heading, position status OK. */
    private fun encodeNavigation(): ByteArray {
        val buf = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort((1 shl 3).toShort()) // position status OK at bits 3-4
        val heading = ((bearingDeg % 360.0) * 100).toInt().coerceIn(0, 35999).toShort()
        buf.putShort(heading) // bearing
        buf.putShort(heading) // heading
        return buf.array()
    }

    /** Position Quality 0x2A69: 12 beacons, EHPE 3 m, HDOP 1.0, status OK. */
    private fun encodePositionQuality(): ByteArray {
        val buf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        // Flags: beacons-in-solution(0) EHPE(3) HDOP(5), status OK bits 7-8.
        buf.putShort(((1 shl 0) or (1 shl 3) or (1 shl 5) or (1 shl 7)).toShort())
        buf.put(12)          // beacons in solution
        buf.putInt(300)      // EHPE, 0.01 m -> 3.00 m
        buf.put(5)           // HDOP, 0.2 resolution -> 1.0
        return buf.array()
    }

    private fun notifyBle(pos: GeoPoint) {
        val server = gattServer ?: return
        for ((address, device) in connectedDevices) {
            val subs = subscriptions[address] ?: continue
            val full = (mtuByDevice[address] ?: 23) >= 27
            try {
                if (UUID_LOCATION_AND_SPEED in subs) locationChar?.let {
                    @Suppress("DEPRECATION") it.value = encodeLocationAndSpeed(pos, full)
                    @Suppress("DEPRECATION") server.notifyCharacteristicChanged(device, it, false)
                }
                if (UUID_NAVIGATION in subs) navigationChar?.let {
                    @Suppress("DEPRECATION") it.value = encodeNavigation()
                    @Suppress("DEPRECATION") server.notifyCharacteristicChanged(device, it, false)
                }
                if (UUID_POSITION_QUALITY in subs) qualityChar?.let {
                    @Suppress("DEPRECATION") it.value = encodePositionQuality()
                    @Suppress("DEPRECATION") server.notifyCharacteristicChanged(device, it, false)
                }
            } catch (_: Exception) {}
        }
    }

    // ---------- Classic Bluetooth SPP + NMEA ----------

    private fun startSppServer(bt: BluetoothAdapter) {
        sppThread = Thread {
            var serverSocket: BluetoothServerSocket? = null
            try {
                serverSocket = try {
                    bt.listenUsingRfcommWithServiceRecord(DEVICE_NAME, UUID_SPP)
                } catch (_: Exception) {
                    bt.listenUsingInsecureRfcommWithServiceRecord(DEVICE_NAME, UUID_SPP)
                }
            } catch (e: SecurityException) {
                BluetoothGpsState.lastError = "Bluetooth permission missing (SPP)"
            } catch (e: Exception) {
                BluetoothGpsState.lastError = "SPP listen failed: ${e.message}"
            }
            sppServerSocket = serverSocket
            if (serverSocket != null) {
                AppLog.info("Classic Bluetooth SPP NMEA server listening", tag = TAG)
            } else {
                AppLog.error("Classic Bluetooth SPP server failed to listen", tag = TAG)
            }
            BluetoothGpsState.sppListening = serverSocket != null
            BluetoothGpsState.notifyChanged()
            while (!destroyed && serverSocket != null) {
                val client = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                try {
                    sppClientSocket?.close()
                } catch (_: Exception) {}
                sppClientSocket = client
                sppOut = try { client.outputStream } catch (_: Exception) { null }
                AppLog.info(
                    "Classic Bluetooth SPP client connected: " +
                        "${client.remoteDevice?.address}", tag = TAG)
                publishConnectedNames()
                // Keep accepting: a reconnect replaces the old client.
            }
        }.apply { isDaemon = true; name = "bt-gps-spp"; start() }
    }

    private fun closeSpp() {
        try { sppOut?.close() } catch (_: Exception) {}
        try { sppClientSocket?.close() } catch (_: Exception) {}
        try { sppServerSocket?.close() } catch (_: Exception) {}
        sppOut = null; sppClientSocket = null; sppServerSocket = null
    }

    private fun nmeaSentence(body: String): String {
        var checksum = 0
        for (c in body) checksum = checksum xor c.code
        return String.format(Locale.US, "\$%s*%02X\r\n", body, checksum)
    }

    private fun nmeaLat(lat: Double): Pair<String, String> {
        val hemi = if (lat >= 0) "N" else "S"
        val abs = kotlin.math.abs(lat)
        val deg = abs.toInt()
        val minutes = (abs - deg) * 60.0
        return String.format(Locale.US, "%02d%07.4f", deg, minutes) to hemi
    }

    private fun nmeaLng(lng: Double): Pair<String, String> {
        val hemi = if (lng >= 0) "E" else "W"
        val abs = kotlin.math.abs(lng)
        val deg = abs.toInt()
        val minutes = (abs - deg) * 60.0
        return String.format(Locale.US, "%03d%07.4f", deg, minutes) to hemi
    }

    private fun buildNmea(pos: GeoPoint): String {
        val now = Date()
        val timeFmt = SimpleDateFormat("HHmmss.00", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
        val dateFmt = SimpleDateFormat("ddMMyy", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
        val time = timeFmt.format(now)
        val date = dateFmt.format(now)
        val (latStr, latHemi) = nmeaLat(pos.latitude)
        val (lngStr, lngHemi) = nmeaLng(pos.longitude)
        val speedKnots = speedMps * 1.943844
        val speedKmh = speedMps * 3.6
        val course = String.format(Locale.US, "%05.1f", bearingDeg % 360.0)
        val sb = StringBuilder()
        sb.append(nmeaSentence(
            "GPGGA,$time,$latStr,$latHemi,$lngStr,$lngHemi,1,12,1.0,0.0,M,0.0,M,,"))
        sb.append(nmeaSentence(
            "GPRMC,$time,A,$latStr,$latHemi,$lngStr,$lngHemi," +
                String.format(Locale.US, "%05.1f", speedKnots) + ",$course,$date,,,A"))
        sb.append(nmeaSentence("GPGLL,$latStr,$latHemi,$lngStr,$lngHemi,$time,A,A"))
        sb.append(nmeaSentence("GPGSA,A,3,01,02,03,04,05,06,07,08,09,10,11,12,1.0,1.0,1.0"))
        sb.append(nmeaSentence(
            "GPGSV,3,1,12,01,45,100,40,02,60,200,42,03,30,300,38,04,75,050,44"))
        sb.append(nmeaSentence(
            "GPGSV,3,2,12,05,20,150,36,06,55,250,41,07,35,020,39,08,65,320,43"))
        sb.append(nmeaSentence(
            "GPGSV,3,3,12,09,25,080,37,10,50,180,40,11,40,270,38,12,70,130,42"))
        sb.append(nmeaSentence(
            "GPVTG,$course,T,,M," +
                String.format(Locale.US, "%05.1f", speedKnots) + ",N," +
                String.format(Locale.US, "%05.1f", speedKmh) + ",K,A"))
        return sb.toString()
    }

    private fun writeSpp(pos: GeoPoint) {
        val out = sppOut ?: return
        try {
            out.write(buildNmea(pos).toByteArray(Charsets.US_ASCII))
            out.flush()
        } catch (_: Exception) {
            // Client went away; accept loop will take the next connection.
            try { sppClientSocket?.close() } catch (_: Exception) {}
            sppOut = null; sppClientSocket = null
            publishConnectedNames()
        }
    }

    // ---------- 1 Hz broadcast tick ----------

    private fun tick() {
        val pos = currentPosition()
        val now = System.currentTimeMillis()
        if (!prevLat.isNaN() && prevTimeMs > 0) {
            val dist = haversineMeters(prevLat, prevLng, pos.latitude, pos.longitude)
            val dt = (now - prevTimeMs) / 1000.0
            if (dt > 0) {
                val instant = dist / dt
                // Teleports are not real movement: report 0 speed for jumps.
                speedMps = if (instant > 70.0) 0.0 else instant
                if (dist > 0.5) bearingDeg = bearingDegrees(prevLat, prevLng, pos.latitude, pos.longitude)
            }
        }
        prevLat = pos.latitude; prevLng = pos.longitude; prevTimeMs = now
        BluetoothGpsState.latitude = pos.latitude
        BluetoothGpsState.longitude = pos.longitude
        notifyBle(pos)
        writeSpp(pos)
        tickCount++
        if (tickCount % 5 == 0) {
            val nm = getSystemService(NotificationManager::class.java)
            try { nm?.notify(NOTIFICATION_ID, buildNotification()) } catch (_: Exception) {}
            BluetoothGpsState.notifyChanged()
        }
    }

    private fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    private fun bearingDegrees(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLng = Math.toRadians(lng2 - lng1)
        val y = sin(dLng) * cos(Math.toRadians(lat2))
        val x = cos(Math.toRadians(lat1)) * sin(Math.toRadians(lat2)) -
            sin(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * cos(dLng)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    // ---------- foreground notification ----------

    private fun startForegroundWithType(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun locString(resId: Int, vararg args: Any): String {
        val ctx = Loc.wrap(this)
        return if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    locString(R.string.bt_gps_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply { setShowBadge(false) }
            )
        }
        val openIntent = Intent(this, SettingsActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 10, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, BluetoothGpsService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this, 11, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pos = currentPosition()
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        return builder
            .setSmallIcon(R.drawable.ic_pin)
            .setContentTitle(locString(R.string.bt_gps_notification_title))
            .setContentText(
                locString(
                    R.string.notification_text,
                    MockLocationState.formatCoord(pos.latitude),
                    MockLocationState.formatCoord(pos.longitude)
                )
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_pause),
                    locString(R.string.action_stop), stopPending
                ).build()
            )
            .build()
    }
}
