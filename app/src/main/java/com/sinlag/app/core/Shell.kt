package com.sinlag.app.core

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.lang.reflect.Method

/**
 * Ejecuta comandos con privilegios de ADB (usuario "shell") a través de Shizuku.
 * Con esto se pueden hacer cosas que una app normal no puede:
 * limpiar la caché de TODAS las apps, compilar apps, cambiar ajustes ocultos, etc.
 */
object Shell {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    data class Result(val code: Int, val out: String) {
        val ok: Boolean get() = code == 0
    }

    fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean = runCatching {
        isRunning() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun requestPermission(requestCode: Int = 77) {
        runCatching {
            if (isRunning() && !Shizuku.isPreV11()) Shizuku.requestPermission(requestCode)
        }
    }

    private val newProcess: Method by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java,
        ).apply { isAccessible = true }
    }

    fun run(cmd: String): Result {
        if (!hasPermission()) return Result(-1, "Shizuku no está activo o no dio permiso")
        return try {
            val p = newProcess.invoke(null, arrayOf("sh", "-c", "( $cmd ) 2>&1"), null, null) as Process
            val out = p.inputStream.bufferedReader().use { it.readText() }
            val code = p.waitFor()
            Result(code, out.trim())
        } catch (t: Throwable) {
            val cause = t.cause ?: t
            Result(-3, cause.message ?: cause.toString())
        }
    }
}
