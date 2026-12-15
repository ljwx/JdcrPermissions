package com.jdcr.jdcrpermission

import android.Manifest.permission.*
import com.jdcr.jdcrpermission.result.JdcrPermissionState.*
import kotlin.test.*

class AndroidPermissionsTest {
    @Test fun bluetoothDependsOnApiAndOperation() {
        assertEquals(listOf(ACCESS_FINE_LOCATION), Permission.BLUETOOTH_SCAN.androidNames(30))
        assertEquals(listOf(BLUETOOTH_SCAN), Permission.BLUETOOTH_SCAN.androidNames(31))
        assertTrue(Permission.BLUETOOTH_CONNECT.androidNames(30).isEmpty())
        assertEquals(listOf(BLUETOOTH_CONNECT), Permission.BLUETOOTH_CONNECT.androidNames(31))
        assertEquals(listOf(BLUETOOTH_ADVERTISE), Permission.BLUETOOTH_ADVERTISE.androidNames(31))
    }

    @Test fun photoLibraryDistinguishesSelectionAndFullAccess() {
        assertEquals(listOf(READ_EXTERNAL_STORAGE), Permission.PHOTOS.androidNames(32))
        val states = Permission.PHOTOS.androidNames(34).associateWith { DENIED_NO_RATIONALE }.toMutableMap()
        states[READ_MEDIA_VISUAL_USER_SELECTED] = GRANTED
        assertEquals(PermissionStatus.LIMITED, Permission.PHOTOS.resolveStatus(states))
        states[READ_MEDIA_IMAGES] = GRANTED
        states[READ_MEDIA_VIDEO] = GRANTED
        states[READ_MEDIA_VISUAL_USER_SELECTED] = DENIED_NO_RATIONALE
        assertEquals(PermissionStatus.GRANTED, Permission.PHOTOS.resolveStatus(states))
    }

    @Test fun approximateLocationIsLimited() {
        val states = mapOf(ACCESS_COARSE_LOCATION to GRANTED, ACCESS_FINE_LOCATION to DENIED_SHOW_RATIONALE)
        assertEquals(PermissionStatus.LIMITED, Permission.LOCATION_WHEN_IN_USE.resolveStatus(states))
    }

    @Test fun disabledNotificationsOnOlderAndroidNeedSettings() {
        assertTrue(Permission.NOTIFICATIONS.androidNames(32).isEmpty())
        assertEquals(PermissionStatus.DENIED_NO_RATIONALE, Permission.NOTIFICATIONS.resolveStatus(emptyMap()) { false })
    }
}
