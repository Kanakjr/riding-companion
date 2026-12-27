package bike.phone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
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

/**
 * Our own BLE service on the phone. Only the device that subscribes to it is treated as the
 * handlebar watch; other links (the everyday watch) are ignored.
 */
@SuppressLint("MissingPermission")
class GattServer(private val context: Context, private val onMsg: (Msg) -> Unit,
                 private val onLink: (Boolean, String) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private var server: BluetoothGattServer? = null
    private var toWatch: BluetoothGattCharacteristic? = null
    private val rx = Reassembler()
    private val queue = ArrayDeque<ByteArray>()
    private val slow = ArrayDeque<Msg>()      // map pieces, sent one at a time when nothing else waits
    val slowLeft get() = slow.size
    private var sending = false
    private var sendingSince = 0L
    private var slowAt = 0L
    private val mtus = HashMap<String, Int>()
    var advertising = false; private set
    private val power = context.getSystemService(android.os.PowerManager::class.java)
        .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "bike:linking").apply { setReferenceCounted(false) }
    var watch: BluetoothDevice? = null; private set
    var problem = ""; private set

    fun open(): Boolean {
        if (server != null) return true
        if (manager.adapter?.isEnabled != true) { problem = "Bluetooth is off"; return false }
        val s = manager.openGattServer(context, callback) ?: run { problem = "No GATT server"; return false }
        val service = BluetoothGattService(Ble.SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val notify = BluetoothGattCharacteristic(Ble.TO_WATCH, BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ)
        notify.addDescriptor(BluetoothGattDescriptor(Ble.CCCD,
            BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
        service.addCharacteristic(notify)
        service.addCharacteristic(BluetoothGattCharacteristic(Ble.TO_PHONE,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE, BluetoothGattCharacteristic.PERMISSION_WRITE))
        toWatch = notify
        server = s
        s.addService(service)   // advertising starts in onServiceAdded
        return true
    }

    fun close() {
        stopAdvertising()
        server?.close()
        server = null
        lost("closed")
    }

    fun advertise() {
        val adv = manager.adapter?.bluetoothLeAdvertiser ?: run { problem = "Cannot advertise"; return }
        stopAdvertising()
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)      // four times a second; the watch listens all the time
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true).setTimeout(0).build()
        val data = AdvertiseData.Builder().addServiceUuid(ParcelUuid(Ble.SERVICE))
            .setIncludeDeviceName(false).build()
        adv.startAdvertising(settings, data, advertiseCallback)
        advertising = true
    }

    private fun stopAdvertising() {
        if (!advertising) return
        advertising = false
        manager.adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback)
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) { handler.post { problem = "" } }
        override fun onStartFailure(errorCode: Int) { handler.post { problem = "Advertising failed $errorCode" } }
    }

    private fun lost(why: String) {
        if (watch == null) return
        watch = null
        slow.clear()
        queue.clear(); rx.reset(); sending = false
        onLink(false, why)
        if (server != null) advertise()
    }

    /** The watch went quiet: forget it so it can subscribe again. */
    fun silent() {
        val w = watch ?: return
        server?.cancelConnection(w)
        lost("silent")
    }

    private val callback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) { handler.post { advertise() } }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            power.acquire(15_000)      // the phone may be asleep; stay up until the watch has linked
            handler.post {
                if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    mtus.remove(device.address)
                    if (device.address == watch?.address) lost("disconnected $status")
                }
                // Advertising stops when something connects, so always start it again.
                if (server != null && watch == null) advertise()
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) { handler.post { mtus[device.address] = mtu } }

        override fun onDescriptorWriteRequest(device: BluetoothDevice, requestId: Int, d: BluetoothGattDescriptor,
                                              preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) {
            handler.post {
                if (responseNeeded) server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
                if (d.uuid != Ble.CCCD) return@post
                if (value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)) {
                    watch = device
                    queue.clear(); rx.reset(); sending = false
                    stopAdvertising()          // nobody else to find
                    onLink(true, "subscribed")
                } else if (device.address == watch?.address) lost("unsubscribed")
            }
        }

        override fun onCharacteristicWriteRequest(device: BluetoothDevice, requestId: Int, c: BluetoothGattCharacteristic,
                                                  preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) {
            val copy = value.copyOf()
            handler.post {
                if (responseNeeded) server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
                if (c.uuid == Ble.TO_PHONE && device.address == watch?.address) rx.add(copy)?.let(onMsg)
            }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            handler.post { if (device.address == watch?.address) { sending = false; pump() } }
        }
    }

    fun send(msg: Msg) {
        val w = watch ?: return
        if (queue.size > 200) return
        queue.addAll(Frames.split(msg, mtus[w.address] ?: 23))
        pump()
    }

    /** Told by the watch: after we reopen, the agreed size is not announced again. */
    fun packetSize(n: Int) { watch?.let { if (n in 23..517) mtus[it.address] = n } }

    /** Replaces any older map still waiting. */
    fun sendSlow(messages: List<Msg>) {
        slow.clear()
        if (watch == null) return
        slow.addAll(messages)
        pump()
    }

    private fun pump() {
        val now = SystemClock.elapsedRealtime()
        if (sending && now - sendingSince < 2_000) return
        val w = watch ?: return
        val s = server ?: return
        val c = toWatch ?: return
        if (queue.isEmpty() && slow.isNotEmpty() && now - slowAt < 80) {      // leave air for replies and turns
            handler.postDelayed({ pump() }, 80); return
        }
        if (queue.isEmpty()) slow.removeFirstOrNull()?.let { slowAt = now; queue.addAll(Frames.split(it, mtus[w.address] ?: 23)) }
        val data = queue.firstOrNull() ?: return
        val ok = if (Build.VERSION.SDK_INT >= 33) s.notifyCharacteristicChanged(w, c, false, data) == 0
        else @Suppress("DEPRECATION") { c.value = data; s.notifyCharacteristicChanged(w, c, false) }
        if (ok) { queue.removeFirst(); sending = true; sendingSince = now }
        else handler.postDelayed({ pump() }, 100)
    }
}
