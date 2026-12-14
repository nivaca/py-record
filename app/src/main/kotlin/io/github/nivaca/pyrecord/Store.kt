// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * La configuración como JSON, tal como se guarda en las preferencias de la
 * app. Un valor que falte o sea de otro tipo vuelve al de fábrica.
 */
package io.github.nivaca.pyrecord

import org.json.JSONException
import org.json.JSONObject

object Store {
    /** S as JSON. */
    fun toJson(s: Settings): JSONObject = JSONObject().apply {
        put("format", s.format)
        put("rate", s.rate)
        put("bits", s.bits)
        put("channels", s.channels)
        put("device", s.device)
        put("keep_screen_on", s.keepScreenOn)
        put("preset", s.preset)
        put("meters_only_recording", s.metersOnlyRecording)
        put("hold_to_stop", s.holdToStop)
    }

    /** The settings in TEXT, each value that is missing or wrong at its default. */
    fun fromJson(text: String): Settings {
        val o = try { JSONObject(text) } catch (_: JSONException) { return Settings() }
        val d = Settings()
        // Un booleano no vale como número, ni un número con decimales como entero
        fun int(key: String, default: Int): Int {
            val v = o.opt(key)
            return if (v is Number && v.toDouble() == Math.floor(v.toDouble())) v.toInt() else default
        }
        fun str(key: String, default: String): String = (o.opt(key) as? String) ?: default
        fun bool(key: String, default: Boolean): Boolean = (o.opt(key) as? Boolean) ?: default
        return Settings(
            format = str("format", d.format), rate = int("rate", d.rate), bits = str("bits", d.bits),
            channels = int("channels", d.channels), device = str("device", d.device),
            keepScreenOn = bool("keep_screen_on", d.keepScreenOn), preset = str("preset", d.preset),
            metersOnlyRecording = bool("meters_only_recording", d.metersOnlyRecording),
            holdToStop = bool("hold_to_stop", d.holdToStop),
        ).validated()
    }
}
