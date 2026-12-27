package bike.phone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter

/** Watches, without touching, the link Samsung's app holds to the everyday watch. */
@SuppressLint("MissingPermission")
class NewerWatch(private val context: Context) {
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val prefs = context.getSharedPreferences("bridge", Context.MODE_PRIVATE)
    private var headset: BluetoothProfile? = null
    var connected: Boolean? = null; private set

    val address get() = prefs.getString("newer", null)
    val name get() = prefs.getString("newerName", null)

    fun choose(device: BluetoothDevice) {
        prefs.edit().putString("newer", device.address).putString("newerName", device.name ?: device.address).apply()
        connected = null
        poll()
    }

    fun bonded(): List<BluetoothDevice> = manager.adapter?.bondedDevices?.toList().orEmpty()

    private val acl = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            @Suppress("DEPRECATION")
            val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
            if (d.address != address) return
            // One transport of two may drop while the other holds, so record which.
            set(i.action == BluetoothDevice.ACTION_ACL_CONNECTED, "system",
                i.getIntExtra("android.bluetooth.device.extra.TRANSPORT", -1))
        }
    }

    fun start() {
        context.registerReceiver(acl, IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }, Context.RECEIVER_EXPORTED)
        manager.adapter?.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) { headset = proxy; poll() }
            override fun onServiceDisconnected(profile: Int) { headset = null }
        }, BluetoothProfile.HEADSET)
    }

    fun stop() {
        context.unregisterReceiver(acl)
        headset?.let { manager.adapter?.closeProfileProxy(BluetoothProfile.HEADSET, it) }
    }

    /** Can prove "connected", but absence from these lists proves nothing. */
    fun poll() {
        val a = address ?: return
        val seen = manager.getConnectedDevices(BluetoothProfile.GATT).any { it.address == a } ||
            headset?.connectedDevices?.any { it.address == a } == true
        if (seen && connected != true) set(true, "poll", -1)
    }

    private fun set(now: Boolean, how: String, transport: Int) {
        connected = now
        Events.add(if (now) "newer_up" else "newer_down", "how" to how, "transport" to transport)
    }
}
