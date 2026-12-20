package com.jdcr.jdcrpermission.util

import com.jdcr.jdcrlog.JdcrLogBase

object JdcrPermissionLog : JdcrLogBase() {

    init {
        setDefaultTag("permission")
    }

    // 日志接收端与授权协程相互独立。外部输出失败不能中断系统回调或队列收尾。
    internal fun requestEvent(message: String) {
        try {
            d(message)
        } catch (_: Exception) {
            // 诊断失败无需再次写日志。
        }
    }
}
