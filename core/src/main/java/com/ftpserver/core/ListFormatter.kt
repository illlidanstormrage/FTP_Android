package com.ftpserver.core

import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object ListFormatter {

    private val months = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    )

    private val mlsdTime = ThreadLocal.withInitial {
        SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    private val mdtmTime = ThreadLocal.withInitial {
        SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    fun formatModify(millis: Long): String = mdtmTime.get()!!.format(Date(millis))

    fun unixLine(file: File, name: String, writable: Boolean): String {
        val directory = file.isDirectory
        val permissions = when {
            directory && writable -> "drwxr-xr-x"
            directory -> "dr-xr-xr-x"
            writable -> "-rw-r--r--"
            else -> "-r--r--r--"
        }
        val size = if (directory) 0L else file.length()
        val stamp = listTime(file.lastModified())
        val safeName = name.replace("\r", "").replace("\n", "")
        return String.format(Locale.US, "%s %3d %-8s %-8s %12d %s %s", permissions, 1, "ftp", "ftp", size, stamp, safeName)
    }

    fun mlsdLine(file: File, name: String, type: String, writable: Boolean): String {
        val size = if (file.isDirectory) 0L else file.length()
        val modify = formatModify(file.lastModified())
        val perm = if (file.isDirectory) {
            if (writable) "elcmp" else "el"
        } else {
            if (writable) "rw" else "r"
        }
        val safeName = name.replace("\r", "").replace("\n", "")
        return "type=$type;size=$size;modify=$modify;perm=$perm; $safeName"
    }

    private fun listTime(millis: Long): String {
        val calendar = Calendar.getInstance().apply { time = Date(millis) }
        val month = months[calendar.get(Calendar.MONTH)]
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val age = System.currentTimeMillis() - millis
        return if (age in 0..(183L * 24 * 60 * 60 * 1000)) {
            String.format(
                Locale.US,
                "%s %2d %02d:%02d",
                month,
                day,
                calendar.get(Calendar.HOUR_OF_DAY),
                calendar.get(Calendar.MINUTE),
            )
        } else {
            String.format(Locale.US, "%s %2d  %d", month, day, calendar.get(Calendar.YEAR))
        }
    }
}
