package com.ftpserver.local

import android.app.Application
import com.ftpserver.local.data.AppPrefs

class FtpApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppPrefs.init(this)
    }
}
