package com.finger.remote.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 시계를 재부팅해도 손동작이 켜져 있었으면 자동 시작 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED && WatchPrefs.gestures(c)) {
            runCatching { GestureWatchService.start(c) }
        }
    }
}
