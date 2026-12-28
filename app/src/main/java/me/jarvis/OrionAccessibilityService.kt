package me.jarvis

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/**
 * User-enabled UI control bridge. Android requires the user to enable this
 * service manually in Accessibility settings. It cannot bypass secure screens
 * or guarantee control of games that block or ignore injected gestures.
 */
object OrionUiControl {
    @Volatile private var active: OrionAccessibilityService? = null

    internal fun attach(service: OrionAccessibilityService) { active = service }
    internal fun detach(service: OrionAccessibilityService) {
        if (active === service) active = null
    }

    fun isEnabled(): Boolean = active != null

    fun global(action: Int): Boolean = active?.performGlobalAction(action) ?: false

    fun tap(x: Float, y: Float, done: (() -> Unit)? = null): Boolean {
        val service = active ?: return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 90))
            .build()
        return service.dispatchGesture(gesture, callback(done), null)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 350): Boolean {
        val service = active ?: return false
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(80, 1500)))
            .build()
        return service.dispatchGesture(gesture, null, null)
    }

    private fun callback(done: (() -> Unit)?) =
        if (done == null) null else object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { done() }
            override fun onCancelled(gestureDescription: GestureDescription?) {}
        }
}

class OrionAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        OrionUiControl.attach(this)
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Event reading is intentionally not logged or uploaded.
    }
    override fun onInterrupt() {}
    override fun onDestroy() {
        OrionUiControl.detach(this)
        super.onDestroy()
    }
}
