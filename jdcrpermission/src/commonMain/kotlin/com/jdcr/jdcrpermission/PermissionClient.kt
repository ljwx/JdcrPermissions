package com.jdcr.jdcrpermission

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class Permission {
    CAMERA, MICROPHONE, PHOTOS, LOCATION_WHEN_IN_USE, NOTIFICATIONS,
    BLUETOOTH_SCAN, BLUETOOTH_CONNECT, BLUETOOTH_ADVERTISE
}

enum class PermissionStatus {
    GRANTED, LIMITED, NOT_REQUESTED, DENIED, DENIED_NO_RATIONALE, RESTRICTED, UNAVAILABLE
}

data class PermissionDecision(
    val permission: Permission,
    val before: PermissionStatus,
    val after: PermissionStatus,
) {
    val granted get() = after == PermissionStatus.GRANTED
}

internal interface PermissionPlatform {
    suspend fun status(permission: Permission): PermissionStatus
    suspend fun request(permissions: List<Permission>)
    suspend fun openSettings(): Boolean
}

/** 由页面或宿主创建。所有平台操作都在主线程执行，查询不会主动申请权限。 */
class PermissionClient internal constructor(private val platform: PermissionPlatform) {
    private val requests = Mutex()

    suspend fun status(permission: Permission): PermissionStatus =
        withContext(Dispatchers.Main.immediate) { platform.status(permission) }

    suspend fun request(permission: Permission): PermissionDecision = request(listOf(permission)).single()

    /** 按首次出现的顺序返回。说明被取消时只复查状态。 */
    suspend fun request(
        permissions: Collection<Permission>,
        explain: (suspend (List<Permission>) -> Boolean)? = null,
    ): List<PermissionDecision> {
        val ordered = permissions.distinct()
        return withContext(Dispatchers.Main.immediate) {
            requests.withLock {
                val initial = ordered.associateWith { platform.status(it) }
                val pending = ordered.filter { initial[it].canRequest() }
                if (pending.isNotEmpty() && (explain == null || explain(pending))) {
                    ensureActive()
                    val current = if (explain == null) pending else pending.filter { platform.status(it).canRequest() }
                    if (current.isNotEmpty()) platform.request(current)
                }
                ordered.map { PermissionDecision(it, initial.getValue(it), platform.status(it)) }
            }
        }
    }

    /** true 仅表示系统接受设置跳转。应用回到前台后重新调用 status。 */
    suspend fun openSettings(): Boolean =
        withContext(Dispatchers.Main.immediate) { platform.openSettings() }

    private fun PermissionStatus?.canRequest() =
        this == PermissionStatus.NOT_REQUESTED || this == PermissionStatus.DENIED
}
