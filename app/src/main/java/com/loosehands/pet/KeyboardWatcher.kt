package com.loosehands.pet

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * (선택) 키보드 감지 도우미.
 * 화면에 떠 있는 창 목록에서 키보드 창의 위치만 읽어서 펫들에게 알려줘요.
 * 다른 앱의 화면 내용은 읽지 않아요.
 */
class KeyboardWatcher : AccessibilityService() {

    override fun onServiceConnected() {
        serviceInfo = serviceInfo.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOWS_CHANGED
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            notificationTimeout = 50
        }
        check()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) check()
    }

    private fun check() {
        val ime = try {
            windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        } catch (_: Exception) {
            null
        }
        PetService.a11yImeTop = if (ime != null) {
            val r = Rect()
            ime.getBoundsInScreen(r)
            if (r.height() > 0) r.top else -1
        } else {
            -1
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        PetService.a11yImeTop = -1
        super.onDestroy()
    }

    companion object {
        /** 설정에서 켜져 있는지 */
        fun isEnabled(ctx: Context): Boolean {
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(ctx, KeyboardWatcher::class.java).flattenToString()
            return list.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
