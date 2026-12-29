package com.drabo73.vip.pronos.util

object Constants {
    // Version officielle Android
    const val APP_VERSION_NAME = "4.0.4"
    const val APP_VERSION_CODE = 14

    // Cache images (économie données mobiles Infinix / Android 12+)
    const val IMAGE_CACHE_DIR = "drabo_img_cache"
    const val IMAGE_CACHE_MAX_BYTES = 40L * 1024L * 1024L

    // Serveur Render officiel (exclusif en production)
    const val RENDER_SERVER_URL = "https://drabo73-we6c.onrender.com"

    // Propriétaire Administrateur À VIE (DRABO ARON / ARON73)
    const val OWNER_EMAIL = "draboaron56@gmail.com"
    const val OWNER_NAME = "DRABO ARON"
    const val OWNER_ALIAS = "ARON73"
    const val OWNER_WALLET_PHONE = "22667194768"

    val OWNER_IDENTIFIERS = setOf(
        "draboaron56@gmail.com",
        "draboaron56",
        "drabo aron",
        "aron drabo",
        "aron73",
        "aron 73",
        "drabo73",
        "drabo 73",
        "admin aron73",
        "admin drabo aron",
        "proprietaire aron73",
        "owner aron73",
        "aron73 admin",
        "drabo aron / aron73",
        "22667194768",
        "67194768"
    )

    fun stripInvisibleChars(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        return raw.replace(Regex("[\u200B-\u200D\uFEFF\u00A0]"), "")
    }

    private val RESERVED_OWNER_COMPACT_TOKENS = listOf(
        "draboaron56gmailcom",
        "draboaron56",
        "draboaron",
        "arondrabo",
        "aron73",
        "drabo73",
        "22667194768",
        "67194768"
    )

    fun isOwnerLoginIdentifier(raw: String?): Boolean {
        val cleaned = stripInvisibleChars(raw)
        if (cleaned.isBlank()) return false
        val normalized = java.text.Normalizer.normalize(cleaned, java.text.Normalizer.Form.NFD)
            .replace(Regex("[\u0300-\u036f]"), "")
            .trim()
            .lowercase()
            .replace(Regex("\\s+"), " ")
        if (OWNER_IDENTIFIERS.contains(normalized)) return true
        val compact = normalized.replace(Regex("[^a-z0-9]"), "")
        return compact == "draboaron" ||
            compact == "arondrabo" ||
            compact == "aron73" ||
            compact == "drabo73" ||
            compact == "draboaron73" ||
            compact == "draboaron56" ||
            compact == "adminaron73" ||
            compact == "admindraboaron" ||
            compact == "proprietairearon73" ||
            compact == "owneraron73" ||
            compact == "aron73admin" ||
            compact == "draboaron56gmailcom" ||
            compact == "draboaronaron73" ||
            compact == "22667194768" ||
            compact == "67194768"
    }

    fun isReservedOwnerIdentity(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        if (isOwnerLoginIdentifier(raw)) return true
        val compact = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFD)
            .replace(Regex("[\u0300-\u036f]"), "")
            .lowercase()
            .replace(Regex("[^a-z0-9]"), "")
        return RESERVED_OWNER_COMPACT_TOKENS.any { tok -> compact.contains(tok) }
    }

    // Paiements Mobile Money FCFA (transfert manuel vers portefeuille Propriétaire uniquement, sans débit auto)
    const val OFFICIAL_PAYMENT_PHONE_DISPLAY = "+226 67 19 47 68"
    const val ORANGE_MONEY_NUMBER = "+226 67 19 47 68 (22667194768)"
    const val WAVE_NUMBER = "+226 67 19 47 68 (22667194768)"
    const val MOOV_MONEY_NUMBER = "+226 67 19 47 68 (22667194768)"

    // Liens communautaires officiels
    const val TELEGRAM_CHANNEL_URL = "https://t.me/drabo73_vip"
    const val WHATSAPP_GROUP_URL = "https://chat.whatsapp.com/LVFpcjpmY0TFownks6Ycu8?s=cl&p=a&iam=2"
    const val WHATSAPP_CONTACT_URL = "https://wa.me/22667194768?text=Bonjour%20Drabo73,%20je%20souhaite%20activer%20mon%20acc%C3%A8s%20VIP"

    // SharedPreferences Keys
    const val PREFS_NAME = "drabo73_vip_prefs"
    const val KEY_IS_VIP = "key_is_vip"
    const val KEY_IS_OWNER_ADMIN = "key_is_owner_admin"
    const val KEY_OWNER_EMAIL = "key_owner_email"
    const val KEY_OWNER_SESSION_TOKEN = "key_owner_session_token"
    const val KEY_VIP_CODE = "key_vip_code"
    const val KEY_INITIAL_BANKROLL = "key_initial_bankroll"
    const val KEY_SERVER_URL = "key_server_url"
    const val KEY_CURRENCY_UNIT = "key_currency_unit"
    const val KEY_DEFAULT_STAKE = "key_default_stake"
    const val KEY_DEFAULT_FILTER = "key_default_filter"
    const val KEY_LOCAL_PAYMENT_HISTORY = "key_local_payment_history"
}
