package com.movtery.zalithlauncher.game.control

import android.content.res.Resources
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.roundToInt

/** Converts old PojavLauncher-style layouts (mControlDataList). Drawers and joysticks are skipped. */
internal fun convertOldLayout(json: String): String? {
    val old = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val buttons = old.optJSONArray("mControlDataList") ?: return null

    val metrics = Resources.getSystem().displayMetrics
    val screenW = maxOf(metrics.widthPixels, metrics.heightPixels) / metrics.density.toDouble()
    val screenH = minOf(metrics.widthPixels, metrics.heightPixels) / metrics.density.toDouble()
    val scale = old.optDouble("scaledAt", 100.0)

    fun text(value: String) = JSONObject().put("default", value).put("matchQueue", JSONArray())
    fun id(length: Int) = UUID.randomUUID().toString().replace("-", "").take(length)

    val mainId = id(12)
    val styles = JSONArray()
    val styleIds = mutableMapOf<String, String>()

    // Keeps the file's own stroke and curve; adds a round stroked look where it has none
    fun style(b: JSONObject, w: Double, h: Double): String {
        fun color(key: String, fallback: Long) =
            if (b.has(key)) b.getInt(key).toLong() and 0xFFFFFFFFL else fallback

        val stroke = b.optDouble("strokeWidth", 0.0)
        val corner = b.optDouble("cornerRadius", 0.0)
        val border = if (stroke > 0) stroke.roundToInt().coerceIn(1, 10) else 1
        val borderColor = if (stroke > 0) color("strokeColor", 0xFFFFFFFFL) else 0x99FFFFFFL
        val percent = if (corner > 0) corner.coerceAtMost(100.0) else 70.0
        val radius = (minOf(w, h) / 2 * percent / 100).coerceIn(0.0, 100.0)
        val background = color("bgColor", 0x80000000L)
        // Fully transparent files would import as invisible buttons
        val opacity = b.optDouble("opacity", 1.0)
        val alpha = if (opacity < 0.05) 1.0 else opacity.coerceAtMost(1.0)

        return styleIds.getOrPut("$background $borderColor $border $radius $alpha") {
            val uuid = id(12)
            val corners = JSONObject()
                .put("topStart", radius).put("topEnd", radius)
                .put("bottomEnd", radius).put("bottomStart", radius)
            val look = JSONObject()
                .put("alpha", alpha).put("pressedAlpha", 1.0)
                .put("backgroundColor", background).put("pressedBackgroundColor", 0xB3888888L)
                .put("contentColor", 0xFFFFFFFFL).put("pressedContentColor", 0xFFFFFFFFL)
                .put("borderWidth", border).put("pressedBorderWidth", border)
                .put("borderColor", borderColor).put("pressedBorderColor", 0xFFFFFFFFL)
                .put("borderRadius", corners).put("pressedBorderRadius", corners)
            styles.put(
                JSONObject()
                    .put("name", "style ${styles.length() + 1}").put("uuid", uuid)
                    .put("animateSwap", false).put("commonStyle", false)
                    .put("lightStyle", look).put("darkStyle", look)
            )
            uuid
        }
    }
    val main = JSONArray()
    val top = JSONArray()

    for (i in 0 until buttons.length()) {
        val b = buttons.getJSONObject(i)
        val w = b.getDouble("width")
        val h = b.getDouble("height")

        fun position(key: String, screen: Double, size: Double): Int {
            var expr = b.getString(key)
            mapOf(
                "screen_width" to screenW, "screen_height" to screenH,
                "width" to w, "height" to h, "margin" to 2.0, "preferred_scale" to scale,
                "top" to 0.0, "left" to 0.0, "right" to screenW - w, "bottom" to screenH - h
            ).forEach { (name, value) -> expr = expr.replace("\${$name}", value.toString()) }
            val result = Calculator(expr).result()
            return (10000 * result / maxOf(1.0, screen - size)).roundToInt().coerceIn(0, 10000)
        }

        val events = JSONArray()
        var togglesGui = false
        val codes = b.getJSONArray("keycodes")
        for (k in 0 until codes.length()) {
            val code = codes.getInt(k)
            if (code == 0) continue
            if (code == -2) {
                togglesGui = true
                events.put(JSONObject().put("type", "switch_layer").put("key", mainId))
                continue
            }
            val launcher = when (code) {
                -1 -> "switch_ime"
                -7 -> "scroll_up"
                -8 -> "scroll_down"
                -9 -> "switch_menu"
                else -> null
            }
            val key = when (code) {
                -3 -> "GLFW_MOUSE_BUTTON_LEFT"
                -4 -> "GLFW_MOUSE_BUTTON_RIGHT"
                -6 -> "GLFW_MOUSE_BUTTON_MIDDLE"
                else -> keyName(code)?.let { "GLFW_KEY_$it" }
            }
            if (launcher != null) {
                events.put(JSONObject().put("type", "launcher_event").put("key", "launcher.event.$launcher"))
            } else if (key != null) {
                events.put(JSONObject().put("type", "key").put("key", key))
            }
        }

        val inGame = b.optBoolean("displayInGame", true)
        val inMenu = b.optBoolean("displayInMenu", true)
        val size = JSONObject()
            .put("type", "dp")
            .put("widthDp", maxOf(5.0, w)).put("heightDp", maxOf(5.0, h))
            .put("widthPercentage", 1000).put("heightPercentage", 1000)
            .put("widthReference", "screen_height").put("heightReference", "screen_height")

        val node = JSONObject()
            .put("text", text(b.optString("name").trim()))
            .put("uuid", id(18))
            .put("position", JSONObject()
                .put("x", position("dynamicX", screenW, w))
                .put("y", position("dynamicY", screenH, h)))
            .put("buttonSize", size)
            .put("buttonStyle", style(b, w, h))
            .put("textAlignment", "Center")
            .put("visibilityType", if (inGame == inMenu) "always" else if (inGame) "in_game" else "in_menu")
            .put("clickEvents", events)
            .put("isSwipple", b.optBoolean("isSwipeable"))
            .put("isPenetrable", b.optBoolean("passThruEnabled"))
            .put("isToggleable", b.optBoolean("isToggle"))
        if (togglesGui) top.put(node) else main.put(node)
    }

    fun layer(name: String, uuid: String, list: JSONArray) = JSONObject()
        .put("name", name).put("uuid", uuid).put("hide", false)
        .put("visibilityType", "always").put("normalButtons", list)

    val info = JSONObject()
        .put("name", text("Converted layout")).put("author", text("Converted"))
        .put("description", text("")).put("versionCode", 1).put("versionName", "1.0")

    return JSONObject()
        .put("info", info)
        .put("layers", JSONArray().put(layer("gui", id(12), top)).put(layer("main", mainId, main)))
        .put("styles", styles)
        .put("editorVersion", 12)
        .toString()
}

