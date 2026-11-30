package com.owo.volt

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** Does nothing on purpose. Phones like TECNO/Infinix (HiOS "Hiber") never freeze apps that have an
 *  accessibility service switched on, so this keeps the battery watcher awake. Reads nothing. */
class KeepAlive : AccessibilityService() {
    override fun onServiceConnected() { running = true; VoltService.start(this) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { running = false; super.onDestroy() }
    companion object { @Volatile var running = false }
}
