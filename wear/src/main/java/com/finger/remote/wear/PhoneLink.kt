package com.finger.remote.wear

import android.content.Context
import com.google.android.gms.wearable.Wearable

/** 시계 → 폰 메시지 전송 */
object PhoneLink {
    const val PATH_CMD = "/finger/cmd"
    const val PATH_HELLO = "/finger/hello"
    const val PATH_STATUS = "/finger/status"

    fun send(c: Context, path: String, text: String, onNoPhone: (() -> Unit)? = null) {
        val app = c.applicationContext
        val mc = Wearable.getMessageClient(app)
        Wearable.getNodeClient(app).connectedNodes
            .addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) onNoPhone?.invoke()
                nodes.forEach { mc.sendMessage(it.id, path, text.toByteArray()) }
            }
            .addOnFailureListener { onNoPhone?.invoke() }
    }

    fun cmd(c: Context, cmd: String) = send(c, PATH_CMD, cmd)
}
