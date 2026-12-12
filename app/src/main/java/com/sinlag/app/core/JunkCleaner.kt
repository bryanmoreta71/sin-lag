package com.sinlag.app.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import com.sinlag.app.engine.NativeEngine

enum class JunkCategory(val label: String, val description: String, val defaultSelected: Boolean) {
    CACHE("Caché y miniaturas", "Carpetas cache, .thumbnails, LOST.DIR… se regeneran solas.", true),
    TEMP("Temporales, logs y papelera", "Archivos .tmp, .log, .bak y elementos en la papelera.", true),
    APK("Instaladores APK", "APKs descargados que ya no necesitas.", true),
    EMPTY("Carpetas vacías", "Carpetas sin ningún archivo dentro.", false),
    LARGE("Archivos grandes (+100 MB)", "Revísalos: videos o descargas pesadas. No se marcan solos.", false),
}

data class JunkItem(val category: JunkCategory, val size: Long, val path: String)

data class JunkReport(
    val items: List<JunkItem>,
    val selected: Set<JunkCategory>,
    val scanMillis: Long,
) {
    fun size(c: JunkCategory): Long = items.filter { it.category == c }.sumOf { it.size }
    fun count(c: JunkCategory): Int = items.count { it.category == c }
    val selectedSize: Long get() = items.filter { it.category in selected }.sumOf { it.size }
}

class JunkCleaner(private val ctx: Context) {

    val root: String = Environment.getExternalStorageDirectory().absolutePath

    fun hasAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    fun scan(): JunkReport {
        val start = System.currentTimeMillis()
        val raw = String(NativeEngine.scanJunk(root, LARGE_THRESHOLD), Charsets.UTF_8)
        val items = raw.lineSequence().mapNotNull { line ->
            val parts = line.split('\t', limit = 3)
            if (parts.size != 3) return@mapNotNull null
            val cat = runCatching { JunkCategory.valueOf(parts[0]) }.getOrNull() ?: return@mapNotNull null
            JunkItem(cat, parts[1].toLongOrNull() ?: 0L, parts[2])
        }.toList()
        val selected = JunkCategory.entries.filter { it.defaultSelected }.toSet()
        return JunkReport(items, selected, System.currentTimeMillis() - start)
    }

    fun clean(report: JunkReport): Long {
        val targets = report.items.filter { it.category in report.selected }
        if (targets.isEmpty()) return 0
        val bytes = targets.joinToString("\n") { it.path }.toByteArray(Charsets.UTF_8)
        val freed = NativeEngine.deletePaths(bytes)
        // Avisar a la galería de los archivos borrados para que no queden "fantasmas".
        val files = targets.filter { it.category != JunkCategory.CACHE && it.category != JunkCategory.EMPTY }
            .take(500).map { it.path }.toTypedArray()
        if (files.isNotEmpty()) MediaScannerConnection.scanFile(ctx, files, null, null)
        return freed
    }

    companion object {
        const val LARGE_THRESHOLD = 100L * 1024 * 1024
    }
}
