package com.sinlag.app.core

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.view.Display
import java.util.Locale

data class BgApp(val pkg: String, val label: String, val restricted: Boolean)

/**
 * Todas las acciones que realmente cambian el sistema.
 *
 * Nivel 1 (sin permisos especiales): cerrar procesos en segundo plano.
 * Nivel 2 (permiso WRITE_SECURE_SETTINGS vía ADB): animaciones y ajustes globales.
 * Nivel 3 (Shizuku = privilegios de ADB): caché de todas las apps, compilación,
 *          TRIM, tasa de refresco, restricción de apps en segundo plano…
 */
class Optimizer(private val ctx: Context) {

    private val am = ctx.getSystemService(ActivityManager::class.java)

    fun canWriteSecure(): Boolean =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun availRam(): Long = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem

    private fun freeStorage(): Long = StatFs(Environment.getDataDirectory().path).availableBytes

    /** Paquetes que NO conviene cerrar: launcher y teclado (si no, todo tarda en volver). */
    private fun protectedPackages(): Set<String> {
        val set = mutableSetOf(ctx.packageName, Shell.SHIZUKU_PACKAGE)
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        ctx.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.let { set += it }
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')?.let { set += it }
        return set
    }

    // ---------------- Nivel 1 ----------------

    /** Cierra los procesos en segundo plano de todas las apps. Devuelve (apps, bytes liberados). */
    fun killBackground(): Pair<Int, Long> {
        val before = availRam()
        val skip = protectedPackages()
        var count = 0
        @Suppress("DEPRECATION")
        for (ai in ctx.packageManager.getInstalledApplications(0)) {
            if (ai.packageName in skip) continue
            runCatching { am.killBackgroundProcesses(ai.packageName) }.onSuccess { count++ }
        }
        Thread.sleep(1200)
        return count to (availRam() - before).coerceAtLeast(0)
    }

    fun clearOwnCache() {
        runCatching { ctx.cacheDir.deleteRecursively() }
    }

    // ---------------- Ajustes ----------------

    private fun putGlobal(key: String, value: String): Boolean {
        if (canWriteSecure()) {
            if (runCatching { Settings.Global.putString(ctx.contentResolver, key, value) }.getOrDefault(false)) return true
        }
        return Shell.hasPermission() && Shell.run("settings put global $key $value").ok
    }

    private fun putSystem(key: String, value: String?): Boolean {
        if (Shell.hasPermission()) {
            val cmd = if (value == null) "settings delete system $key" else "settings put system $key $value"
            return Shell.run(cmd).ok
        }
        if (canWriteSecure() && value != null) {
            return runCatching { Settings.System.putString(ctx.contentResolver, key, value) }.getOrDefault(false)
        }
        return false
    }

    fun setAnimationScale(scale: Float): Boolean {
        val v = String.format(Locale.US, "%.1f", scale)
        return listOf(
            Settings.Global.WINDOW_ANIMATION_SCALE,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
            Settings.Global.ANIMATOR_DURATION_SCALE,
        ).all { putGlobal(it, v) }
    }

    fun disableAlwaysFinish(): Boolean = putGlobal(Settings.Global.ALWAYS_FINISH_ACTIVITIES, "0")

    private fun maxRefreshRate(): Float {
        val d = ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        return d?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 60f
    }

    fun forceMaxRefresh(): Pair<Boolean, Float> {
        val max = maxRefreshRate()
        val v = String.format(Locale.US, "%.1f", max)
        val ok = putSystem("peak_refresh_rate", v) and putSystem("min_refresh_rate", v)
        return ok to max
    }

    fun setBackgroundScans(enabled: Boolean): Boolean {
        val v = if (enabled) "1" else "0"
        return putGlobal("wifi_scan_always_enabled", v) and putGlobal("ble_scan_always_enabled", v)
    }

    // ---------------- Nivel 3 (Shizuku) ----------------

    /** Se concede a sí misma WRITE_SECURE_SETTINGS usando Shizuku. */
    fun selfGrantSecureSettings(): Boolean {
        if (canWriteSecure()) return true
        return Shell.run("pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS").ok
    }

    /** Borra la caché de TODAS las apps (incluida Instagram) sin cerrar sesión. Devuelve bytes liberados. */
    fun trimAllCaches(): Pair<Shell.Result, Long> {
        val before = freeStorage()
        val r = Shell.run("pm trim-caches 999G")
        Thread.sleep(500)
        return r to (freeStorage() - before).coerceAtLeast(0)
    }

    fun killAll(): Shell.Result = Shell.run("am kill-all")

    /** Ejecuta el mantenimiento del almacenamiento (incluye fstrim): mejora la velocidad de escritura. */
    fun storageMaintenance(): Shell.Result = Shell.run("sm idle-maint run")

    /** Compila las apps con el perfil optimizado (lo que Android hace de noche, pero ahora). Tarda minutos. */
    fun compileApps(): Shell.Result = Shell.run("cmd package bg-dexopt-job")

