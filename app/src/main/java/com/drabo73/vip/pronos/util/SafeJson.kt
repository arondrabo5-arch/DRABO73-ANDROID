package com.drabo73.vip.pronos.util

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Helpers Gson strictement sécurisés contre JsonNull, réponses nulles,
 * types inattendus (tableau vs objet) et HTML d'erreur.
 * Élimine définitivement : "com.google.gson.JsonNull cannot be cast to com.google.gson.JsonObject".
 */
object SafeJson {

    fun parseObject(raw: String?): JsonObject? {
        if (raw.isNullOrBlank()) return null
        return try {
            val el = JsonParser.parseString(raw.trim())
            if (el != null && !el.isJsonNull && el.isJsonObject) el.asJsonObject else null
        } catch (_: Exception) {
            null
        }
    }

    fun parseArray(raw: String?): JsonArray? {
        if (raw.isNullOrBlank()) return null
        return try {
            val el = JsonParser.parseString(raw.trim())
            if (el != null && !el.isJsonNull && el.isJsonArray) el.asJsonArray else null
        } catch (_: Exception) {
            null
        }
    }
}

fun JsonObject?.safeObj(key: String): JsonObject? {
    val obj = this ?: return null
    if (!obj.has(key)) return null
    val el = obj.get(key)
    return if (el != null && !el.isJsonNull && el.isJsonObject) el.asJsonObject else null
}

fun JsonObject?.safeArr(key: String): JsonArray? {
    val obj = this ?: return null
    if (!obj.has(key)) return null
    val el = obj.get(key)
    return if (el != null && !el.isJsonNull && el.isJsonArray) el.asJsonArray else null
}

fun JsonElement?.safeAsObj(): JsonObject? =
    if (this != null && !this.isJsonNull && this.isJsonObject) this.asJsonObject else null

fun JsonElement?.safeAsArr(): JsonArray? =
    if (this != null && !this.isJsonNull && this.isJsonArray) this.asJsonArray else null

fun JsonElement?.safeAsStr(): String? =
    if (this != null && !this.isJsonNull && this.isJsonPrimitive) {
        try { this.asString } catch (_: Exception) { null }
    } else null

fun JsonObject?.safeStr(key: String): String? {
    val obj = this ?: return null
    if (!obj.has(key)) return null
    return obj.get(key).safeAsStr()
}

fun JsonObject?.safeInt(key: String): Int? {
    val obj = this ?: return null
    if (!obj.has(key)) return null
    val el = obj.get(key)
    if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
    return try {
        val p = el.asJsonPrimitive
        if (p.isNumber) p.asInt else p.asString.trim().toIntOrNull()
    } catch (_: Exception) {
        null
    }
}

fun JsonObject?.safeLong(key: String): Long? {
    val obj = this ?: return null
    if (!obj.has(key)) return null
    val el = obj.get(key)
    if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
    return try {
        val p = el.asJsonPrimitive
        if (p.isNumber) p.asLong else p.asString.trim().toLongOrNull()
    } catch (_: Exception) {
        null
    }
}

fun JsonObject?.safeDouble(key: String): Double? {
    val obj = this ?: return null
    if (!obj.has(key)) return null
    val el = obj.get(key)
    if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
    return try {
        val p = el.asJsonPrimitive
        val v = if (p.isNumber) p.asDouble else p.asString.trim().replace(',', '.').toDoubleOrNull()
        if (v != null && v.isFinite()) v else null
    } catch (_: Exception) {
        null
    }
}

fun JsonObject?.safeBool(key: String): Boolean? {
    val obj = this ?: return null
    if (!obj.has(key)) return null
    val el = obj.get(key)
    if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
    return try {
        val p = el.asJsonPrimitive
        when {
            p.isBoolean -> p.asBoolean
            p.isNumber -> p.asInt != 0
            p.isString -> when (p.asString.trim().lowercase()) {
                "true", "1" -> true
                "false", "0" -> false
                else -> null
            }
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}
