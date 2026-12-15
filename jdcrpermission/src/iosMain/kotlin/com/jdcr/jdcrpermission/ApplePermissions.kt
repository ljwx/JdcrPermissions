package com.jdcr.jdcrpermission

import kotlinx.coroutines.*
import platform.AVFoundation.*
import platform.CoreBluetooth.*
import platform.CoreLocation.*
import platform.Foundation.*
import platform.Photos.*
import platform.UIKit.*
import platform.UserNotifications.*
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** iOS 系统对话框属于整个应用。所有入口共享同一个申请队列。 */
fun PermissionClient(): PermissionClient = appleClient
private val appleClient by lazy { PermissionClient(ApplePermissions()) }

private class ApplePermissions : PermissionPlatform {
    private val location by lazy { CLLocationManager() }
    private var bluetoothUnavailable = false

    override suspend fun status(permission: Permission): PermissionStatus {
        val key = permission.usageKey()
        if (key != null && (NSBundle.mainBundle.objectForInfoDictionaryKey(key) as? String).isNullOrBlank())
            return PermissionStatus.UNAVAILABLE
        return when (permission) {
            Permission.CAMERA, Permission.MICROPHONE ->
                when (AVCaptureDevice.authorizationStatusForMediaType(permission.mediaType())) {
                    AVAuthorizationStatusAuthorized -> PermissionStatus.GRANTED
                    AVAuthorizationStatusNotDetermined -> PermissionStatus.NOT_REQUESTED
                    AVAuthorizationStatusRestricted -> PermissionStatus.RESTRICTED
                    else -> PermissionStatus.DENIED_NO_RATIONALE
                }
            Permission.PHOTOS -> when (PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite)) {
                PHAuthorizationStatusAuthorized -> PermissionStatus.GRANTED
                PHAuthorizationStatusLimited -> PermissionStatus.LIMITED
                PHAuthorizationStatusNotDetermined -> PermissionStatus.NOT_REQUESTED
                PHAuthorizationStatusRestricted -> PermissionStatus.RESTRICTED
                else -> PermissionStatus.DENIED_NO_RATIONALE
            }
            Permission.LOCATION_WHEN_IN_USE -> when (location.authorizationStatus) {
                kCLAuthorizationStatusAuthorizedAlways, kCLAuthorizationStatusAuthorizedWhenInUse ->
                    if (location.accuracyAuthorization == CLAccuracyAuthorization.CLAccuracyAuthorizationReducedAccuracy)
                        PermissionStatus.LIMITED else PermissionStatus.GRANTED
                kCLAuthorizationStatusNotDetermined -> PermissionStatus.NOT_REQUESTED
                kCLAuthorizationStatusRestricted -> PermissionStatus.RESTRICTED
                else -> PermissionStatus.DENIED_NO_RATIONALE
            }
            Permission.NOTIFICATIONS -> notificationStatus()
            else -> if (bluetoothUnavailable) PermissionStatus.UNAVAILABLE else when (CBManager.authorization) {
                CBManagerAuthorizationAllowedAlways -> PermissionStatus.GRANTED
                CBManagerAuthorizationNotDetermined -> PermissionStatus.NOT_REQUESTED
                CBManagerAuthorizationRestricted -> PermissionStatus.RESTRICTED
                else -> PermissionStatus.DENIED_NO_RATIONALE
            }
        }
    }

    override suspend fun request(permissions: List<Permission>) {
        for (permission in permissions) {
            currentCoroutineContext().ensureActive()
            if (status(permission) != PermissionStatus.NOT_REQUESTED) continue
            when (permission) {
                Permission.CAMERA, Permission.MICROPHONE -> suspendCancellableCoroutine<Unit> { wait ->
                    AVCaptureDevice.requestAccessForMediaType(permission.mediaType()) { wait.resume(Unit) }
                }
                Permission.PHOTOS -> suspendCancellableCoroutine<Unit> { wait ->
                    PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelReadWrite) { wait.resume(Unit) }
                }
                Permission.LOCATION_WHEN_IN_USE -> requestLocation()
                Permission.NOTIFICATIONS -> requestNotifications()
                else -> requestBluetooth()
            }
        }
    }

    private suspend fun requestLocation() {
        val done = CompletableDeferred<Unit>()
        val delegate = object : NSObject(), CLLocationManagerDelegateProtocol {
            override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
                if (manager.authorizationStatus != kCLAuthorizationStatusNotDetermined) done.complete(Unit)
            }
        }
        location.delegate = delegate
        try {
            location.requestWhenInUseAuthorization()
            done.await()
        } finally {
            if (location.delegate === delegate) location.delegate = null
        }
    }

    private suspend fun requestBluetooth() {
        val done = CompletableDeferred<Unit>()
        val delegate = object : NSObject(), CBCentralManagerDelegateProtocol {
            override fun centralManagerDidUpdateState(central: CBCentralManager) {
                if (central.state == CBManagerStateUnsupported) bluetoothUnavailable = true
                if (bluetoothUnavailable || CBManager.authorization != CBManagerAuthorizationNotDetermined)
                    done.complete(Unit)
            }
        }
        val manager = CBCentralManager(delegate, null, mapOf(CBCentralManagerOptionShowPowerAlertKey to false))
        try {
            done.await()
        } finally {
            if (manager.delegate === delegate) manager.delegate = null
        }
    }

    override suspend fun openSettings(): Boolean {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return false
        return suspendCancellableCoroutine { wait ->
            UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any>()) { wait.resume(it) }
        }
    }
}

private fun Permission.usageKey(): String? = when (this) {
    Permission.CAMERA -> "NSCameraUsageDescription"
    Permission.MICROPHONE -> "NSMicrophoneUsageDescription"
    Permission.PHOTOS -> "NSPhotoLibraryUsageDescription"
    Permission.LOCATION_WHEN_IN_USE -> "NSLocationWhenInUseUsageDescription"
    Permission.NOTIFICATIONS -> null
    else -> "NSBluetoothAlwaysUsageDescription"
}

private fun Permission.mediaType() = if (this == Permission.CAMERA) AVMediaTypeVideo else AVMediaTypeAudio

private suspend fun notificationStatus(): PermissionStatus = suspendCancellableCoroutine { wait ->
    UNUserNotificationCenter.currentNotificationCenter().getNotificationSettingsWithCompletionHandler { settings ->
        wait.resume(when (settings?.authorizationStatus) {
            UNAuthorizationStatusAuthorized -> PermissionStatus.GRANTED
            UNAuthorizationStatusProvisional, UNAuthorizationStatusEphemeral -> PermissionStatus.LIMITED
            UNAuthorizationStatusNotDetermined -> PermissionStatus.NOT_REQUESTED
            UNAuthorizationStatusDenied -> PermissionStatus.DENIED_NO_RATIONALE
            else -> PermissionStatus.UNAVAILABLE
        })
    }
}

private suspend fun requestNotifications(): Unit = suspendCancellableCoroutine { wait ->
    val flags = UNAuthorizationOptionAlert or UNAuthorizationOptionBadge or UNAuthorizationOptionSound
    UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(flags) { _, error ->
        if (error == null) wait.resume(Unit)
        else wait.resumeWithException(IllegalStateException(error.localizedDescription))
    }
}
