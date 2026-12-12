package com.sinlag.app.engine

/** Puente JNI hacia el motor en C++ (libsinlag.so). */
object NativeEngine {
    init {
        System.loadLibrary("sinlag")
    }

    /** [MemTotal, MemAvailable, Cached, SwapTotal, SwapFree] en kB. */
    external fun memInfo(): LongArray

    /** [núcleos, frecActual0..n-1, frecMax0..n-1] en kHz. */
    external fun cpuInfo(): IntArray

    /** Líneas UTF-8 "CATEGORIA\ttamaño\truta". */
    external fun scanJunk(root: String, largeThreshold: Long): ByteArray

    /** Rutas UTF-8 separadas por '\n'. Devuelve bytes liberados. */
    external fun deletePaths(paths: ByteArray): Long
}
