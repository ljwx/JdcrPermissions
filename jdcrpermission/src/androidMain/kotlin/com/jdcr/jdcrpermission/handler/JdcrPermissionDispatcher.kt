package com.jdcr.jdcrpermission.handler

import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner

/** 每个 owner 只有队首持有生命周期观察者，队列排空后不保留 owner。 */
internal object JdcrPermissionDispatcher {
    private val queues = mutableMapOf<LifecycleOwner, ArrayDeque<JdcrPermissionHandler>>()

    fun enqueue(lifecycleOwner: LifecycleOwner, handler: JdcrPermissionHandler) {
        check(Looper.myLooper() == Looper.getMainLooper()) { "请在主线程申请权限" }
        if (lifecycleOwner.lifecycle.currentState == Lifecycle.State.DESTROYED) return
        val queue = queues.getOrPut(lifecycleOwner) { ArrayDeque() }
        handler.completeListener = {
            queue.removeFirst()
            if (queue.isEmpty() || lifecycleOwner.lifecycle.currentState == Lifecycle.State.DESTROYED) {
                queues.remove(lifecycleOwner)
                queue.clear()
            } else {
                queue.first().start()
            }
        }
        queue.addLast(handler)
        if (queue.size == 1) handler.start()
    }
}
