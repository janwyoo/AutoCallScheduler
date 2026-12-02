/*
 *       Copyright (c) 2020. RRsaikat
 *
 *       Licensed under the Apache License, Version 2.0 (the "License");
 *       you may not use this file except in compliance with the License.
 *       You may obtain a copy of the License at
 *
 *             http://www.apache.org/licenses/LICENSE-2.0
 *
 *       Unless required by applicable law or agreed to in writing,
 *       software distributed under the License is distributed on an "AS IS" BASIS,
 *       WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *       See the License for the specific language governing permissions and
 *       limitations under the License.
 */

package com.rezwan.autocallscheduler.helper

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 只在 [CallWatchdog] 工作期间（刚拨出电话到通话结束）读取系统“通话界面”，
 * 用来判断对方是否已经接听：接听后通话界面会出现通话计时（如 00:01、0分1秒）。
 * 不会读取、保存或上传其他应用的内容。
 */
class CallStateAccessibilityService : AccessibilityService() {
    private val timerRegex = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$")
    private val spokenRegex = Regex("\\d+\\s*(秒|分|seconds?|minutes?)")
    private val pkgHints = listOf("incall", "dialer", "telecom", "phone", "call")

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !CallWatchdog.armed) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        val lower = pkg.toLowerCase()
        if (pkgHints.none { lower.contains(it) }) return
        CallWatchdog.onUiSeen()
        if (CallWatchdog.answered) return

        if (event.text.any { matches(it?.toString()) } ||
            matches(event.contentDescription?.toString())
        ) {
            CallWatchdog.onAnswered()
            return
        }
        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        } ?: return
        try {
            if (scan(root, 0)) CallWatchdog.onAnswered()
        } finally {
            root.recycle()
        }
    }

    private fun matches(s: String?): Boolean {
        if (s.isNullOrBlank()) return false
        val t = s.trim()
        return timerRegex.matches(t) || (t.length <= 24 && spokenRegex.containsMatchIn(t))
    }

    private fun scan(node: AccessibilityNodeInfo?, depth: Int): Boolean {
        if (node == null || depth > 12) return false
        if (matches(node.text?.toString()) || matches(node.contentDescription?.toString())) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = scan(child, depth + 1)
            child.recycle()
            if (found) return true
        }
        return false
    }

    override fun onInterrupt() {}
}
