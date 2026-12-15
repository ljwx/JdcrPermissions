package com.jdcr.jdcrpermissioncommon

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.jdcr.jdcrpermission.*
import com.jdcr.jdcrpullrefresh.*
import kotlinx.coroutines.*

private val groups = linkedMapOf(
    "相机与麦克风" to listOf(Permission.CAMERA, Permission.MICROPHONE),
    "照片与视频" to listOf(Permission.PHOTOS),
    "前台定位" to listOf(Permission.LOCATION_WHEN_IN_USE),
    "通知" to listOf(Permission.NOTIFICATIONS),
    "蓝牙设备" to listOf(Permission.BLUETOOTH_SCAN, Permission.BLUETOOTH_CONNECT, Permission.BLUETOOTH_ADVERTISE)
)

@Composable
internal fun PermissionLab(client: PermissionClient, legacy: () -> Unit) {
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf("") }
    val status = remember { mutableStateMapOf<Permission, PermissionStatus>() }
    val selected = groups[page] ?: Permission.entries
    suspend fun refresh(): PullRefreshResult = try {
        for (permission in Permission.entries) status[permission] = client.status(permission)
        PullRefreshResult.Success
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (e: Exception) {
        report = e.message ?: "状态读取失败"
        PullRefreshResult.Failure
    }
    fun request(pending: List<Permission>, proceed: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                var explained = false
                val results = client.request(pending) { explained = true; proceed }
                check(results.map { it.permission } == pending.distinct()) { "返回权限重复、缺失或顺序不符" }
                val verified = if (pending.size > results.size) "已验证去重及顺序。 " else ""
                report = verified + when {
                    !explained -> "没有可申请项，未触发说明"
                    !proceed -> "已取消说明，未申请系统权限"
                    else -> "已继续申请，状态以系统结果为准"
                } + "\n" + results.joinToString("\n") { "${it.permission}   ${it.before} → ${it.after}" }
                refresh()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                report = e.message ?: "权限申请失败"
            } finally { busy = false }
        }
    }
    LifecycleResumeEffect(client) {
        val job = scope.launch { refresh() }
        onPauseOrDispose { job.cancel() }
    }
    BackHandler(page != null) { if (!busy) { page = null; report = "" } }
    Scaffold { padding ->
        JdcrPullRefresh(onRefresh = { refresh() }, modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    if (page != null) TextButton({ page = null; report = "" }, enabled = !busy) { Text("‹  全部权限") }
                    Text(page ?: "权限自测", style = MaterialTheme.typography.headlineMedium)
                    Text("下拉只查询状态。LIMITED 代表有限授权，拒绝后可去设置调整，回到此页自动复查。")
                }
                if (page == null) {
                    items(groups.keys.toList()) { name ->
                        OutlinedCard({ page = name; report = "" }) {
                            ListItem(headlineContent = { Text(name) }, supportingContent = {
                                Text(groups.getValue(name).joinToString(" · ") { status[it]?.name ?: "读取中" })
                            }, trailingContent = { Text("›") })
                        }
                    }
                    item { OutlinedButton(legacy) { Text("Android 链式接口与说明弹窗") } }
                } else {
                    items(selected) { permission ->
                        OutlinedCard {
                            ListItem(headlineContent = { Text(permission.name) }, supportingContent = { Text(status[permission]?.name ?: "读取中") })
                            TextButton({ request(listOf(permission), true) }, enabled = !busy) { Text("申请此项") }
                        }
                    }
                    item {
                        Button({ request(selected + selected.first(), true) }, enabled = !busy) { Text("申请本组并验证重复项去重") }
                        TextButton({ request(selected, false) }, enabled = !busy) { Text("模拟在说明时取消") }
                        TextButton({ scope.launch { if (!client.openSettings()) report = "无法打开应用设置" } }, enabled = !busy) { Text("打开系统设置") }
                    }
                }
                item { Text(if (busy) "等待系统返回…" else report) }
            }
        }
    }
}
