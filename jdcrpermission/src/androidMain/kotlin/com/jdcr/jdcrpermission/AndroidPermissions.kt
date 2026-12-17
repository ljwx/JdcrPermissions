package com.jdcr.jdcrpermission

import android.Manifest.permission.*
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultRegistry
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.jdcr.jdcrpermission.handler.JdcrPermissionDispatcher
import com.jdcr.jdcrpermission.handler.JdcrPermissionHandler
import com.jdcr.jdcrpermission.result.JdcrPermissionState
import com.jdcr.jdcrpermission.util.JdcrPermissionUtils
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

fun PermissionClient(activity: ComponentActivity) = PermissionClient(AndroidPermissions(activity))

internal fun Permission.androidNames(sdk: Int): List<String> = when (this) {
    Permission.CAMERA -> listOf(CAMERA)
    Permission.MICROPHONE -> listOf(RECORD_AUDIO)
    Permission.PHOTOS -> when {
        sdk >= 34 -> listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED)
        sdk >= 33 -> listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO)
        else -> listOf(READ_EXTERNAL_STORAGE)
    }
    Permission.LOCATION_WHEN_IN_USE -> listOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
    Permission.NOTIFICATIONS -> if (sdk >= 33) listOf(POST_NOTIFICATIONS) else emptyList()
    Permission.BLUETOOTH_SCAN -> if (sdk >= 31) listOf(BLUETOOTH_SCAN) else listOf(ACCESS_FINE_LOCATION)
    Permission.BLUETOOTH_CONNECT -> if (sdk >= 31) listOf(BLUETOOTH_CONNECT) else emptyList()
    Permission.BLUETOOTH_ADVERTISE -> if (sdk >= 31) listOf(BLUETOOTH_ADVERTISE) else emptyList()
}

internal class AndroidPermissions(
    private val activity: ComponentActivity,
    private val registry: ActivityResultRegistry = activity.activityResultRegistry,
) : PermissionPlatform {
    @Suppress("DEPRECATION")
    private val declared by lazy {
        activity.packageManager.getPackageInfo(activity.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().toSet()
    }

    private fun alive() = !activity.isFinishing && !activity.isDestroyed &&
        activity.lifecycle.currentState != Lifecycle.State.DESTROYED

    override suspend fun status(permission: Permission): PermissionStatus {
        if (!alive()) throw CancellationException("权限宿主已结束")
        val names = permission.androidNames(Build.VERSION.SDK_INT)
        if (names.any { it !in declared }) return PermissionStatus.UNAVAILABLE
        val states = names.associateWith { JdcrPermissionUtils.getState(activity, it) }
        return permission.resolveStatus(states) {
            NotificationManagerCompat.from(activity).areNotificationsEnabled()
        }
    }

    override suspend fun request(permissions: List<Permission>) {
        val groups = permissions.associateWith { it.androidNames(Build.VERSION.SDK_INT) }
        val names = groups.values.flatten().distinct()
        if (names.isEmpty()) return
        suspendCancellableCoroutine<Unit> { continuation ->
            val observer = object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) { continuation.cancel() }
            }
            activity.lifecycle.addObserver(observer)
            val handler = JdcrPermissionHandler(
                activity, activity, registry,
                { continuation.isActive && alive() }, names, null, null,
                // 同一宿主还有其他申请入口，排到队首时按能力复核，避免对有限授权再次弹窗。
                eligible = { states ->
                    groups.filter { (permission, group) ->
                        permission.resolveStatus(states.filterKeys { it in group }).canRequest()
                    }.values.flatten().toSet()
                },
                callback = { if (continuation.isActive) continuation.resume(Unit) },
            )
            handler.onFailure = { if (continuation.isActive) continuation.resumeWithException(it) }
            handler.onClosed = {
                activity.lifecycle.removeObserver(observer)
                if (continuation.isActive) continuation.cancel()
            }
            JdcrPermissionDispatcher.enqueue(activity, handler)
        }
    }

    override suspend fun openSettings(): Boolean {
        if (!alive()) return false
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
        return try {
            activity.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}

internal fun Permission.resolveStatus(
    states: Map<String, JdcrPermissionState>,
    notificationsEnabled: () -> Boolean = { true },
): PermissionStatus {
    val granted = states.filterValues { it == JdcrPermissionState.GRANTED }.keys
    val required = states.keys.filterNot { it == READ_MEDIA_VISUAL_USER_SELECTED }
    return when {
        this == Permission.NOTIFICATIONS && granted.size == states.size &&
            !notificationsEnabled() -> PermissionStatus.DENIED_NO_RATIONALE
        granted.containsAll(required) -> PermissionStatus.GRANTED
        granted.isNotEmpty() -> PermissionStatus.LIMITED
        JdcrPermissionState.DENIED_SHOW_RATIONALE in states.values -> PermissionStatus.DENIED
        JdcrPermissionState.DENIED_NOT_REQUESTED in states.values -> PermissionStatus.NOT_REQUESTED
        else -> PermissionStatus.DENIED_NO_RATIONALE
    }
}