private fun keyName(code: Int): String? = when (code) {
    in 48..57, in 65..90 -> code.toChar().toString()
    in 290..301 -> "F${code - 289}"
    32 -> "SPACE"
    96 -> "GRAVE_ACCENT"
    256 -> "ESCAPE"
    257 -> "ENTER"
    258 -> "TAB"
    262 -> "RIGHT"
    263 -> "LEFT"
    264 -> "DOWN"
    265 -> "UP"
    266 -> "PAGE_UP"
    267 -> "PAGE_DOWN"
    340 -> "LEFT_SHIFT"
    341 -> "LEFT_CONTROL"
    342 -> "LEFT_ALT"
    else -> null
}

/** Small evaluator for + - * / ( ) and px(). */
private class Calculator(source: String) {
    private val s = source.replace(" ", "").replace("px(", "(")
    private var i = 0

    fun result(): Double {
        val value = sum()
        require(i == s.length) { "Unsupported button position: $s" }
        return value
    }

    private fun sum(): Double {
        var value = product()
        while (i < s.length && (s[i] == '+' || s[i] == '-')) {
            if (s[i++] == '+') value += product() else value -= product()
        }
        return value
    }

    private fun product(): Double {
        var value = term()
        while (i < s.length && (s[i] == '*' || s[i] == '/')) {
            if (s[i++] == '*') value *= term() else value /= term()
        }
        return value
    }

    private fun term(): Double {
        if (i < s.length && s[i] == '-') {
            i++
            return -term()
        }
        if (i < s.length && s[i] == '(') {
            i++
            val value = sum()
            require(i < s.length && s[i] == ')') { "Missing bracket: $s" }
            i++
            return value
        }
        val start = i
        while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == 'E')) i++
        return s.substring(start, i).toDouble()
    }
}
