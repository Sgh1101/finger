package com.finger.remote

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/** 시계에서 온 명령을 받아 패드로 그대로 전달 (시계 → 폰 → 패드) */
class WearRelayService : WearableListenerService() {
    override fun onMessageReceived(e: MessageEvent) {
        when (e.path) {
            WearPaths.CMD -> {
                // 끊겨 있으면 send()가 자동 재접속 후 전송
                RemoteHub.send(String(e.data))
                if (!RemoteHub.connected) RemoteHub.notifyWatch(e.sourceNodeId)
            }
            WearPaths.HELLO -> RemoteHub.notifyWatch(e.sourceNodeId)
        }
    }
}
