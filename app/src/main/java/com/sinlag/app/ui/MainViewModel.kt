package com.sinlag.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sinlag.app.core.BgApp
import com.sinlag.app.core.FixAction
import com.sinlag.app.core.Issue
import com.sinlag.app.core.JunkCategory
import com.sinlag.app.core.JunkCleaner
import com.sinlag.app.core.JunkReport
import com.sinlag.app.core.Optimizer
import com.sinlag.app.core.Shell
import com.sinlag.app.core.Snapshot
import com.sinlag.app.core.SystemInspector
import com.sinlag.app.core.fmtBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

data class UiState(
    val snapshot: Snapshot? = null,
    val issues: List<Issue> = emptyList(),
    val busy: Boolean = false,
    val busyLabel: String = "",
    val log: List<String> = emptyList(),
    val shizukuRunning: Boolean = false,
    val shizukuGranted: Boolean = false,
    val secureGranted: Boolean = false,
    val storageGranted: Boolean = false,
    val junk: JunkReport? = null,
    val apps: List<BgApp>? = null,
    val fixedPerf: Boolean = false,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val inspector = SystemInspector(app)
    private val optimizer = Optimizer(app)
    private val cleaner = JunkCleaner(app)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }
    private val binderListener = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { refresh() }

    init {
        Shizuku.addRequestPermissionResultListener(permListener)
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        refresh()
    }

    override fun onCleared() {
        Shizuku.removeRequestPermissionResultListener(permListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
    }

    fun refresh() {
        viewModelScope.launch {
            val snap = withContext(Dispatchers.IO) { inspector.snapshot() }
            val running = Shell.isRunning()
            val granted = Shell.hasPermission()
            _state.update {
                it.copy(
                    snapshot = snap,
                    issues = inspector.issues(snap),
                    shizukuRunning = running,
                    shizukuGranted = granted,
                    secureGranted = optimizer.canWriteSecure(),
                    storageGranted = cleaner.hasAccess(),
                )
            }
        }
    }

    private fun addLog(line: String) {
        _state.update { it.copy(log = (it.log + line).takeLast(200)) }
    }

    private fun task(label: String, block: suspend ((String) -> Unit) -> Unit) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, busyLabel = label) }
            try {
                withContext(Dispatchers.IO) { block(::addLog) }
            } catch (t: Throwable) {
                addLog("✗ Error: ${t.message ?: t}")
            } finally {
                _state.update { it.copy(busy = false, busyLabel = "") }
                refresh()
            }
        }
    }

    private fun needsPrivileges(log: (String) -> Unit) =
        log("ℹ Esto necesita Shizuku o el permiso por ADB. Mira la pestaña Avanzado.")

    // ---------------- Acciones ----------------

    fun optimizeAll() = task("Optimizando todo…") { log ->
        log("──────── Optimización completa ────────")
        optimizer.optimizeAll(log)
    }

    fun killBackground() = task("Liberando RAM…") { log ->
        val (n, freed) = optimizer.killBackground()
        log("✓ $n apps revisadas · ${fmtBytes(freed)} de RAM liberada")
    }

    fun setAnimations(scale: Float) = task("Cambiando animaciones…") { log ->
        if (!optimizer.canWriteSecure() && !Shell.hasPermission()) return@task needsPrivileges(log)
        log(if (optimizer.setAnimationScale(scale)) "✓ Animaciones a ${scale}x" else "✗ No se pudieron cambiar las animaciones")
    }

    fun disableAlwaysFinish() = task("Corrigiendo…") { log ->
        if (!optimizer.canWriteSecure() && !Shell.hasPermission()) return@task needsPrivileges(log)
        log(if (optimizer.disableAlwaysFinish()) "✓ \"No conservar actividades\" desactivado" else "✗ No se pudo cambiar")
    }

    fun forceMaxRefresh() = task("Ajustando pantalla…") { log ->
        if (!Shell.hasPermission()) return@task needsPrivileges(log)
        val (ok, hz) = optimizer.forceMaxRefresh()
        log(if (ok) "✓ Pantalla fijada a ${hz.toInt()} Hz" else "✗ Este teléfono no permite fijar los Hz")
    }

    fun trimCaches() = task("Limpiando caché de todas las apps…") { log ->
        if (!Shell.hasPermission()) return@task needsPrivileges(log)
        val (r, freed) = optimizer.trimAllCaches()
        log(if (r.ok) "✓ Caché de todas las apps limpiada: ${fmtBytes(freed)}" else "✗ ${r.out}")
    }

    fun compileApps() = task("Compilando apps (puede tardar 5-20 min)…") { log ->
        if (!Shell.hasPermission()) return@task needsPrivileges(log)
        log("▶ Compilando apps con perfil optimizado. No cierres Sin Lag…")
        val r = optimizer.compileApps()
        log(if (r.ok) "✓ Apps compiladas: abrirán y se moverán más rápido" else "✗ ${r.out.take(200)}")
    }

    fun storageMaintenance() = task("TRIM del almacenamiento…") { log ->
        if (!Shell.hasPermission()) return@task needsPrivileges(log)
        val r = optimizer.storageMaintenance()
        log(if (r.ok) "✓ Mantenimiento del almacenamiento completado" else "✗ ${r.out.take(200)}")
    }

    fun setBackgroundScans(enabled: Boolean) = task("Ajustando escaneos…") { log ->
        if (!optimizer.canWriteSecure() && !Shell.hasPermission()) return@task needsPrivileges(log)
        log(if (optimizer.setBackgroundScans(enabled)) "✓ Escaneo de Wi-Fi/Bluetooth en segundo plano: ${if (enabled) "activado" else "desactivado"}" else "✗ Sin cambios")
    }

    fun setFixedPerformance(enabled: Boolean) = task("Modo rendimiento…") { log ->
        if (!Shell.hasPermission()) return@task needsPrivileges(log)
        val r = optimizer.setFixedPerformance(enabled)
        if (r.ok) {
            _state.update { it.copy(fixedPerf = enabled) }
            log("✓ Modo rendimiento fijo ${if (enabled) "ACTIVADO (se calentará más)" else "desactivado"}")
        } else {
            log("✗ Tu teléfono no soporta el modo rendimiento fijo: ${r.out.take(120)}")
        }
    }

    fun grantSecureViaShizuku() = task("Concediendo permiso…") { log ->
        log(if (optimizer.selfGrantSecureSettings()) "✓ Permiso de ajustes avanzados concedido" else "✗ No se pudo conceder")
    }

    fun restoreDefaults() = task("Restaurando…") { log ->
        log("──────── Restaurar valores ────────")
        optimizer.restoreDefaults().forEach(log)
        _state.update { it.copy(fixedPerf = false, apps = null) }
    }

    fun fix(action: FixAction) {
        when (action) {
            FixAction.KILL_BG -> killBackground()
            FixAction.ANIMATIONS -> setAnimations(0.5f)
            FixAction.ALWAYS_FINISH -> disableAlwaysFinish()
            FixAction.REFRESH_RATE -> forceMaxRefresh()
            FixAction.TRIM_CACHES -> trimCaches()
            FixAction.CLEAN_STORAGE, FixAction.BATTERY_SAVER_SETTINGS -> Unit // Lo maneja la UI
        }
    }

    // ---------------- Limpieza ----------------

    fun scanJunk() = task("Escaneando almacenamiento…") { log ->
        val report = cleaner.scan()
        _state.update { it.copy(junk = report) }
        log("✓ Escaneo en ${report.scanMillis} ms: ${report.items.size} elementos encontrados")
    }

    fun toggleCategory(c: JunkCategory) {
        _state.update { s ->
            val r = s.junk ?: return@update s
            val sel = if (c in r.selected) r.selected - c else r.selected + c
            s.copy(junk = r.copy(selected = sel))
        }
    }

    fun cleanJunk() = task("Borrando basura…") { log ->
        val report = _state.value.junk ?: return@task
        val freed = cleaner.clean(report)
        log("✓ Limpieza terminada: ${fmtBytes(freed)} liberados")
        _state.update { it.copy(junk = cleaner.scan()) }
    }

    // ---------------- Apps en segundo plano ----------------

    fun loadApps() = task("Leyendo apps…") { _ ->
        _state.update { it.copy(apps = optimizer.loadUserApps()) }
    }

    fun setRestricted(pkg: String, restricted: Boolean) = task("Aplicando…") { log ->
        val ok = optimizer.setBackgroundRestricted(pkg, restricted)
        if (ok) {
            _state.update { s ->
                s.copy(apps = s.apps?.map { if (it.pkg == pkg) it.copy(restricted = restricted) else it })
            }
        }
        log(if (ok) "✓ $pkg ${if (restricted) "ya no corre en segundo plano" else "puede correr en segundo plano"}" else "✗ No se pudo cambiar $pkg")
    }
}
