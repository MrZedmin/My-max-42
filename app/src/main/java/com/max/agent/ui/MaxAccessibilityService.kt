package com.max.agent.ui

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class MaxAccessibilityService : AccessibilityService() {

    data class ScreenContent(
        val packageName: String,
        val eventType: Int,
        val text: String,
        val nodeTree: UINode? = null
    )

    data class UINode(
        val className: String,
        val text: String,
        val contentDesc: String,
        val viewId: String,
        val isClickable: Boolean,
        val isFocusable: Boolean,
        val bounds: String,
        val children: List<UINode>
    )

    override fun onServiceConnected() {
        serviceInfo = serviceInfo.apply {
            eventTypes = AccessibilityEvent.TYPES_ALL_MASK
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            notificationTimeout = 100
        }
        _isActive.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val root = rootInActiveWindow
        _screenContent.value = ScreenContent(
            packageName = event.packageName?.toString() ?: "",
            eventType = event.eventType,
            text = event.text.joinToString(" "),
            nodeTree = root?.let { buildNodeTree(it) }
        )
        root?.recycle()
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        _isActive.value = false
    }

    private fun buildNodeTree(node: AccessibilityNodeInfo): UINode {
        val bounds = android.graphics.Rect()
        node.getBoundsInScreen(bounds)
        val children = (0 until node.childCount).mapNotNull { i ->
            node.getChild(i)?.let { buildNodeTree(it) }
        }
        return UINode(
            className = node.className?.toString() ?: "",
            text = node.text?.toString() ?: "",
            contentDesc = node.contentDescription?.toString() ?: "",
            viewId = node.viewIdResourceName ?: "",
            isClickable = node.isClickable,
            isFocusable = node.isFocusable,
            bounds = bounds.toShortString(),
            children = children
        )
    }

    companion object {
        private val _isActive = MutableStateFlow(false)
        val isActive: StateFlow<Boolean> = _isActive

        private val _screenContent = MutableStateFlow<ScreenContent?>(null)
        val screenContent: StateFlow<ScreenContent?> = _screenContent

        fun getClickableNodes(node: UINode?): List<UINode> {
            if (node == null) return emptyList()
            val result = mutableListOf<UINode>()
            if (node.isClickable) result += node
            node.children.forEach { result += getClickableNodes(it) }
            return result
        }

        fun findByText(node: UINode?, text: String): UINode? {
            if (node == null) return null
            if (node.text.contains(text, ignoreCase = true) || node.contentDesc.contains(text, ignoreCase = true)) return node
            return node.children.firstNotNullOfOrNull { findByText(it, text) }
        }
    }
}
