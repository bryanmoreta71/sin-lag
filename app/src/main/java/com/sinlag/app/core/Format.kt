package com.sinlag.app.core

import java.util.Locale

fun fmtBytes(bytes: Long): String {
    val b = bytes.coerceAtLeast(0).toDouble()
    return when {
        b >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", b / (1L shl 30))
        b >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", b / (1L shl 20))
        b >= 1L shl 10 -> String.format(Locale.US, "%.0f KB", b / (1L shl 10))
        else -> "${b.toLong()} B"
    }
}
