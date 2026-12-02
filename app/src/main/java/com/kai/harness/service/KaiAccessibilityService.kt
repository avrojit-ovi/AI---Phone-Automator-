package com.kai.harness.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Path
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max

/**
 * Drives the phone: opens apps, taps, swipes, types and (best effort) unlocks
 * the screen using the PIN the user stored locally.
 */
class KaiAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
        connected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) {
            instance = null
            connected.value = false
        }
        super.onDestroy()
    }

    fun launchPackage(pkg: String): Boolean {
        val intent: Intent = packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching { startActivity(intent) }.isSuccess
    }

    fun tap(x: Int, y: Int): Boolean {
        val path = Path().apply {
            moveTo(x.toFloat(), y.toFloat())
            lineTo((x + 2).toFloat(), (y + 2).toFloat())
        }
        return gesture(path, 60)
    }

    fun swipe(fromX: Int, fromY: Int, toX: Int, toY: Int, durationMs: Long): Boolean {
        val path = Path().apply {
            moveTo(fromX.toFloat(), fromY.toFloat())
            lineTo(toX.toFloat(), toY.toFloat())
        }
        return gesture(path, durationMs.coerceIn(60L, 3000L))
    }

    private fun gesture(path: Path, durationMs: Long): Boolean {
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        val description = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(description, null, null)
    }

    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root)
        if (target == null) {
            Log.w(TAG, "typeText: no editable field")
            return false
        }
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
        Log.i(TAG, "typeText -> $ok")
        return ok
    }

    fun pressKey(key: String): Boolean = when (key.uppercase()) {
        "HOME" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "BACK" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "RECENTS" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "NOTIFICATIONS" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        else -> false
    }

    fun isLocked(): Boolean {
        val manager = getSystemService(KeyguardManager::class.java)
        return manager?.isKeyguardLocked == true
    }

    @Suppress("DEPRECATION")
    fun wakeScreen() {
        val power = getSystemService(PowerManager::class.java) ?: return
        if (power.isInteractive) return
        val lock = power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "kai:wake"
        )
        runCatching {
            lock.acquire(5000)
            lock.release()
        }
    }

    /**
     * Best-effort unlock: wakes the screen, swipes the keyguard away, types the
     * locally stored PIN into the first editable field and confirms.
     * Pattern/PIN lockscreens that block accessibility input cannot be automated.
     */
    @Suppress("DEPRECATION")
    fun unlockScreen(pin: String): Boolean {
        wakeScreen()
        Thread.sleep(500)
        if (!isLocked()) return true
        val metrics = resources.displayMetrics
        val centerX = max(1, metrics.widthPixels / 2)
        val height = metrics.heightPixels
        swipe(centerX, (height * 0.85f).toInt(), centerX, (height * 0.2f).toInt(), 280)
        Thread.sleep(800)
        if (!isLocked()) return true
        if (pin.isBlank()) return false

        val root = rootInActiveWindow ?: return false
        val editable = findEditable(root) ?: return false
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, pin)
        }
        val typed = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
        Log.i(TAG, "unlock: text=$typed")
        Thread.sleep(500)
        confirmUnlock(root)
        Thread.sleep(900)
        return !isLocked()
    }

    private fun confirmUnlock(root: AccessibilityNodeInfo) {
        val keywords = listOf("enter", "ok", "done", "confirm", "unlock", "→", "✓")
        val node = findNode(root) { info ->
            val text = info.text?.toString()?.lowercase().orEmpty()
            val desc = info.contentDescription?.toString()?.lowercase().orEmpty()
            info.isClickable && keywords.any { text.contains(it) || desc.contains(it) }
        }
        node?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun findEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        findNode(root) { it.isEditable || it.className?.contains("EditText") == true }

    private fun findNode(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var guard = 0
        while (queue.isNotEmpty() && guard < 2000) {
            guard++
            val node = queue.removeFirst()
            if (predicate(node)) return node
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let(queue::add)
            }
        }
        return null
    }

    fun screenshotDimensions(): Pair<Int, Int> {
        val metrics = resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    companion object {
        private const val TAG = "KaiAccessibility"

        @Volatile
        private var instance: KaiAccessibilityService? = null

        private val connected = MutableStateFlow(false)
        val connectedState: StateFlow<Boolean> = connected

        fun isConnected(): Boolean = instance != null

        fun withService(block: (KaiAccessibilityService) -> Boolean): Boolean {
            val service = instance ?: return false
            return runCatching { block(service) }.getOrDefault(false)
        }

        fun openApp(pkg: String): Boolean = withService { it.launchPackage(pkg) }
        fun tap(x: Int, y: Int): Boolean = withService { it.tap(x, y) }
        fun swipe(fromX: Int, fromY: Int, toX: Int, toY: Int, duration: Long): Boolean =
            withService { it.swipe(fromX, fromY, toX, toY, duration) }

        fun typeText(text: String): Boolean = withService { it.typeText(text) }
        fun pressKey(key: String): Boolean = withService { it.pressKey(key) }
        fun unlock(pin: String): Boolean = withService { it.unlockScreen(pin) }
        fun isLocked(): Boolean = instance?.isLocked() ?: false
        fun screenSize(): Pair<Int, Int> = instance?.screenshotDimensions() ?: (1080 to 1920)
    }
}
