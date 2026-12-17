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

    fun unixLine(file: File, name: String, permissions: FtpPermissions): String {
        val directory = file.isDirectory
        val readable = if (directory) permissions.list else permissions.download
        val writable = if (directory) permissions.canWriteDirectory else permissions.upload
        val executable = directory
        val mode = buildString {
            append(if (directory) 'd' else '-')
            append(if (readable) 'r' else '-')
            append(if (writable) 'w' else '-')
            append(if (executable) 'x' else '-')
            append(if (readable) 'r' else '-')
            append('-')
            append(if (executable) 'x' else '-')
            append(if (readable) 'r' else '-')
            append('-')
            append(if (executable) 'x' else '-')
        }
        val size = if (directory) 0L else file.length()
        val stamp = listTime(file.lastModified())
        val safeName = name.replace("\r", "").replace("\n", "")
        return String.format(Locale.US, "%s %3d %-8s %-8s %12d %s %s", mode, 1, "ftp", "ftp", size, stamp, safeName)
    }

    fun mlsdLine(file: File, name: String, type: String, permissions: FtpPermissions): String {
        val size = if (file.isDirectory) 0L else file.length()
        val modify = formatModify(file.lastModified())
        val perm = if (file.isDirectory) directoryPerm(permissions) else filePerm(permissions)
        val safeName = name.replace("\r", "").replace("\n", "")
        return "type=$type;size=$size;modify=$modify;perm=$perm; $safeName"
    }

    private fun filePerm(permissions: FtpPermissions): String = buildString {
        if (permissions.download) append('r')
        if (permissions.upload) append('w')
        if (permissions.upload) append('a')
        if (permissions.deleteFile) append('d')
        if (permissions.rename) append('f')
    }

    private fun directoryPerm(permissions: FtpPermissions): String = buildString {
        append('e')
        if (permissions.list) append('l')
        if (permissions.upload) append('c')
        if (permissions.upload) append('w')
        if (permissions.createDir) append('m')
        if (permissions.deleteFile) append('p')
        if (permissions.deleteDir) append('d')
        if (permissions.rename) append('f')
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
