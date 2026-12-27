package bike.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** After a restart or an update the link comes back without opening the app. The map still needs it opened once. */
class Boot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (c.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        Ride.init(c)
        try { c.startForegroundService(Intent(c, BridgeService::class.java)); Events.add("auto_start", "by" to i.action?.substringAfterLast('.')) }
        catch (e: Exception) { Events.add("auto_start_failed", "error" to e.toString()) }
    }
}
