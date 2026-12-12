package com.sinlag.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinlag.app.core.FixAction
import com.sinlag.app.core.Issue
import com.sinlag.app.core.JunkCategory
import com.sinlag.app.core.Severity
import com.sinlag.app.core.Shell
import com.sinlag.app.core.Snapshot
import com.sinlag.app.core.fmtBytes

@Composable
fun MainScreen(vm: MainViewModel) {
    val s by vm.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Home, null) }, label = { Text("Inicio") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Delete, null) }, label = { Text("Limpieza") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Build, null) }, label = { Text("Avanzado") })
            }
        },
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize()) {
            if (s.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    s.busyLabel,
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            when (tab) {
                0 -> HomeTab(s, vm) { tab = 1 }
                1 -> CleanTab(s, vm)
                else -> AdvancedTab(s, vm)
            }
        }
    }
}

// ============================ INICIO ============================

@Composable
private fun HomeTab(s: UiState, vm: MainViewModel, goClean: () -> Unit) {
    val ctx = LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Sin Lag", fontSize = 30.sp, fontWeight = FontWeight.Black, color = Accent)
                    Text("Diagnóstico y optimización real", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = vm::refresh) { Icon(Icons.Default.Refresh, null) }
            }
        }
        s.snapshot?.let { snap -> item { StatsGrid(snap) } }
        item {
            Button(
                onClick = vm::optimizeAll,
                enabled = !s.busy,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = RoundedCornerShape(18.dp),
            ) {
                Icon(Icons.Default.PlayArrow, null)
                Spacer(Modifier.width(8.dp))
                Text("OPTIMIZAR AHORA", fontWeight = FontWeight.Black, fontSize = 18.sp)
            }
        }
        item { PrivilegeBanner(s) }
        item { SectionTitle("Diagnóstico") }
        items(s.issues) { issue ->
            IssueCard(issue, enabled = !s.busy) { action ->
                when (action) {
                    FixAction.CLEAN_STORAGE -> goClean()
                    FixAction.BATTERY_SAVER_SETTINGS -> ctx.safeStart(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                    else -> vm.fix(action)
                }
            }
        }
        if (s.log.isNotEmpty()) item { LogCard(s.log) }
    }
}

@Composable
private fun PrivilegeBanner(s: UiState) {
    val (text, color) = when {
        s.shizukuGranted -> "Nivel MÁXIMO: Shizuku activo, todas las optimizaciones disponibles." to Accent
        s.secureGranted -> "Nivel medio: permiso ADB concedido. Activa Shizuku para el nivel máximo." to Warn
        else -> "Nivel básico. Ve a Avanzado y activa Shizuku para que el cambio sea de verdad notable." to Warn
    }
    Card(colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.12f))) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (s.shizukuGranted) Icons.Default.CheckCircle else Icons.Default.Info, null, tint = color)
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun StatsGrid(s: Snapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard(
                Modifier.weight(1f), "RAM", "${(s.ramUsedFraction * 100).toInt()}%",
                "${fmtBytes(s.ramAvail)} libres de ${fmtBytes(s.ramTotal)}", s.ramUsedFraction,
            )
            StatCard(
                Modifier.weight(1f), "Almacenamiento", "${(s.storageUsedFraction * 100).toInt()}%",
                "${fmtBytes(s.storageFree)} libres", s.storageUsedFraction,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val tempFrac = ((s.batteryTemp - 20f) / 30f).coerceIn(0f, 1f)
            StatCard(
                Modifier.weight(1f), "Temperatura", "${s.batteryTemp.toInt()}°C",
                if (s.batteryLevel >= 0) "Batería ${s.batteryLevel}%" else "Batería", tempFrac,
            )
            val cpuFrac = if (s.maxFreqsKhz.sum() > 0) s.curFreqsKhz.sum().toFloat() / s.maxFreqsKhz.sum() else 0f
            StatCard(
                Modifier.weight(1f), "CPU", "${s.cores} núcleos",
                if (s.maxCpuMhz > 0) "Hasta ${s.maxCpuMhz} MHz · ${s.refreshNow.toInt()} Hz" else "${s.refreshNow.toInt()} Hz",
                cpuFrac,
            )
        }
    }
}

private fun loadColor(f: Float): Color = when {
    f >= 0.85f -> Danger
    f >= 0.7f -> Warn
    else -> Accent
}

