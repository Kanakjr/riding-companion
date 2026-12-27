package bike.watch

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import bike.shared.Ble
import bike.shared.Frames
import bike.shared.Msg
import bike.shared.Reassembler

/** Finds the phone by our service UUID (never by address: the phone's changes) and stays linked. */
@SuppressLint("MissingPermission")
class BleClient(private val context: Context, private val onMsg: (Msg) -> Unit, private val onReady: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val adapter = context.getSystemService(BluetoothManager::class.java).adapter
    private var gatt: BluetoothGatt? = null
    private var toPhone: BluetoothGattCharacteristic? = null
    private val rx = Reassembler()
    private val queue = ArrayDeque<ByteArray>()
    private var writing = false
    private var writingSince = 0L
    private var closing: BluetoothGatt? = null
    private var failures = 0               // set-ups in a row that never finished
    private var resumeAt = 0L
    var mtu = 23; private set
    private var scanning = false
    private var running = false
    private var lastHeard = 0L
    private var scanStarted = 0L
    private val scanStarts = ArrayDeque<Long>()
    var ready = false; private set

    private val watchdog = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.elapsedRealtime()
            when {
                adapter?.isEnabled != true -> { if (gatt != null || scanning) reset("bluetooth off"); status("Bluetooth off") }
                gatt != null && ready && now - lastHeard > 6_000 -> drop("silent")
                // A write that never finishes would block every reply after it.
                gatt != null && ready && writing && now - writingSince > 4_000 -> drop("write stuck")
                gatt != null && !ready && now - lastHeard > 10_000 -> drop("setup timeout")
                // Android quietly downgrades very long scans, so renew them.
                gatt == null && scanning && now - scanStarted > 20 * 60_000 -> { stopScan(); scan() }
                gatt == null && !scanning && closing == null && now >= resumeAt -> scan()
            }
            handler.postDelayed(this, 1_000)
        }
    }

    fun start() {
        if (running) return
        running = true
        handler.post(watchdog)
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        reset("stopped")
        try { closing?.close() } catch (_: Exception) {}
        closing = null
    }

    private fun status(s: String) { if (State.link != s) { State.link = s; State.changed() } }

    private fun scan() {
        val scanner = adapter?.bluetoothLeScanner ?: return
        val now = SystemClock.elapsedRealtime()
        while (scanStarts.isNotEmpty() && now - scanStarts.first() > 30_000) scanStarts.removeFirst()
        if (scanStarts.size >= 4) return   // Android blocks apps that start scans too often.
        scanStarts.addLast(now)
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(Ble.SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            scanner.startScan(listOf(filter), settings, scanCallback)
            scanning = true
            scanStarted = now
            status("searching")
        } catch (e: SecurityException) {
            status("no permission")
        }
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        try { adapter?.bluetoothLeScanner?.stopScan(scanCallback) } catch (_: Exception) {}
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handler.post { if (running && scanning && gatt == null) connect(result.device, result.rssi) }
        }
        override fun onScanFailed(errorCode: Int) {
            handler.post { scanning = false; Journal.add("scan_failed", "code" to errorCode) }
        }
    }

    private fun connect(device: BluetoothDevice, rssi: Int) {
        stopScan()
        Journal.add("seen_phone", "rssi" to rssi)
        lastHeard = SystemClock.elapsedRealtime()
        status("connecting")
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE,
            BluetoothDevice.PHY_LE_1M_MASK, handler)
    }

    private fun drop(why: String) {
        Journal.add("watch_drop", "why" to why)
        val old = gatt
        if (why == "setup timeout") failures++
        gatt = null
        reset(why)
        // Wait for the radio link to really close. Reconnecting sooner lands on the same dead link;
        // after a failed set-up, stay away long enough for both sides to let go of it.
        closing = old
        old?.disconnect()
        if (why.startsWith("disconnected")) closed() else handler.postDelayed({ if (closing === old) closed() }, 2_000)
    }

    private fun closed() {
        try { closing?.close() } catch (_: Exception) {}
        closing = null
        resumeAt = SystemClock.elapsedRealtime() + if (failures > 0) 7_000 else 300
        handler.postDelayed({ if (running && gatt == null && !scanning && closing == null && SystemClock.elapsedRealtime() >= resumeAt) scan() }, if (failures > 0) 7_050 else 350)
    }

    private fun reset(why: String) {
        stopScan()
        gatt?.let { try { it.disconnect(); it.close() } catch (_: Exception) {} }
        gatt = null; toPhone = null; ready = false; writing = false; mtu = 23
        queue.clear(); rx.reset()
        status(why)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g === closing && newState == BluetoothProfile.STATE_DISCONNECTED) return closed()
            if (g != gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)   // a turn must arrive at once
                if (!g.requestMtu(Ble.MTU)) g.discoverServices()
            } else {
                drop("disconnected $status")
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, m: Int, status: Int) {
            if (g != gatt) return
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = m
            if (!ready) g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g != gatt) return
            val service = g.getService(Ble.SERVICE) ?: return drop("no service")
            val notify = service.getCharacteristic(Ble.TO_WATCH) ?: return drop("no characteristic")
            toPhone = service.getCharacteristic(Ble.TO_PHONE) ?: return drop("no characteristic")
            g.setCharacteristicNotification(notify, true)
            val cccd = notify.getDescriptor(Ble.CCCD) ?: return drop("no descriptor")
            val on = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(cccd, on)
            else @Suppress("DEPRECATION") { cccd.value = on; g.writeDescriptor(cccd) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (g != gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) return drop("subscribe failed $status")
            ready = true; failures = 0
            lastHeard = SystemClock.elapsedRealtime()
            status("linked")
            fast = true; busyAt = lastHeard
            onReady()
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (g != gatt) return
            writing = false
            pump()
        }

        // Android 13+ calls this one.
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (g == gatt) received(value)
        }

        @Deprecated("Android 12 and older")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            if (g == gatt && Build.VERSION.SDK_INT < 33) received(c.value)
        }
    }

    private var fast = false
    private var busyAt = 0L

    /** Full radio speed only while linking and for maps; a turn needs a twentieth of a second either way. */
    fun busy(map: Boolean) {
        val g = gatt ?: return
        if (!ready) return
        val now = SystemClock.elapsedRealtime()
        if (map) busyAt = now
        val want = now - busyAt < 5_000
        if (want == fast) return
        fast = want
        g.requestConnectionPriority(if (want) BluetoothGatt.CONNECTION_PRIORITY_HIGH else BluetoothGatt.CONNECTION_PRIORITY_BALANCED)
    }

    private fun received(packet: ByteArray) {
        lastHeard = SystemClock.elapsedRealtime()
        rx.add(packet)?.let(onMsg)
    }

    fun send(msg: Msg) {
        if (!ready) return
        queue.addAll(Frames.split(msg, mtu))
        pump()
    }

    private fun pump() {
        if (writing || queue.isEmpty()) return
        val g = gatt ?: return
        val c = toPhone ?: return
        val data = queue.first()
        // No receipt needed: log lines have their own, and a lost receipt once blocked the link for good.
        val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val ok = if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, data, type) == 0
        else @Suppress("DEPRECATION") { c.writeType = type; c.value = data; g.writeCharacteristic(c) }
        if (ok) { writing = true; writingSince = SystemClock.elapsedRealtime(); queue.removeFirst() } else handler.postDelayed({ pump() }, 100)
    }
}
