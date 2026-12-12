package com.ftpserver.local.util

import java.util.Locale

object Format {

    fun bytes(value: Long): String {
        if (value <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var size = value.toDouble()
        var index = 0
        while (size >= 1024 && index < units.size - 1) {
            size /= 1024
            index += 1
        }
        return if (index == 0) {
            String.format(Locale.US, "%.0f %s", size, units[index])
        } else {
            String.format(Locale.US, "%.1f %s", size, units[index])
        }
    }

    fun rate(bytesPerSecond: Long): String = bytes(bytesPerSecond) + "/s"

    fun duration(millis: Long): String {
        if (millis <= 0) return "00:00"
        val totalSeconds = millis / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
