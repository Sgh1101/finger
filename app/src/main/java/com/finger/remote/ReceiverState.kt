package com.finger.remote

import android.os.Handler
import android.os.Looper

/** 패드 화면(ReceiverActivity)에 서버 상태를 보여주기 위한 단순 상태 저장소 */
object ReceiverState {
    data class State(
        val serviceOn: Boolean = false,
        val serverRunning: Boolean = false,
        val serverPort: Int = 0,
        val btRunning: Boolean = false,
        val clients: Int = 0,
        val lastEvent: String = "",
    )

    @Volatile var state = State()
        private set
    var listener: ((State) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())

    @Synchronized
    fun update(f: (State) -> State) {
        state = f(state)
        val s = state
        main.post { listener?.invoke(s) }
    }
}
