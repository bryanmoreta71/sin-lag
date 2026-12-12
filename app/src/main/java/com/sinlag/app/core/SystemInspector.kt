package com.sinlag.app.core

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings
import android.view.Display
import com.sinlag.app.engine.NativeEngine

data class Snapshot(
    val ramTotal: Long,
    val ramAvail: Long,
    val lowMemory: Boolean,
    val swapTotal: Long,
    val swapFree: Long,
    val storageTotal: Long,
    val storageFree: Long,
    val thermalStatus: Int,
    val powerSave: Boolean,
    val batteryTemp: Float,
    val batteryLevel: Int,
    val animScale: Float,
    val alwaysFinish: Boolean,
    val refreshNow: Float,
    val refreshMax: Float,
    val cores: Int,
    val curFreqsKhz: List<Int>,
    val maxFreqsKhz: List<Int>,
) {
    val ramUsedFraction: Float get() = if (ramTotal > 0) 1f - ramAvail.toFloat() / ramTotal else 0f
    val storageUsedFraction: Float get() = if (storageTotal > 0) 1f - storageFree.toFloat() / storageTotal else 0f
    val storageFreePct: Float get() = if (storageTotal > 0) storageFree * 100f / storageTotal else 100f
    val ramAvailPct: Float get() = if (ramTotal > 0) ramAvail * 100f / ramTotal else 100f
    val maxCpuMhz: Int get() = (maxFreqsKhz.maxOrNull() ?: 0) / 1000
}

enum class Severity { CRITICAL, WARNING, INFO }

enum class FixAction(val label: String) {
    CLEAN_STORAGE("Limpiar"),
    KILL_BG("Liberar RAM"),
    BATTERY_SAVER_SETTINGS("Abrir ajustes"),
    ANIMATIONS("Acelerar"),
    ALWAYS_FINISH("Desactivar"),
    REFRESH_RATE("Forzar Hz"),
    TRIM_CACHES("Limpiar cachés"),
}

data class Issue(
    val severity: Severity,
    val title: String,
    val detail: String,
    val action: FixAction?,
)

class SystemInspector(private val ctx: Context) {

    fun snapshot(): Snapshot {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val mem = runCatching { NativeEngine.memInfo() }.getOrDefault(LongArray(5))

        val stat = StatFs(Environment.getDataDirectory().path)
        val pm = ctx.getSystemService(PowerManager::class.java)
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) pm.currentThermalStatus else 0

        val battery = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temp = (battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val level = battery?.let {
            val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val s = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (l >= 0 && s > 0) l * 100 / s else -1
        } ?: -1

        val cr = ctx.contentResolver
        val anim = maxOf(
            Settings.Global.getFloat(cr, Settings.Global.ANIMATOR_DURATION_SCALE, 1f),
            Settings.Global.getFloat(cr, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f),
            Settings.Global.getFloat(cr, Settings.Global.WINDOW_ANIMATION_SCALE, 1f),
        )
        val alwaysFinish = Settings.Global.getInt(cr, Settings.Global.ALWAYS_FINISH_ACTIVITIES, 0) == 1

        val display = ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val refreshNow = display?.refreshRate ?: 60f
        val refreshMax = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: refreshNow

        val cpu = runCatching { NativeEngine.cpuInfo() }.getOrDefault(intArrayOf(1, 0, 0))
        val n = cpu[0]

        return Snapshot(
            ramTotal = mi.totalMem,
            ramAvail = mi.availMem,
            lowMemory = mi.lowMemory,
            swapTotal = mem[3] * 1024,
            swapFree = mem[4] * 1024,
            storageTotal = stat.totalBytes,
            storageFree = stat.availableBytes,
            thermalStatus = thermal,
            powerSave = pm.isPowerSaveMode,
            batteryTemp = temp,
            batteryLevel = level,
            animScale = anim,
            alwaysFinish = alwaysFinish,
            refreshNow = refreshNow,
            refreshMax = refreshMax,
            cores = n,
            curFreqsKhz = (1..n).map { cpu[it] },
            maxFreqsKhz = (1..n).map { cpu[n + it] },
        )
    }

