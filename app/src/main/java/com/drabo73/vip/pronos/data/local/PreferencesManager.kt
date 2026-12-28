package com.drabo73.vip.pronos.data.local

import android.content.Context
import android.content.SharedPreferences
import com.drabo73.vip.pronos.util.Constants

class PreferencesManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var ownerSessionActive: Boolean =
        prefs.getBoolean(Constants.KEY_IS_OWNER_ADMIN, false) &&
            !prefs.getString(Constants.KEY_OWNER_SESSION_TOKEN, null).isNullOrBlank()

    @Volatile
    var ownerSessionToken: String? = prefs.getString(Constants.KEY_OWNER_SESSION_TOKEN, null)
        private set

    val isOwnerAdmin: Boolean
        get() = ownerSessionActive && !ownerSessionToken.isNullOrBlank()

    var ownerEmail: String? = prefs.getString(Constants.KEY_OWNER_EMAIL, null)
        private set

    var isVip: Boolean
        get() = isOwnerAdmin || prefs.getBoolean(Constants.KEY_IS_VIP, false)
        set(value) = prefs.edit().putBoolean(Constants.KEY_IS_VIP, value).apply()

    var activeVipCode: String?
        get() = prefs.getString(Constants.KEY_VIP_CODE, null)
        set(value) = prefs.edit().putString(Constants.KEY_VIP_CODE, value).apply()

    var initialBankroll: Float
        get() = prefs.getFloat(Constants.KEY_INITIAL_BANKROLL, 50000.0f)
        set(value) {
            val safe = if (value > 0f && value <= 1_000_000_000f) value else 50000.0f
            prefs.edit().putFloat(Constants.KEY_INITIAL_BANKROLL, safe).apply()
        }

    var defaultStake: Float
        get() = prefs.getFloat(Constants.KEY_DEFAULT_STAKE, 2000.0f)
        set(value) {
            val safe = if (value > 0f && value <= 100_000_000f) value else 2000.0f
            prefs.edit().putFloat(Constants.KEY_DEFAULT_STAKE, safe).apply()
        }

    var currencyUnit: String
        get() = prefs.getString(Constants.KEY_CURRENCY_UNIT, "FCFA") ?: "FCFA"
        set(value) {
            val clean = if (value.trim() == "€") "€" else "FCFA"
            prefs.edit().putString(Constants.KEY_CURRENCY_UNIT, clean).apply()
        }

    var defaultFilter: String
        get() = prefs.getString(Constants.KEY_DEFAULT_FILTER, "ALL") ?: "ALL"
        set(value) {
            val allowed = setOf("ALL", "SAFE", "VIP_GOLD", "FUN")
            val clean = value.trim().uppercase()
            prefs.edit().putString(Constants.KEY_DEFAULT_FILTER, if (allowed.contains(clean)) clean else "ALL").apply()
        }

    var serverBaseUrl: String
        get() {
            val saved = prefs.getString(Constants.KEY_SERVER_URL, Constants.RENDER_SERVER_URL)?.trim()?.trimEnd('/')
            return if (!saved.isNullOrBlank() && (saved.startsWith("https://") || saved.startsWith("http://"))) {
                saved
            } else {
                Constants.RENDER_SERVER_URL
            }
        }
        set(value) {
            val trimmed = value.trim().trimEnd('/')
            val safe = if (trimmed.startsWith("https://") || trimmed.startsWith("http://10.0.2.2") || trimmed.startsWith("http://127.0.0.1")) {
                trimmed
            } else {
                Constants.RENDER_SERVER_URL
            }
            prefs.edit().putString(Constants.KEY_SERVER_URL, safe).apply()
        }

    fun resetCustomSettings() {
        prefs.edit()
            .putString(Constants.KEY_SERVER_URL, Constants.RENDER_SERVER_URL)
            .putFloat(Constants.KEY_INITIAL_BANKROLL, 50000.0f)
            .putFloat(Constants.KEY_DEFAULT_STAKE, 2000.0f)
            .putString(Constants.KEY_CURRENCY_UNIT, "FCFA")
            .putString(Constants.KEY_DEFAULT_FILTER, "ALL")
            .apply()
    }

    fun activateVerifiedOwnerSession(token: String, email: String = Constants.OWNER_EMAIL) {
        if (token.isBlank()) return
        ownerSessionToken = token
        ownerSessionActive = true
        ownerEmail = email
        prefs.edit()
            .putString(Constants.KEY_OWNER_SESSION_TOKEN, token)
            .putBoolean(Constants.KEY_IS_OWNER_ADMIN, true)
            .putString(Constants.KEY_OWNER_EMAIL, email)
            .commit()
    }

    fun activateStandardVipPass(code: String) {
        isVip = true
        activeVipCode = code.trim().uppercase()
    }

    fun verifyAndActivateVipCode(input: String): Boolean {
        // Aucun code VIP codé en dur : la validation passe exclusivement par le serveur
        return false
    }

    fun getPaymentHistoryJson(): String {
        return prefs.getString(Constants.KEY_LOCAL_PAYMENT_HISTORY, "[]") ?: "[]"
    }

    fun savePaymentHistoryJson(json: String) {
        prefs.edit().putString(Constants.KEY_LOCAL_PAYMENT_HISTORY, json).apply()
    }

    fun revokeVip() {
        ownerSessionActive = false
        ownerSessionToken = null
        ownerEmail = null
        prefs.edit()
            .remove(Constants.KEY_OWNER_SESSION_TOKEN)
            .remove(Constants.KEY_IS_OWNER_ADMIN)
            .remove(Constants.KEY_OWNER_EMAIL)
            .putBoolean(Constants.KEY_IS_VIP, false)
            .remove(Constants.KEY_VIP_CODE)
            .commit()
    }
}