    fun setFixedPerformance(enabled: Boolean): Shell.Result =
        Shell.run("cmd power set-fixed-performance-mode-enabled $enabled")

    fun loadUserApps(): List<BgApp> {
        val pm = ctx.packageManager
        val skip = protectedPackages()
        @Suppress("DEPRECATION")
        val apps = pm.getInstalledApplications(0)
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName !in skip }
        if (apps.isEmpty()) return emptyList()

        val script = apps.joinToString("; ") {
            "echo \"${it.packageName}|\$(cmd appops get ${it.packageName} RUN_ANY_IN_BACKGROUND)\""
        }
        val out = Shell.run(script).out
        val restricted = out.lineSequence()
            .filter { it.contains("|") && it.contains("ignore") }
            .map { it.substringBefore('|') }
            .toSet()

        return apps.map {
            BgApp(it.packageName, it.loadLabel(pm).toString(), it.packageName in restricted)
        }.sortedWith(compareByDescending<BgApp> { it.restricted }.thenBy { it.label.lowercase() })
    }

    fun setBackgroundRestricted(pkg: String, restricted: Boolean): Boolean {
        val mode = if (restricted) "ignore" else "allow"
        val r = Shell.run("cmd appops set $pkg RUN_ANY_IN_BACKGROUND $mode")
        if (restricted) Shell.run("am kill $pkg")
        return r.ok
    }

    fun restoreDefaults(): List<String> {
        val log = mutableListOf<String>()
        log += if (setAnimationScale(1f)) "✓ Animaciones a 1x" else "✗ No se pudieron restaurar las animaciones"
        if (Shell.hasPermission()) {
            putSystem("peak_refresh_rate", null)
            putSystem("min_refresh_rate", null)
            log += "✓ Tasa de refresco en automático"
            setBackgroundScans(true)
            log += "✓ Búsqueda de Wi-Fi/Bluetooth en segundo plano restaurada"
            setFixedPerformance(false)
            log += "✓ Modo rendimiento fijo desactivado"
            val apps = loadUserApps().filter { it.restricted }
            apps.forEach { setBackgroundRestricted(it.pkg, false) }
            if (apps.isNotEmpty()) log += "✓ ${apps.size} apps vuelven a poder ejecutarse en segundo plano"
        }
        return log
    }

    // ---------------- Combinados ----------------

    /** Lo que hace el botón "OPTIMIZAR AHORA". */
    fun optimizeAll(log: (String) -> Unit) {
        log("▶ Cerrando procesos en segundo plano…")
        val (n, freed) = killBackground()
        log("✓ $n apps revisadas · ${fmtBytes(freed)} de RAM liberada")
        clearOwnCache()

        val shell = Shell.hasPermission()
        if (shell) {
            if (selfGrantSecureSettings()) log("✓ Permiso de ajustes avanzados concedido")

            log("▶ Limpiando la caché de TODAS las apps (Instagram incluida)…")
            val (r, cache) = trimAllCaches()
            log(if (r.ok) "✓ Caché liberada: ${fmtBytes(cache)}" else "✗ trim-caches: ${r.out}")

            log("▶ Cerrando todos los procesos en caché…")
            log(if (killAll().ok) "✓ Procesos en caché cerrados" else "✗ No se pudo ejecutar kill-all")

            log(if (setBackgroundScans(false)) "✓ Búsqueda constante de Wi-Fi/Bluetooth desactivada" else "✗ Escaneo en segundo plano: sin cambios")

            val (okHz, hz) = forceMaxRefresh()
            log(if (okHz) "✓ Pantalla fijada a ${hz.toInt()} Hz" else "✗ Este teléfono no permite fijar los Hz")

            log("▶ Mantenimiento del almacenamiento (TRIM)…")
            val m = storageMaintenance()
            log(if (m.ok) "✓ TRIM completado" else "✗ TRIM: ${m.out.take(120)}")
        } else {
            log("ℹ Activa Shizuku (pestaña Avanzado) para limpiar la caché de todas las apps, TRIM y más.")
        }

        if (canWriteSecure() || shell) {
            log(if (setAnimationScale(0.5f)) "✓ Animaciones a 0.5x (todo se siente el doble de rápido)" else "✗ Animaciones sin cambios")
            if (disableAlwaysFinish()) log("✓ \"No conservar actividades\" desactivado")
        } else {
            log("ℹ Para acelerar animaciones da el permiso ADB o activa Shizuku (pestaña Avanzado).")
        }
        log("✔ Optimización terminada")
    }

    /** Para el botón de Ajustes rápidos. */
    fun quickBoost(): String {
        val (_, freed) = killBackground()
        var msg = "Sin Lag: ${fmtBytes(freed)} de RAM liberada"
        if (Shell.hasPermission()) {
            killAll()
            val (_, cache) = trimAllCaches()
            msg += " · ${fmtBytes(cache)} de caché"
        }
        return msg
    }
}
