package com.ftpserver.core

data class FtpPermissions(
    val list: Boolean = true,
    val download: Boolean = true,
    val upload: Boolean = true,
    val overwrite: Boolean = true,
    val deleteFile: Boolean = true,
    val createDir: Boolean = true,
    val deleteDir: Boolean = true,
    val rename: Boolean = true,
    val setTime: Boolean = true,
) {

    val readOnly: Boolean
        get() = !upload && !overwrite && !deleteFile && !createDir && !deleteDir && !rename && !setTime

    val canOverwrite: Boolean
        get() = upload && overwrite

    val canWriteDirectory: Boolean
        get() = upload || createDir || deleteDir

    companion object {

        val FullAccess = FtpPermissions()

        val ReadOnlyAccess = FtpPermissions(
            list = true,
            download = true,
            upload = false,
            overwrite = false,
            deleteFile = false,
            createDir = false,
            deleteDir = false,
            rename = false,
            setTime = false,
        )

        val UploadAccess = FtpPermissions(
            list = true,
            download = true,
            upload = true,
            overwrite = false,
            deleteFile = false,
            createDir = true,
            deleteDir = false,
            rename = false,
            setTime = false,
        )

        fun fromLegacyReadOnly(readOnly: Boolean): FtpPermissions =
            if (readOnly) ReadOnlyAccess else FullAccess
    }
}
