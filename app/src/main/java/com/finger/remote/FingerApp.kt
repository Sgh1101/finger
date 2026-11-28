package com.finger.remote

import android.app.Application

class FingerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ThemeUtil.applyNightMode(this)
        RemoteHub.init(this)
        // 앱이 강제 종료됐다가 다시 뜬 경우(시계 명령 수신 등) 마지막 패드로 재접속
        RemoteHub.restoreIfNeeded()
    }
}
