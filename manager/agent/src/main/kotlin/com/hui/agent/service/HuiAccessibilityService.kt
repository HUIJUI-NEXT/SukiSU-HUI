package com.hui.agent.service

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.hui.agent.core.permission.AccessibilityGateway

/**
 * Thin accessibility adapter. Only exposes the 4 gateway operations; it never executes shell
 * commands, never reads/writes arbitrary files and never starts Linux processes.
 */
class HuiAccessibilityService : AccessibilityService(), AccessibilityGateway {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        errorText = null
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* passive; state is read on demand */ }
    override fun onInterrupt() { errorText = "无障碍服务被中断" }

    override fun isConnected(): Boolean = true
    override fun lastError(): String? = errorText

    override fun readUiState(maxNodes: Int): String {
        val root = rootInActiveWindow ?: run { errorText = "当前没有活动窗口"; return "" }
        val sb = StringBuilder()
        var count = 0
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || count >= maxNodes) return
            count++
            val id = node.viewIdResourceName?.substringAfterLast('/') ?: ""
            val text = node.text?.toString()?.take(120) ?: ""
            val desc = node.contentDescription?.toString()?.take(120) ?: ""
            val bounds = android.graphics.Rect().also { node.getBoundsInScreen(it) }
            sb.append("  ".repeat(depth)).append("#").append(count - 1)
                .append(" id=").append(id.ifEmpty { "-" })
                .append(" cls=").append(node.className?.toString()?.substringAfterLast('.') ?: "?")
                .append(" clickable=").append(node.isClickable)
                .append(" editable=").append(node.isEditable)
                .append(" text=\"").append(text).append('"')
            if (desc.isNotEmpty()) sb.append(" desc=\"").append(desc).append('"')
            sb.append(" bounds=").append(bounds.toShortString()).append('\n')
            for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1)
        }
        walk(root, 0)
        return sb.toString().ifEmpty { "(空 UI 树)" }
    }

    override fun tapNode(nodeId: String?): Boolean {
        if (nodeId.isNullOrBlank()) { errorText = "nodeId 为空"; return false }
        val root = rootInActiveWindow ?: run { errorText = "当前没有活动窗口"; return false }
        val target = findNode(root) { n ->
            val id = n.viewIdResourceName ?: ""
            id == nodeId || id.substringAfterLast('/') == nodeId || n.contentDescription?.toString() == nodeId || n.text?.toString() == nodeId
        }
        if (target == null) { errorText = "未找到节点: $nodeId"; return false }
        val clickable = findNode(target) { it.isClickable } ?: target
        val ok = clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (!ok) {
            val rect = android.graphics.Rect().also { clickable.getBoundsInScreen(it) }
            val path = android.graphics.Path().apply { moveTo(rect.exactCenterX(), rect.exactCenterY()) }
            dispatchGesture(android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 60)).build(), null, null)
            return true
        }
        return ok
    }

    override fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: run { errorText = "当前没有活动窗口"; return false }
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findNode(root) { it.isEditable || it.isFocused }
        if (focused == null) { errorText = "没有聚焦的输入框"; return false }
        if (!focused.isEditable) {
            // e.g. WebView input: try paste with clipboard
            val cm = getSystemService(android.content.ClipboardManager::class.java)
            cm.setPrimaryClip(android.content.ClipData.newPlainText("hui", text))
            val ok = focused.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val pasted = focused.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            if (!ok && !pasted) errorText = "输入框不可编辑"
            return ok || pasted
        }
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) errorText = "设置文本失败"
        return ok
    }

    override fun openApp(packageName: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null) { errorText = "应用未安装或没有启动入口: $packageName"; return false }
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { startActivity(intent); true } catch (e: Exception) { errorText = e.message; false }
    }

    private fun findNode(node: AccessibilityNodeInfo, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (predicate(node)) return node
        for (i in 0 until node.childCount) {
            val found = findNode(node.getChild(i) ?: continue, predicate)
            if (found != null) return found
        }
        return null
    }

    companion object {
        @Volatile var instance: HuiAccessibilityService? = null
        @Volatile private var errorText: String? = null
    }
}

/** Gateway proxy used by the core AccessibilityAdapter; reads the live service when connected. */
object HuiAccessibilityGateway : AccessibilityGateway {
    private fun svc() = HuiAccessibilityService.instance
    override fun isConnected(): Boolean = svc() != null
    override fun readUiState(maxNodes: Int): String = svc()?.readUiState(maxNodes) ?: error("无障碍服务未连接")
    override fun tapNode(nodeId: String?): Boolean = svc()?.tapNode(nodeId) ?: false
    override fun typeText(text: String): Boolean = svc()?.typeText(text) ?: false
    override fun openApp(packageName: String): Boolean = svc()?.openApp(packageName) ?: false
    override fun lastError(): String? = svc()?.lastError() ?: "无障碍服务未连接"
}