@Composable
private fun StatCard(modifier: Modifier, title: String, value: String, sub: String, fraction: Float) {
    Card(modifier, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Ring(fraction, loadColor(fraction), Modifier.size(44.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1)
                Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Ring(fraction: Float, color: Color, modifier: Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        val sw = 6.dp.toPx()
        val tl = Offset(sw / 2, sw / 2)
        val sz = Size(size.width - sw, size.height - sw)
        drawArc(track, 135f, 270f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
        drawArc(color, 135f, 270f * fraction.coerceIn(0.02f, 1f), false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
    }
}

@Composable
private fun IssueCard(issue: Issue, enabled: Boolean, onFix: (FixAction) -> Unit) {
    val color = when (issue.severity) {
        Severity.CRITICAL -> Danger
        Severity.WARNING -> Warn
        Severity.INFO -> Info
    }
    Card(shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (issue.severity == Severity.INFO) Icons.Default.Info else Icons.Default.Warning, null, tint = color)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(issue.title, fontWeight = FontWeight.SemiBold)
                Text(issue.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            issue.action?.let { a ->
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { onFix(a) }, enabled = enabled) { Text(a.label, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun LogCard(log: List<String>) {
    Card(shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text("Registro", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            log.takeLast(40).forEach {
                Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
}

// ============================ LIMPIEZA ============================

@Composable
private fun CleanTab(s: UiState, vm: MainViewModel) {
    val ctx = LocalContext.current
    val legacyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.refresh() }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SectionTitle("Limpieza profunda (motor C++)") }

        item {
            Card(shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Caché interna de todas las apps", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Borra la caché de Instagram, TikTok, Chrome, etc. sin cerrar sesión. Es lo que más ayuda " +
                            "cuando los videos van a tirones. Necesita Shizuku.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = vm::trimCaches, enabled = !s.busy && s.shizukuGranted) { Text("Limpiar caché de todas las apps") }
                    if (!s.shizukuGranted) {
                        TextButton(onClick = { ctx.openAppInfo("com.instagram.android") }) {
                            Text("Sin Shizuku: abrir info de Instagram → Almacenamiento → Borrar caché")
                        }
                    }
                }
            }
        }

        if (!s.storageGranted) {
            item {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Permiso de archivos", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Para buscar basura en tu almacenamiento Sin Lag necesita acceso a todos los archivos. " +
                                "Nunca se borra nada sin que lo confirmes.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                val ok = ctx.safeStart(
                                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")),
                                )
                                if (!ok) ctx.safeStart(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                            } else {
                                legacyLauncher.launch(
                                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                                )
                            }
                        }) { Text("Dar permiso") }
                    }
                }
            }
        } else {
            item {
                Button(
                    onClick = vm::scanJunk,
                    enabled = !s.busy,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                ) { Text(if (s.junk == null) "ESCANEAR ALMACENAMIENTO" else "VOLVER A ESCANEAR", fontWeight = FontWeight.Bold) }
            }
            s.junk?.let { report ->
                items(JunkCategory.entries) { c ->
                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.clickable { vm.toggleCategory(c) }) {
                        Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(c in report.selected, { vm.toggleCategory(c) })
                                Column(Modifier.weight(1f)) {
                                    Text(c.label, fontWeight = FontWeight.SemiBold)
                                    Text(c.description, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 8.dp)) {
                                    Text(fmtBytes(report.size(c)), fontWeight = FontWeight.Bold, color = Accent)
                                    Text("${report.count(c)} elem.", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            if (c == JunkCategory.LARGE || c == JunkCategory.APK) {
                                report.items.filter { it.category == c }.take(8).forEach {
                                    Text(
                                        "• ${fmtBytes(it.size)}  ${it.path.substringAfterLast('/')}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(start = 48.dp, end = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Button(
                        onClick = vm::cleanJunk,
                        enabled = !s.busy && report.selected.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White),
                    ) { Text("LIBERAR ${fmtBytes(report.selectedSize)}", fontWeight = FontWeight.Black) }
                }
            }
        }
        if (s.log.isNotEmpty()) item { LogCard(s.log) }
    }
}

// ============================ AVANZADO ============================

@Composable
private fun AdvancedTab(s: UiState, vm: MainViewModel) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val adbCmd = remember { "adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS" }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SectionTitle("Nivel de acceso") }
        item {
            Card(shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(14.dp)) {
                    StatusLine("Shizuku", when {
                        s.shizukuGranted -> "Activo ✓"
                        s.shizukuRunning -> "Falta permiso"
                        else -> "No está corriendo"
                    }, s.shizukuGranted)
                    Text(
                        "Shizuku da a Sin Lag los mismos poderes que un PC con ADB, sin root. Instálalo, actívalo " +
                            "con \"Depuración inalámbrica\" (Android 11+) y vuelve aquí.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when {
                            s.shizukuGranted -> if (!s.secureGranted) {
                                Button(onClick = vm::grantSecureViaShizuku, enabled = !s.busy) { Text("Conceder ajustes") }
                            }
                            s.shizukuRunning -> Button(onClick = { Shell.requestPermission() }) { Text("Dar permiso") }
                            else -> {
                                Button(onClick = {
                                    val launch = ctx.packageManager.getLaunchIntentForPackage(Shell.SHIZUKU_PACKAGE)
                                    if (launch != null) ctx.safeStart(launch)
                                    else ctx.safeStart(Intent(Intent.ACTION_VIEW,
                                        Uri.parse("https://play.google.com/store/apps/details?id=${Shell.SHIZUKU_PACKAGE}")))
                                }) { Text("Abrir / instalar Shizuku") }
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    StatusLine("Permiso de ajustes (ADB)", if (s.secureGranted) "Concedido ✓" else "No concedido", s.secureGranted)
                    if (!s.secureGranted) {
                        Text("Alternativa sin Shizuku: conecta el teléfono a un PC y ejecuta:",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(adbCmd, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                            modifier = Modifier.padding(vertical = 6.dp).background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp))
                        TextButton(onClick = { clipboard.setText(AnnotatedString(adbCmd)) }) { Text("Copiar comando") }
                    }
                }
            }
        }

        item { SectionTitle("Animaciones") }
        item {
            Card(shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Actual: ${s.snapshot?.animScale ?: 1f}x. Menos = todo se abre más rápido.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0f to "Sin animación", 0.5f to "0.5x", 1f to "1x").forEach { (v, label) ->
                            val selected = s.snapshot?.animScale == v
                            if (selected) Button(onClick = { vm.setAnimations(v) }, enabled = !s.busy) { Text(label) }
                            else OutlinedButton(onClick = { vm.setAnimations(v) }, enabled = !s.busy) { Text(label) }
                        }
                    }
                }
            }
        }

        item { SectionTitle("Optimizaciones del sistema (Shizuku)") }
        actionCard("Compilar todas las apps",
            "Recompila las apps con el perfil optimizado de ART. Muy efectivo si el lag empezó tras una " +
                "actualización. Tarda 5-20 min; hazlo una vez.", "Compilar", s, vm::compileApps)
        actionCard("TRIM del almacenamiento",
            "Ejecuta el mantenimiento del almacenamiento (fstrim). Recupera la velocidad de escritura en teléfonos " +
                "con mucho uso.", "Ejecutar", s, vm::storageMaintenance)
        actionCard("Pantalla a máxima tasa de refresco",
            "Fija la pantalla en ${s.snapshot?.refreshMax?.toInt() ?: 60} Hz siempre. Más fluidez, algo más de batería.",
            "Forzar", s, vm::forceMaxRefresh)
        actionCard("Detener búsqueda constante de Wi-Fi/Bluetooth",
            "Android escanea redes aunque tengas el Wi-Fi/Bluetooth apagados. Desactivarlo quita trabajo de fondo.",
            "Desactivar", s) { vm.setBackgroundScans(false) }
        item {
            Card(shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Modo rendimiento fijo", fontWeight = FontWeight.SemiBold)
                        Text("Mantiene CPU/GPU a velocidad constante (Android 12+, no todos los modelos). Calienta más.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(s.fixedPerf, { vm.setFixedPerformance(it) }, enabled = !s.busy && s.shizukuGranted)
                }
            }
        }

        item { SectionTitle("Apps en segundo plano (Shizuku)") }
        item {
            Card(shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        "Restringe las apps que no necesitas que funcionen escondidas (juegos, tiendas, apps que casi no " +
                            "usas). No restrinjas WhatsApp u otras de mensajería si quieres recibir avisos al instante.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = vm::loadApps, enabled = !s.busy && s.shizukuGranted) {
                        Text(if (s.apps == null) "Cargar apps" else "Recargar")
                    }
                }
            }
        }
        s.apps?.let { apps ->
            items(apps, key = { it.pkg }) { app ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (app.restricted) "Restringida" else "Libre en segundo plano",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (app.restricted) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(app.restricted, { vm.setRestricted(app.pkg, it) }, enabled = !s.busy)
                }
            }
        }

        item { SectionTitle("Deshacer") }
        item {
            OutlinedButton(onClick = vm::restoreDefaults, enabled = !s.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Restaurar todo a como venía de fábrica")
            }
        }
        if (s.log.isNotEmpty()) item { LogCard(s.log) }
        item { Box(Modifier.height(24.dp)) }
    }
}

private fun LazyListScope.actionCard(
    title: String,
    detail: String,
    button: String,
    s: UiState,
    onClick: () -> Unit,
) {
    item {
        Card(shape = RoundedCornerShape(14.dp)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = onClick, enabled = !s.busy && s.shizukuGranted) { Text(button) }
            }
        }
    }
}

@Composable
private fun StatusLine(name: String, value: String, ok: Boolean) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Text(name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(value, color = if (ok) Accent else Warn, fontWeight = FontWeight.Bold)
    }
}

// ============================ utilidades ============================

private fun Context.safeStart(intent: Intent): Boolean = try {
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

private fun Context.openAppInfo(pkg: String) {
    safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
}