    /** Busca las causas reales de lag más comunes. */
    fun issues(s: Snapshot): List<Issue> {
        val list = mutableListOf<Issue>()

        if (s.storageFreePct < 10f) {
            list += Issue(
                Severity.CRITICAL,
                "Almacenamiento casi lleno (${s.storageFreePct.toInt()}% libre)",
                "Con menos del 10% libre Android se vuelve muy lento y los videos de Instagram " +
                    "no tienen dónde guardar el búfer. Es la causa nº1 de lag.",
                FixAction.CLEAN_STORAGE,
            )
        } else if (s.storageFreePct < 20f) {
            list += Issue(
                Severity.WARNING,
                "Poco espacio libre (${s.storageFreePct.toInt()}%)",
                "Libera espacio para que el sistema y la caché de video funcionen con holgura.",
                FixAction.CLEAN_STORAGE,
            )
        }

        if (s.lowMemory || s.ramAvailPct < 15f) {
            list += Issue(
                Severity.CRITICAL,
                "RAM saturada (${s.ramAvailPct.toInt()}% libre)",
                "Hay demasiadas apps en memoria. El sistema pasa el tiempo cerrando y reabriendo procesos.",
                FixAction.KILL_BG,
            )
        } else if (s.ramAvailPct < 25f) {
            list += Issue(Severity.WARNING, "RAM justa (${s.ramAvailPct.toInt()}% libre)",
                "Cerrar apps en segundo plano ayudará.", FixAction.KILL_BG)
        }

        if (s.powerSave) {
            list += Issue(
                Severity.CRITICAL,
                "Ahorro de batería ACTIVADO",
                "Este modo limita la CPU, la tasa de refresco y la reproducción de video. " +
                    "Desactívalo si quieres fluidez.",
                FixAction.BATTERY_SAVER_SETTINGS,
            )
        }

        if (s.thermalStatus >= 2 /* THERMAL_STATUS_MODERATE */ || s.batteryTemp >= 42f) {
            list += Issue(
                Severity.CRITICAL,
                "Teléfono caliente (${s.batteryTemp.toInt()} °C)",
                "Con calor el sistema baja la velocidad de la CPU (thermal throttling). Quita la funda, " +
                    "no lo uses mientras carga y déjalo enfriar.",
                null,
            )
        } else if (s.batteryTemp >= 38f) {
            list += Issue(Severity.WARNING, "Temperatura alta (${s.batteryTemp.toInt()} °C)",
                "Puede empezar a bajar el rendimiento.", null)
        }

        if (s.alwaysFinish) {
            list += Issue(
                Severity.CRITICAL,
                "\"No conservar actividades\" está activo",
                "Esta opción de desarrollador destruye cada app al salir de ella: todo recarga desde cero.",
                FixAction.ALWAYS_FINISH,
            )
        }

        if (s.animScale > 0.5f) {
            list += Issue(
                Severity.INFO,
                "Animaciones a ${s.animScale}x",
                "Reducirlas a 0.5x hace que abrir y cambiar de apps se sienta el doble de rápido.",
                FixAction.ANIMATIONS,
            )
        }

        if (s.refreshMax > s.refreshNow + 1f) {
            list += Issue(
                Severity.INFO,
                "Pantalla a ${s.refreshNow.toInt()} Hz (soporta ${s.refreshMax.toInt()} Hz)",
                "Forzar la tasa máxima hace que el desplazamiento se vea mucho más suave.",
                FixAction.REFRESH_RATE,
            )
        }

        list += Issue(
            Severity.INFO,
            "Caché de apps (Instagram, TikTok, Chrome…)",
            "Instagram acumula cientos de MB de caché de video corrupta o fragmentada. " +
                "Limpiarla (sin cerrar sesión) suele arreglar videos trabados.",
            FixAction.TRIM_CACHES,
        )

        return list.sortedBy { it.severity.ordinal }
    }
}
