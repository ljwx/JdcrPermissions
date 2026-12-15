package com.jdcr.jdcrpermission.handler

import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import java.util.UUID

class JdcrIntentLauncher(
    private val lifecycleOwner: LifecycleOwner,
    private val registry: ActivityResultRegistry,
    private val intent: Intent,
    private val onReturned: () -> Unit
) : DefaultLifecycleObserver {
    private var launcher: ActivityResultLauncher<Intent>? = null

    fun start() {
        if (launcher != null || lifecycleOwner.lifecycle.currentState == Lifecycle.State.DESTROYED) return
        val request = registry.register("jdcr_permission_action_${UUID.randomUUID()}",
            ActivityResultContracts.StartActivityForResult()) {
            if (launcher != null) {
                release()
                onReturned()
            }
        }
        launcher = request
        try {
            lifecycleOwner.lifecycle.addObserver(this)
            request.launch(intent)
        } catch (failure: Throwable) {
            release()
            throw failure
        }
    }

    fun release() {
        launcher?.unregister()
        launcher = null
        lifecycleOwner.lifecycle.removeObserver(this)
    }

    override fun onDestroy(owner: LifecycleOwner) = release()
}
