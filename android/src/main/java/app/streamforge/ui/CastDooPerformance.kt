package app.streamforge.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.io.File

/**
 * Decides once per process whether the device is strong enough for the heavier animations.
 * AnTuTu cannot be read from inside an app, so this uses the same things that drive it:
 * memory, core count, the CPU's top clock and Android's own media performance class.
 * Phones under about 8 GB of RAM, or with "remove animations" turned on, get the plain UI.
 */
object CastDooPerformance {
    @Volatile
    private var cached: Boolean? = null

    fun animationsEnabled(context: Context): Boolean {
        val appContext = context.applicationContext
        if (isThermallyConstrained(appContext)) return false
        cached?.let { return it }
        val result = runCatching { compute(appContext) }.getOrDefault(false)
        cached = result
        return result
    }

    private fun isThermallyConstrained(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching {
            power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
        }.getOrDefault(false)
    }

    private fun compute(context: Context): Boolean {
        val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        if (scale <= 0f) return false
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        if (manager.isLowRamDevice) return false
        val memory = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
        val ramGb = memory.totalMem / 1073741824.0
        // Phones sold as 8 GB report roughly 7.3 to 7.9 GB.
        if (ramGb < 7.0) return false
        val cores = Runtime.getRuntime().availableProcessors()
        if (cores < 8) return false
        val performanceClass = if (Build.VERSION.SDK_INT >= 31) Build.VERSION.MEDIA_PERFORMANCE_CLASS else 0
        val topClockKhz = maxCpuClockKhz()
        return performanceClass >= 31 || topClockKhz >= 2_400_000 || (topClockKhz == 0L && Build.VERSION.SDK_INT >= 31)
    }

    private fun maxCpuClockKhz(): Long = runCatching {
        File("/sys/devices/system/cpu").listFiles { f -> f.name.matches(Regex("cpu\\d+")) }.orEmpty()
            .mapNotNull { File(it, "cpufreq/cpuinfo_max_freq").takeIf { f -> f.canRead() }?.readText()?.trim()?.toLongOrNull() }
            .maxOrNull() ?: 0L
    }.getOrDefault(0L)
}
