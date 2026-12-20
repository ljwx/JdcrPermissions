package com.jdcr.jdcrpermission.handler

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner

/** 每个 owner 只有队首持有生命周期观察者，队列排空后不保留 owner。 */
internal object JdcrPermissionDispatcher {
    private val queues = mutableMapOf<LifecycleOwner, ArrayDeque<JdcrPermissionHandler>>()

    // 系统弹窗无法撤销，队首必须等到回调或宿主销毁，避免重叠启动。
    fun cancelPending(owner: LifecycleOwner, handler: JdcrPermissionHandler) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { cancelPending(owner, handler) }
            return
        }
        val queue = queues[owner] ?: return
        if (queue.firstOrNull() !== handler && queue.remove(handler)) handler.discardPending()
    }

    fun enqueue(lifecycleOwner: LifecycleOwner, handler: JdcrPermissionHandler) {
        check(Looper.myLooper() == Looper.getMainLooper()) { "请在主线程申请权限" }
        if (lifecycleOwner.lifecycle.currentState == Lifecycle.State.DESTROYED) return handler.discardPending()
        val queue = queues.getOrPut(lifecycleOwner) { ArrayDeque() }
        handler.completeListener = {
            queue.removeFirst()
            if (queue.isEmpty() || lifecycleOwner.lifecycle.currentState == Lifecycle.State.DESTROYED) {
                queues.remove(lifecycleOwner)
                while (queue.isNotEmpty()) queue.removeFirst().discardPending()
            } else {
                queue.first().start()
            }
        }
        queue.addLast(handler)
        if (queue.size == 1) handler.start()
    }
}
