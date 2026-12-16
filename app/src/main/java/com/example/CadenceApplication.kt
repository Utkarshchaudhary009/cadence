package com.example

import android.app.Application
import com.example.data.update.AppUpdateInstaller

/**
 * Application-scoped services that must outlive an individual screen or signed-in session.
 * The updater is deliberately owned here so its DownloadManager monitoring and installer result
 * handling remain available across activity recreation and account changes.
 */
class CadenceApplication : Application() {
    lateinit var appUpdateInstaller: AppUpdateInstaller
        private set

    override fun onCreate() {
        super.onCreate()
        appUpdateInstaller = AppUpdateInstaller(this)
    }
}
