@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.jdcr.jdcrpermission

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

class PermissionClientTest {
    private val camera = Permission.CAMERA
    private val photos = Permission.PHOTOS
    private val platform = FakePermissions()
    private val client = PermissionClient(platform)

    @BeforeTest fun start() = Dispatchers.setMain(StandardTestDispatcher())
    @AfterTest fun finish() = Dispatchers.resetMain()

    @Test fun stableOrderAndOnlyRequestMissing() = runTest {
        platform.states[photos] = PermissionStatus.LIMITED
        val results = client.request(listOf(photos, camera, photos, camera))
        assertEquals(listOf(photos, camera), results.map { it.permission })
        assertFalse(results.first().granted)
        assertTrue(results.last().granted)
        assertEquals(listOf(listOf(camera)), platform.calls)
    }

    @Test fun partialGrantDuringExplanationOnlyRequestsRemainingPermission() = runTest {
        val decisions = client.request(listOf(camera, photos, camera)) { pending ->
            assertEquals(listOf(camera, photos), pending)
            platform.states[photos] = PermissionStatus.LIMITED
            true
        }
        assertEquals(listOf(listOf(camera)), platform.calls)
        assertEquals(listOf(camera, photos), decisions.map { it.permission })
        assertEquals(PermissionStatus.NOT_REQUESTED, decisions.last().before)
        assertEquals(PermissionStatus.LIMITED, decisions.last().after)
        assertFalse(decisions.last().granted)
    }

    @Test fun cancelExplanationDoesNotAsk() = runTest {
        val result = client.request(listOf(camera)) { false }.single()
        assertEquals(result.before, result.after)
        assertTrue(platform.calls.isEmpty())
    }

    @Test fun explanationMayChangePermission() = runTest {
        val result = client.request(listOf(camera)) {
            platform.states[camera] = PermissionStatus.GRANTED
            true
        }.single()
        assertTrue(result.granted)
        assertTrue(platform.calls.isEmpty())
    }

    @Test fun concurrentRequestsRecheckAfterPreviousGrant() = runTest {
        val first = async { client.request(camera) }
        val second = async { client.request(camera) }
        assertTrue(first.await().granted)
        assertEquals(PermissionStatus.GRANTED, second.await().before)
        assertEquals(1, platform.calls.size)
    }

    @Test fun cancellingQueuedRequestDoesNotLaunchOrBlockTheNextOne() = runTest {
        val first = async { client.request(camera) }
        runCurrent()
        val queued = launch { client.request(listOf(photos)) { fail("已取消的请求不应展示说明") } }
        runCurrent()
        queued.cancelAndJoin()
        val next = async { client.request(photos) }
        assertTrue(first.await().granted)
        assertTrue(next.await().granted)
        assertEquals(listOf(listOf(camera), listOf(photos)), platform.calls)
    }

    @Test fun cancellationAndFailureReleaseQueue() = runTest {
        val job = launch { client.request(listOf(camera)) { awaitCancellation() } }
        runCurrent()
        job.cancelAndJoin()
        assertFailsWith<IllegalStateException> { client.request(listOf(camera)) { error("closed") } }
        assertTrue(client.request(camera).granted)
        assertEquals(1, platform.calls.size)
    }

    @Test fun unavailableRestrictedAndNoRationaleAreNotRetried() = runTest {
        for (status in listOf(PermissionStatus.UNAVAILABLE, PermissionStatus.RESTRICTED, PermissionStatus.DENIED_NO_RATIONALE)) {
            platform.states[camera] = status
            assertEquals(status, client.request(camera).after)
        }
        assertTrue(platform.calls.isEmpty())
    }

    private class FakePermissions : PermissionPlatform {
        val states = mutableMapOf<Permission, PermissionStatus>()
        val calls = mutableListOf<List<Permission>>()
        override suspend fun status(permission: Permission) = states[permission] ?: PermissionStatus.NOT_REQUESTED
        override suspend fun request(permissions: List<Permission>) {
            calls += permissions
            delay(50)
            permissions.forEach { states[it] = PermissionStatus.GRANTED }
        }
        override suspend fun openSettings() = true
    }
}
