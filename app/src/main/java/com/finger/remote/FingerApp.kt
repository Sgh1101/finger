package com.finger.remote

import android.app.Application

class FingerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        RemoteHub.init(this)
    }
}
