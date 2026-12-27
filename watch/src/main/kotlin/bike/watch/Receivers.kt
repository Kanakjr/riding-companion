package bike.watch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.SystemClock

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Journal.init(context)
        val alive = context.getSharedPreferences("alive", Context.MODE_PRIVATE)
        val battery = context.getSystemService(BatteryManager::class.java)
        Journal.add("boot",
            "lastAlive" to alive.getLong("at", 0).takeIf { it > 0 },
            "lastLevel" to alive.getInt("level", -1).takeIf { it >= 0 },
            "level" to battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
            "charging" to battery.isCharging,
            "uptimeS" to SystemClock.elapsedRealtime() / 1000)
        LinkService.start(context, booted = true)
    }
}

class ManifestPowerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_POWER_CONNECTED) return
        Journal.init(context)
        Journal.add("manifest_power_broadcast")
    }
}
