package com.ftpserver.local

import android.app.Application
import com.ftpserver.local.data.AppSettingsStore
import com.ftpserver.local.data.ShareStore

class FtpApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ShareStore.init(this)
        AppSettingsStore.init(this)
    }
}
