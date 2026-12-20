package com.jdcr.jdcrpermission.handler

import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.jdcr.jdcrpermission.BeforePermissionRequestScope
import com.jdcr.jdcrpermission.DeniedNoRationaleScope
import com.jdcr.jdcrpermission.result.*
import com.jdcr.jdcrpermission.util.JdcrPermissionLog
import com.jdcr.jdcrpermission.util.JdcrPermissionUtils
import java.util.UUID

internal class JdcrPermissionHandler(
    private val activity: ComponentActivity,
    private val lifecycleOwner: LifecycleOwner,
    private val registry: ActivityResultRegistry,
    private val aliveCheck: () -> Boolean,
    requested: List<String>,
    private val before: (BeforePermissionRequestScope.() -> Unit)?,
    private val deniedNoRationale: (DeniedNoRationaleScope.() -> Unit)?,
    private val callback: (JdcrPermissionResult) -> Unit,
    private val eligible: ((Map<String, JdcrPermissionState>) -> Set<String>)? = null,
) : DefaultLifecycleObserver {
    private enum class Phase { QUEUED, EXPLAINING, REQUESTING, HANDLING_DENIAL, FINISHED }

    private val permissions = requested.distinct()
    private var phase = Phase.QUEUED
    private var recorded = false
    private var launcher: ActivityResultLauncher<Array<String>>? = null
    private var initial = emptyMap<String, JdcrPermissionState>()
    private var launched = emptyList<String>()
    private var answers = emptyMap<String, Boolean>()
    var completeListener: (() -> Unit)? = null
    var onClosed: (() -> Unit)? = null
    var onFailure: ((Throwable) -> Unit)? = null

    fun discardPending() {
        check(phase == Phase.QUEUED)
        completeListener = null
        finish(deliver = false)
    }

    fun start() = step(Phase.QUEUED) {
        lifecycleOwner.lifecycle.addObserver(this)
        initial = permissions.associateWith { JdcrPermissionUtils.getState(activity, it) }
        val allowed = eligible?.invoke(initial)
        val pending = permissions.filter {
            initial[it] != JdcrPermissionState.GRANTED && (allowed == null || it in allowed)
        }
        if (pending.isEmpty()) return@step finish(deliver = true)
        phase = Phase.EXPLAINING
        val explanation = object : BeforePermissionRequestScope {
            override val permissions = pending
            override fun proceed() = step(Phase.EXPLAINING) { launch(pending) }
            override fun cancel() = step(Phase.EXPLAINING) { finish(deliver = true) }
        }
        if (before == null) explanation.proceed() else before.invoke(explanation)
    }

    private fun launch(pending: List<String>) {
        phase = Phase.REQUESTING
        launched = pending
        val request = registry.register("jdcr_permission_${UUID.randomUUID()}",
            ActivityResultContracts.RequestMultiplePermissions()) { result ->
            step(Phase.REQUESTING) {
                answers = result
                JdcrPermissionLog.requestEvent("权限回调，返回 ${result.size} 项，允许 ${result.values.count { it }} 项")
                recordLaunch()
                handleDenial()
            }
        }
        launcher = request
        JdcrPermissionLog.requestEvent("提交系统权限申请，共 ${pending.size} 项")
        request.launch(pending.toTypedArray())
        // 在同步回调中已写过。只有系统接受启动后才记录请求历史。
        recordLaunch()
    }

    private fun recordLaunch() {
        if (recorded) return
        JdcrPermissionUtils.markRequested(activity, launched)
        recorded = true
    }

    private fun handleDenial() {
        val after = deniedNoRationale ?: return finish(deliver = true)
        val denied = launched.filter {
            answers[it] == false && JdcrPermissionUtils.getState(activity, it) == JdcrPermissionState.DENIED_NO_RATIONALE
        }
        if (denied.isEmpty()) return finish(deliver = true)
        phase = Phase.HANDLING_DENIAL
        after.invoke(object : DeniedNoRationaleScope {
            override val permissions = denied
            override fun finish() = step(Phase.HANDLING_DENIAL) { this@JdcrPermissionHandler.finish(deliver = true) }
        })
    }

    private fun step(expected: Phase, action: () -> Unit) {
        if (phase != expected) return
        try {
            if (!aliveCheck() || lifecycleOwner.lifecycle.currentState == Lifecycle.State.DESTROYED) finish(false)
            else action()
        } catch (failure: Throwable) {
            val report = onFailure
            if (report != null) report(failure)
            try {
                if (phase != Phase.FINISHED) finish(deliver = phase == Phase.HANDLING_DENIAL)
            } catch (secondary: Throwable) {
                if (secondary !== failure) failure.addSuppressed(secondary)
            }
            if (report == null) throw failure
        }
    }

    private fun finish(deliver: Boolean) {
        if (phase == Phase.FINISHED) return
        phase = Phase.FINISHED
        try {
            launcher?.unregister()
            launcher = null
            lifecycleOwner.lifecycle.removeObserver(this)
            if (deliver) callback(JdcrPermissionResult(permissions.map {
                JdcrPermissionDetail(it, initial.getValue(it), it in launched, answers[it],
                    JdcrPermissionUtils.getState(activity, it))
            }))
        } finally {
            val done = completeListener
            completeListener = null
            onClosed?.invoke()
            done?.invoke()
        }
    }

    override fun onDestroy(owner: LifecycleOwner) = finish(false)
}
