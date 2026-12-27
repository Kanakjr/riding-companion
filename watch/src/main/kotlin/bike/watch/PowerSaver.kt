package bike.watch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings

/**
 * The watch's own power saving while the bike is off. Android gives apps no button for it, so it needs one permission
 * given once over adb (README). Without it we still sleep, only less deeply. Android turns the mode off when power returns.
 */
object PowerSaver {
    private fun prefs(c: Context) = c.getSharedPreferences("saver", Context.MODE_PRIVATE)
    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
    private fun active(c: Context) = c.getSystemService(PowerManager::class.java).isPowerSaveMode

    fun on(c: Context) {
        if (!allowed(c) || active(c)) return
        prefs(c).edit().putBoolean("ours", true).commit()
        set(c, 1)
    }

    /** Only what we turned on ourselves; the rider's own choice stays. */
    fun off(c: Context) {
        if (!prefs(c).getBoolean("ours", false)) return
        prefs(c).edit().putBoolean("ours", false).commit()
        if (allowed(c) && active(c)) set(c, 0)
    }

    private fun set(c: Context, v: Int) = try { Settings.Global.putInt(c.contentResolver, "low_power", v); Unit }
        catch (e: Exception) { Journal.add("saver_error", "error" to e.toString()) }
}
