package com.jdcr.jdcrpermission

import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.view.View
import androidx.activity.result.ActivityResultRegistry
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.LifecycleOwner
import com.jdcr.jdcrpermission.handler.JdcrPermissionDispatcher
import com.jdcr.jdcrpermission.handler.JdcrPermissionHandler
import com.jdcr.jdcrpermission.result.JdcrPermissionResult
import kotlin.coroutines.cancellation.CancellationException

interface BeforePermissionRequestScope {
    val permissions: List<String>
    fun proceed()   // before: 继续发起系统请求
    fun cancel()    // 放弃, 直接回调当前结果
}

interface DeniedNoRationaleScope {
    val permissions: List<String>
    fun finish()
}

class JdcrPermission private constructor(
    internal val activity: FragmentActivity,
    internal val lifecycleOwner: LifecycleOwner,
    internal val registry: ActivityResultRegistry,
    internal val aliveCheck: () -> Boolean
) {
    companion object {
        fun with(activity: FragmentActivity): JdcrPermission =
            JdcrPermission(
                activity, activity, activity.activityResultRegistry
            ) { !activity.isFinishing && !activity.isDestroyed }

        fun with(fragment: Fragment): JdcrPermission =
            JdcrPermission(
                fragment.requireActivity(),
                fragment,
                fragment.requireActivity().activityResultRegistry
            ) {
                fragment.isAdded &&
                        fragment.activity?.let { !it.isFinishing && !it.isDestroyed } == true
            }

        fun with(view: View): Result<JdcrPermission> = with(view.context)

        fun with(context: Context): Result<JdcrPermission> = runCatching {
            val host = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<FragmentActivity>().firstOrNull()
            with(requireNotNull(host) { "权限申请需要 FragmentActivity" })
        }
    }

    private val permissions = LinkedHashSet<String>()
    private var beforeRequest: (BeforePermissionRequestScope.() -> Unit)? = null
    private var deniedNoRationale: (DeniedNoRationaleScope.() -> Unit)? = null
    fun permissions(vararg permission: String) = apply { permissions += permission }
    fun permissions(p: Collection<String>) = apply { permissions += p }
    fun onExplainBeforeRequest(block: BeforePermissionRequestScope.() -> Unit) = apply { beforeRequest = block }
    fun onDeniedNoRationale(block: DeniedNoRationaleScope.() -> Unit) = apply { deniedNoRationale = block }

    fun request(callback: (JdcrPermissionResult) -> Unit) {
        val currentPermissions = permissions.toList()
        val currentBefore = beforeRequest
        val currentDeniedNoRationale = deniedNoRationale

        permissions.clear()
        beforeRequest = null
        deniedNoRationale = null

        val handler = JdcrPermissionHandler(
            activity, lifecycleOwner, registry, aliveCheck,
            currentPermissions,
            before = currentBefore?.let { explain ->
                { if (!invokeCallback { explain(this) }) cancel() }
            },
            deniedNoRationale = currentDeniedNoRationale?.let { denied ->
                { if (!invokeCallback { denied(this) }) finish() }
            },
            callback = { result -> invokeCallback { callback(result) } },
        )
        JdcrPermissionDispatcher.enqueue(lifecycleOwner, handler)
    }
}

// 旧接口没有独立错误回调，失败时由原有阶段的 cancel / finish 收尾。
private inline fun invokeCallback(block: () -> Unit): Boolean = try {
    block()
    true
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Log.w("JdcrPermission", "权限回调失败 ${failure.javaClass.simpleName}")
    false
}
