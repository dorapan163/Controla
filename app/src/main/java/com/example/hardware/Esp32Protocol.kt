package com.example.hardware

import com.example.model.AgentAction
import com.example.model.CoordinateMode
import org.json.JSONObject

/**
 * Matches the JSON line protocol implemented in /hardware.md (hid_bridge.ino).
 */
object Esp32Protocol {

    fun ping(): String = JSONObject().put("cmd", "ping").toString()

    fun status(): String = JSONObject().put("cmd", "status").toString()

    fun setMode(mode: CoordinateMode): String =
        JSONObject()
            .put("cmd", "mode")
            .put("value", mode.wireValue)
            .toString()

    fun calibrate(gainX: Float, gainY: Float): String =
        JSONObject()
            .put("cmd", "calib")
            .put("gainX", gainX.toDouble())
            .put("gainY", gainY.toDouble())
            .toString()

    fun homeCursor(): String = JSONObject().put("cmd", "home_cursor").toString()

    fun wiggle(): String = JSONObject().put("cmd", "wiggle").toString()

    fun move(dx: Int, dy: Int): String =
        JSONObject()
            .put("cmd", "move")
            .put("dx", dx)
            .put("dy", dy)
            .toString()

    fun click(button: Int = 1): String =
        JSONObject()
            .put("cmd", "click")
            .put("button", button)
            .toString()

    fun tap(
        x: Int,
        y: Int,
        mode: CoordinateMode,
        screenW: Int = 1080,
        screenH: Int = 2400,
    ): String =
        JSONObject()
            .put("cmd", "tap")
            .put("x", x.coerceIn(0, 1000))
            .put("y", y.coerceIn(0, 1000))
            .put("mode", mode.wireValue)
            .put("w", screenW)
            .put("h", screenH)
            .toString()

    fun swipe(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int = 360,
        mode: CoordinateMode,
        screenW: Int = 1080,
        screenH: Int = 2400,
    ): String =
        JSONObject()
            .put("cmd", "swipe")
            .put("x1", x1.coerceIn(0, 1000))
            .put("y1", y1.coerceIn(0, 1000))
            .put("x2", x2.coerceIn(0, 1000))
            .put("y2", y2.coerceIn(0, 1000))
            .put("ms", durationMs.coerceIn(80, 3000))
            .put("mode", mode.wireValue)
            .put("w", screenW)
            .put("h", screenH)
            .toString()

    fun typeText(text: String): String =
        JSONObject()
            .put("cmd", "type")
            .put("text", text)
            .toString()

    fun key(code: String): String =
        JSONObject()
            .put("cmd", "key")
            .put("code", code.uppercase())
            .toString()

    fun home(): String = JSONObject().put("cmd", "home").toString()

    fun back(): String = JSONObject().put("cmd", "back").toString()

    fun recents(): String = JSONObject().put("cmd", "recents").toString()

    fun notify(): String = JSONObject().put("cmd", "notify").toString()

    fun reset(): String = JSONObject().put("cmd", "reset").toString()

    fun fromAgentAction(
        action: AgentAction,
        mode: CoordinateMode,
        screenW: Int,
        screenH: Int,
    ): String? {
        return when (action.action.lowercase()) {
            "tap", "click" -> tap(action.x, action.y, mode, screenW, screenH)
            "swipe", "drag", "scroll" -> swipe(
                action.x,
                action.y,
                action.x2,
                action.y2,
                action.durationMs,
                mode,
                screenW,
                screenH,
            )
            "type", "input" -> if (action.text.isNotEmpty()) typeText(action.text) else null
            "key" -> if (action.key.isNotEmpty()) key(action.key) else null
            "home" -> home()
            "back" -> back()
            "recents" -> recents()
            "notify" -> notify()
            else -> null
        }
    }

    fun formatSummary(action: AgentAction): String {
        return when (action.action.lowercase()) {
            "tap", "click" -> "TAP (${action.x}, ${action.y})"
            "swipe", "drag", "scroll" -> "SWIPE (${action.x},${action.y}) → (${action.x2},${action.y2})"
            "type", "input" -> "TYPE \"${action.text.take(24)}\""
            "key" -> "KEY ${action.key.uppercase()}"
            "home" -> "HOME 系统桌面"
            "back" -> "BACK 返回"
            "recents" -> "RECENTS 最近任务"
            "notify" -> "NOTIFY 通知栏"
            "wait" -> "WAIT 等待"
            "done" -> "DONE 完成"
            "fail" -> "FAIL 失败"
            else -> action.action.uppercase()
        }
    }
}
