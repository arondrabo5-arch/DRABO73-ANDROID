package com.drabo73.vip.pronos.data.repository

import com.drabo73.vip.pronos.data.model.BetStatus
import com.drabo73.vip.pronos.data.model.PronoTicket
import com.drabo73.vip.pronos.data.model.SubMatch
import com.drabo73.vip.pronos.data.model.MatchAnalysis
import com.drabo73.vip.pronos.data.model.MatchAnalysisCalculator
import com.drabo73.vip.pronos.data.model.TeamFormSummary
import com.drabo73.vip.pronos.data.model.TicketCategory
import com.drabo73.vip.pronos.data.local.LocalArchiveStore
import com.drabo73.vip.pronos.Drabo73Application
import com.drabo73.vip.pronos.util.Constants
import com.drabo73.vip.pronos.util.SafeJson
import com.drabo73.vip.pronos.util.safeArr
import com.drabo73.vip.pronos.util.safeAsObj
import com.drabo73.vip.pronos.util.safeAsStr
import com.drabo73.vip.pronos.util.safeInt
import com.drabo73.vip.pronos.util.safeObj
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import com.google.gson.Gson
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

class PronoRepository {

    private val archiveStore: LocalArchiveStore by lazy { LocalArchiveStore() }

    data class RepositoryLoadResult(
        val tickets: List<PronoTicket>,
        val errorMessage: String? = null,
        val sourceInfo: String = "Render",
        val retryAfterSeconds: Int = 0,
        val analysesNotice: String? = null,
        val lastSyncedGmt: String = "",
        val serverTodayOuagaKey: String = "",
        val fromCache: Boolean = false,
        val cacheAgeMinutes: Int = 0
    )

    data class AnalysisFetchResult(
        val detail: MatchAnalysisDetail?,
        val errorMessage: String? = null,
        val retryAfterSeconds: Int = 0,
        val fromCache: Boolean = false
    )

    data class EndpointCheck(
        val endpoint: String,
        val httpCode: Int,
        val ok: Boolean,
        val summary: String
    )

    data class TacticalRatings(
        val attack: Int,
        val midfield: Int?,
        val defense: Int
    )

    data class ExactScoreProb(
        val score: String,
        val probability: String
    )

    data class TeamForm(
        val count: Int,
        val wins: Int,
        val draws: Int,
        val losses: Int,
        val goalsFor: Int,
        val goalsAgainst: Int,
        val avgGoalsFor: Double,
        val avgGoalsAgainst: Double,
        val halfTimeCount: Int,
        val halfTimeGoalsFor: Int,
        val halfTimeGoalsAgainst: Int,
        val formString: String,
        val recentResults: List<String>,
        val formResults: List<String> = emptyList(),
        val homeMatchesCount: Int = 0,
        val homeWinsCount: Int = 0,
        val homeWinRatePct: Double? = null,
        val awayMatchesCount: Int = 0,
        val awayWinsCount: Int = 0,
        val awayWinRatePct: Double? = null,
        val over15MatchesCount: Int = 0,
        val over15RatePct: Int? = null,
        val homeAvgGoalsFor: Double? = null,
        val homeAvgGoalsAgainst: Double? = null,
        val awayAvgGoalsFor: Double? = null,
        val awayAvgGoalsAgainst: Double? = null,
        val avgGoalsForRaw: Double = avgGoalsFor,
        val avgGoalsAgainstRaw: Double = avgGoalsAgainst,
        val totalGoalsStdDev: Double? = null,
        val mostRecentMatchUtc: String? = null,
        val dataAgeDays: Int? = null
    )

    data class MatchAnalysisDetail(
        val matchId: String,
        val matchName: String,
        val competition: String,
        val utcDate: String,
        val insufficientData: Boolean,
        val reason: String?,
        val lambdaHome: Double,
        val lambdaAway: Double,
        val homeForm: TeamForm,
        val awayForm: TeamForm,
        val homeTactical: TacticalRatings,
        val awayTactical: TacticalRatings,
        val prob1: Double,
        val probX: Double,
        val prob2: Double,
        val prob1X: Double,
        val probX2: Double,
        val prob12: Double,
        val exactScores: List<ExactScoreProb>,
        val halfTimePrediction: String,
        val halfTimeSourceNote: String,
        val over15Pct: Double,
        val over25Pct: Double,
        val bttsPct: Double,
        val bttsNoPct: Double = 0.0,
        val halfTimeAvailable: Boolean = false,
        val halfTimeSummaryText: String = "",
        val confidencePercent: Int,
        val cornersNote: String,
        val over05Pct: Double = 0.0,
        val under05Pct: Double = 0.0,
        val under15Pct: Double = 0.0,
        val under25Pct: Double = 0.0,
        val over35Pct: Double = 0.0,
        val under35Pct: Double = 0.0,
        val over45Pct: Double = 0.0,
        val under45Pct: Double = 0.0,
        val expectedTotalGoals: Double = 0.0,
        val mostLikelyGoalsRange: String = "",
        val mostLikelyGoalsRangePct: Double = 0.0,
        val cornersAvailable: Boolean = false,
        val cornersReliability: String = "Indisponible",
        val cornersSource: String = "football-data.org API V4",
        val cornersUpdatedAtUtc: String = "",
        val cornersTeamAveragesText: String = "",
        val cornersSummaryText: String = "",
        val matchAnalysis: MatchAnalysis? = null,
        val source: String = "football-data.org V4",
        val updatedAtUtc: String = "",
        val confidenceLabel: String = "Indice qualité données",
        val confidenceBreakdownText: String = "",
        val maxGoalsGrid: Int = 12,
        val gridDimensions: String = "",
        val decision: String = "",
        val forecastConfidencePercent: Int = -1,
        val forecastConfidenceLabel: String = "",
        val probabilityMassCapturedPct: Double = 100.0,
        val numericalTolerancePct: Double = 0.2,
        val handicapAvailable: Boolean = false,
        val handicapSummaryText: String = "",
        val handicapVipText: String = "",
        val teamTotalsSummaryText: String = "",
        val halfTimeHandicapText: String = "",
        val indicatorsSummaryText: String = "",
        val isBlockedInconsistent: Boolean = false,
        val blockedReasonText: String = ""
    )

    private data class CachedAnalysisEntry(
        val detail: MatchAnalysisDetail,
        val savedAtMs: Long
    )

    private data class CachedUpcomingEntry(
        val result: RepositoryLoadResult,
        val savedAtMs: Long
    )

    private data class HttpResponseData(
        val code: Int,
        val body: String,
        val retryAfterHeaderSeconds: Int?,
        val contentType: String? = null
    )

    companion object {
        private const val HTTP_CONNECT_TIMEOUT_MS = 20_000
        private const val HTTP_READ_TIMEOUT_MS = 45_000
        private const val HTTP_RETRY_DELAY_MS = 1_200L
        private const val ANALYSIS_CACHE_TTL_MS = 15L * 60L * 1000L
        private const val UPCOMING_CACHE_TTL_MS = 5L * 60L * 1000L
        private const val DISK_CACHE_STALE_MAX_MS = 6L * 60L * 60L * 1000L
        private const val API_CACHE_DIR = "drabo_api_cache"
        private const val UPCOMING_CACHE_FILE = "upcoming_snapshot_v4.json"

        private val diskGson = Gson()
        private val diskCacheLock = Any()
        private val parallelFetchPool = Executors.newFixedThreadPool(2)

        private val analysisCache = ConcurrentHashMap<String, CachedAnalysisEntry>()
        private val inFlightAnalysisRequests = ConcurrentHashMap<String, CompletableDeferred<AnalysisFetchResult>>()
        private val upcomingLock = Any()

        @Volatile
        private var upcomingCache: CachedUpcomingEntry? = null

        @Volatile
        private var inFlightUpcomingRequest: CompletableDeferred<RepositoryLoadResult>? = null

        @Volatile
        private var rateLimitBlockedUntilMs: Long = 0L

        @Volatile
        private var cachedFinishedMatches: List<JsonObject> = emptyList()

        @Volatile
        private var cachedTeamIdsByMatch: Map<String, Pair<Long, Long>> = emptyMap()

        private val rawAnalysisJsonCache = ConcurrentHashMap<String, JsonObject>()
    }

    private data class DiskUpcomingSnapshot(
        val savedAtMs: Long = 0L,
        val result: RepositoryLoadResult? = null
    )

    private fun getDiskCacheFile(): File? {
        return try {
            val dir = File(Drabo73Application.instance.cacheDir, API_CACHE_DIR)
            if (!dir.exists()) dir.mkdirs()
            File(dir, UPCOMING_CACHE_FILE)
        } catch (_: Exception) {
            null
        }
    }

    private fun saveUpcomingDiskCache(result: RepositoryLoadResult) {
        if (result.errorMessage != null || result.tickets.isEmpty()) return
        synchronized(diskCacheLock) {
            try {
                val file = getDiskCacheFile() ?: return
                val snapshot = DiskUpcomingSnapshot(
                    savedAtMs = System.currentTimeMillis(),
                    result = result.copy(fromCache = true)
                )
                file.writeText(diskGson.toJson(snapshot), Charsets.UTF_8)
            } catch (_: Exception) {
            }
        }
    }

    fun loadDiskCachedMatches(): RepositoryLoadResult? {
        val mem = upcomingCache
        if (mem != null && mem.result.tickets.isNotEmpty()) {
            val ageMin = ((System.currentTimeMillis() - mem.savedAtMs) / 60_000L).toInt().coerceAtLeast(0)
            return mem.result.copy(fromCache = true, cacheAgeMinutes = ageMin)
        }
        synchronized(diskCacheLock) {
            return try {
                val file = getDiskCacheFile() ?: return null
                if (!file.exists() || file.length() <= 2L) return null
                val raw = file.readText(Charsets.UTF_8)
                val snap = diskGson.fromJson(raw, DiskUpcomingSnapshot::class.java) ?: return null
                val ageMs = System.currentTimeMillis() - snap.savedAtMs
                val res = snap.result ?: return null
                if (res.tickets.isEmpty() || ageMs < 0L || ageMs > DISK_CACHE_STALE_MAX_MS) {
                    file.delete()
                    return null
                }
                val ageMin = (ageMs / 60_000L).toInt().coerceAtLeast(0)
                val restored = res.copy(fromCache = true, cacheAgeMinutes = ageMin)
                if (ageMs < UPCOMING_CACHE_TTL_MS) {
                    upcomingCache = CachedUpcomingEntry(restored, snap.savedAtMs)
                }
                restored
            } catch (_: Exception) {
                try { getDiskCacheFile()?.delete() } catch (_: Exception) {}
                null
            }
        }
    }

    suspend fun loadOfflineRoomMatches(): RepositoryLoadResult? = withContext(Dispatchers.IO) {
        archiveStore.loadTickets(isHistory = false)
    }

    suspend fun getLocalArchiveSummary(): LocalArchiveStore.ArchiveSummary = withContext(Dispatchers.IO) {
        archiveStore.getSummary()
    }

    suspend fun syncAllMatchesToRoom(forceRefresh: Boolean = false): LocalArchiveStore.ArchiveSummary = withContext(Dispatchers.IO) {
        val prev = archiveStore.getSummary()
        val elapsedMs = System.currentTimeMillis() - prev.lastSyncMs
        if (!forceRefresh && prev.upcomingCount > 0 && elapsedMs in 0L..600_000L) {
            return@withContext prev
        }
        try {
            warmUpRenderConnection()
            val up = loadUpcomingAndAnalyses(forceRefresh = forceRefresh)
            val hist = loadRealHistory(forceRefresh = false)
            if (getRemainingCooldownSeconds() == 0) {
                val coreLeagues = listOf("PL", "FL1", "PD", "SA", "BL1", "PPL", "DED", "ELC", "CL")
                for (code in coreLeagues) {
                    if (getRemainingCooldownSeconds() > 0) break
                    try {
                        fetchCompetitionStandingsDetailed(code)
                    } catch (_: Exception) {
                    }
                }
            }
            if (getRemainingCooldownSeconds() == 0 && up.tickets.isNotEmpty()) {
                for (t in up.tickets.take(6)) {
                    if (getRemainingCooldownSeconds() > 0) break
                    try {
                        fetchMatchAnalysisWithMeta(t, forceRefresh = false)
                    } catch (_: Exception) {
                    }
                }
            }
            archiveStore.refreshSyncMetadata(
                lastSyncedGmt = up.lastSyncedGmt.ifBlank { formatCurrentTimeGmtOuaga() },
                serverTodayOuagaKey = up.serverTodayOuagaKey,
                source = "Render Auto-Sync",
                lastError = up.errorMessage ?: hist.errorMessage
            )
            archiveStore.getSummary()
        } catch (e: Exception) {
            archiveStore.refreshSyncMetadata("", "", "Render", e.message)
            archiveStore.getSummary()
        }
    }

    fun warmUpRenderConnection(): Boolean {
        for (attempt in 1..2) {
            try {
                val url = URL("${getBaseUrl()}/api/health")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 20_000
                    readTimeout = 25_000
                    useCaches = false
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Accept-Encoding", "gzip")
                    setRequestProperty("Connection", "keep-alive")
                    setRequestProperty("User-Agent", "DRABO73-Android/${Constants.APP_VERSION_NAME}")
                }
                try {
                    val code = conn.responseCode
                    conn.inputStream?.close()
                    if (code in 200..299) return true
                } finally {
                    conn.disconnect()
                }
            } catch (_: Exception) {
                if (attempt == 1) {
                    try { Thread.sleep(1_200L) } catch (_: InterruptedException) { return false }
                }
            }
        }
        return false
    }

    private fun readHttpBody(conn: HttpURLConnection, code: Int): String {
        val rawStream: InputStream = (if (code in 200..299) conn.inputStream else conn.errorStream) ?: return ""
        val encoding = conn.contentEncoding?.lowercase(Locale.US).orEmpty()
        val decoded: InputStream = if (encoding.contains("gzip")) GZIPInputStream(rawStream) else rawStream
        return BufferedReader(InputStreamReader(decoded, Charsets.UTF_8)).use { it.readText() }
    }

    private fun isNonRetryableNetworkError(e: Exception): Boolean {
        return e is UnknownHostException || e is SSLException || e is ConnectException
    }

    private fun describeNetworkException(e: Exception, endpoint: String): String {
        return when (e) {
            is UnknownHostException ->
                "Erreur DNS : impossible de joindre le serveur Render ($endpoint). Vérifiez votre connexion Internet."
            is SSLException ->
                "Erreur SSL/TLS sécurisée vers Render ($endpoint). Vérifiez la date et l'heure du téléphone."
            is SocketTimeoutException ->
                "Vérification des données en cours — réveil du serveur Render ($endpoint) en cours. Patientez puis réessayez."
            is ConnectException ->
                "Connexion refusée vers Render ($endpoint). Vérifiez votre réseau mobile / Wi-Fi."
            else ->
                "Serveur Render indisponible ($endpoint) : ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun getRemainingCooldownSeconds(): Int {
        val diff = rateLimitBlockedUntilMs - System.currentTimeMillis()
        if (diff <= 0L) return 0
        return ((diff + 999L) / 1000L).toInt()
    }

    private fun getBaseUrl(): String {
        return try {
            Drabo73Application.instance.preferencesManager.serverBaseUrl
        } catch (_: Exception) {
            Constants.RENDER_SERVER_URL
        }
    }

    fun clearCaches() {
        analysisCache.clear()
        upcomingCache = null
        cachedFinishedMatches = emptyList()
        cachedTeamIdsByMatch = emptyMap()
        rateLimitBlockedUntilMs = 0L
        synchronized(diskCacheLock) {
            try { getDiskCacheFile()?.delete() } catch (_: Exception) {}
        }
    }

    private fun registerRateLimitCooldown(seconds: Int?): Int {
        val safeSec = max(5, min(180, seconds ?: 60))
        val targetUntil = System.currentTimeMillis() + safeSec * 1000L
        if (targetUntil > rateLimitBlockedUntilMs) {
            rateLimitBlockedUntilMs = targetUntil
        }
        return getRemainingCooldownSeconds().coerceAtLeast(safeSec)
    }

    private fun looksLikeHtmlResponse(body: String, contentType: String? = null): Boolean {
        val ct = contentType?.lowercase().orEmpty()
        if (ct.contains("text/html") || ct.contains("application/xhtml")) return true
        val trimmed = body.trimStart().lowercase()
        if (trimmed.isEmpty()) return false
        return trimmed.startsWith("<!doctype") ||
            trimmed.startsWith("<html") ||
            trimmed.startsWith("<head") ||
            trimmed.startsWith("<body") ||
            trimmed.startsWith("<?xml") ||
            (trimmed.startsWith("<") && (trimmed.contains("<html") || trimmed.contains("<body") || trimmed.contains("<title")))
    }

    private fun parseJsonObjectSafe(body: String, contentType: String? = null): JsonObject? {
        if (body.isBlank() || looksLikeHtmlResponse(body, contentType)) return null
        return SafeJson.parseObject(body)
    }

    private fun extractArraySafe(json: JsonObject?, fieldName: String): JsonArray? {
        return json.safeArr(fieldName)
    }

    private fun buildInvalidJsonErrorMessage(endpoint: String, resp: HttpResponseData): String {
        return when {
            looksLikeHtmlResponse(resp.body, resp.contentType) ->
                "Réponse HTML inattendue reçue de $endpoint (HTTP ${resp.code}). Vérifiez le déploiement Render."
            resp.body.isBlank() ->
                "Réponse vide reçue de $endpoint (HTTP ${resp.code})."
            else ->
                "Réponse JSON invalide reçue de $endpoint (HTTP ${resp.code})."
        }
    }

    private fun normalizeApiErrorMessage(
        httpCode: Int,
        rawMsg: String?,
        endpoint: String,
        errCode: String? = null
    ): String {
        val msg = rawMsg?.trim().orEmpty()
        val lower = msg.lowercase(Locale.US)
        val codeUpper = errCode?.trim()?.uppercase(Locale.US).orEmpty()
        val mentionsFootballData = lower.contains("football-data") || lower.contains("x-auth-token")
        val isTokenRejected = codeUpper == "INVALID_API_KEY" ||
            lower.contains("your api token is invalid") ||
            lower.contains("invalid_api_key") ||
            (mentionsFootballData && lower.contains("token"))

        if (codeUpper == "API_KEY_MISSING") {
            return "Erreur football-data.org V4 (HTTP $httpCode) : variable FOOTBALL_DATA_API_KEY absente sur Render."
        }
        if (isTokenRejected) {
            return "Erreur football-data.org V4 (HTTP $httpCode) : clé FOOTBALL_DATA_API_KEY refusée par l'API (pas une panne Render). Vérifiez /api/football-diagnostic sur le serveur."
        }
        if (httpCode == 429 || codeUpper == "QUOTA_EXCEEDED" || lower.contains("request limit")) {
            return if (msg.isNotBlank()) {
                "Erreur football-data.org V4 — Quota dépassé HTTP 429 ($endpoint) : $msg"
            } else {
                "Erreur football-data.org V4 — Quota dépassé HTTP 429 sur $endpoint (10 req/min)."
            }
        }
        if (codeUpper == "FORBIDDEN" || (httpCode == 403 && mentionsFootballData)) {
            return "Erreur football-data.org V4 (HTTP 403 • $endpoint) : accès interdit à cette ressource ou compétition."
        }
        if (httpCode == 404 && (codeUpper.isEmpty() || lower.contains("route introuvable"))) {
            return "Erreur serveur Render ($endpoint • HTTP 404) : route absente ou non encore déployée sur Render (différent d'une erreur de clé API)."
        }
        if (httpCode in setOf(500, 502, 503, 504)) {
            val detail = if (msg.isNotBlank()) msg else "service temporairement indisponible ou en redémarrage"
            return "Erreur serveur Render ($endpoint • HTTP $httpCode) : $detail."
        }
        return if (msg.isNotBlank()) {
            "Erreur serveur Render ($endpoint • HTTP $httpCode) : $msg"
        } else {
            "Erreur serveur Render ($endpoint • HTTP $httpCode)."
        }
    }

    private fun extractRetryAfterSeconds(httpRetryHeader: Int?, body: String): Int? {
        val obj = parseJsonObjectSafe(body)
        val bodySec = obj?.get("retryAfterSeconds")?.takeIf { !it.isJsonNull }?.asInt
        if (bodySec != null && bodySec > 0) return bodySec
        return httpRetryHeader?.takeIf { it > 0 }
    }

    private fun executeSingleHttpGet(endpoint: String, bearerToken: String? = null): HttpResponseData {
        val url = URL("${getBaseUrl()}$endpoint")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = HTTP_CONNECT_TIMEOUT_MS
            readTimeout = HTTP_READ_TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Encoding", "gzip")
            setRequestProperty("Connection", "keep-alive")
            setRequestProperty("User-Agent", "DRABO73-Android/${Constants.APP_VERSION_NAME}")
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
                setRequestProperty("X-Owner-Token", bearerToken)
            }
        }
        return try {
            val code = conn.responseCode
            val contentType = conn.contentType
            val retryHeader = conn.getHeaderField("Retry-After")?.trim()?.toIntOrNull()
            val body = readHttpBody(conn, code)
            HttpResponseData(code, body, retryHeader, contentType)
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGetWithMeta(endpoint: String, bearerToken: String? = null): HttpResponseData {
        var lastException: Exception? = null
        for (attempt in 0..1) {
            try {
                val res = executeSingleHttpGet(endpoint, bearerToken)
                if (attempt == 0 && res.code in setOf(502, 503, 504)) {
                    Thread.sleep(HTTP_RETRY_DELAY_MS)
                    continue
                }
                return res
            } catch (e: Exception) {
                lastException = e
                if (isNonRetryableNetworkError(e)) break
                if (attempt == 0) {
                    try {
                        Thread.sleep(HTTP_RETRY_DELAY_MS)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }
        throw (lastException ?: RuntimeException("Erreur réseau sur $endpoint"))
    }

    private fun httpGet(endpoint: String): Pair<Int, String> {
        val resp = httpGetWithMeta(endpoint)
        return Pair(resp.code, resp.body)
    }

    data class OwnerVerifyResult(
        val ok: Boolean,
        val ownerToken: String? = null,
        val ownerEmail: String? = null,
        val claimedNow: Boolean = false,
        val role: String = "ADMIN",
        val vipPlan: String = "ADMIN_LIFETIME",
        val vipLifetime: Boolean = true,
        val paymentBypassed: Boolean = true,
        val requiresPayment: Boolean = false,
        val vipActiveUntil: String? = null,
        val unlimitedAnalyses: Boolean = true,
        val adsDisabled: Boolean = true,
        val message: String = ""
    )

    data class OwnerSessionCheckResult(
        val valid: Boolean,
        val explicitRejected: Boolean = false,
        val ownerEmail: String? = null,
        val role: String = "ADMIN",
        val vipPlan: String = "ADMIN_LIFETIME",
        val vipLifetime: Boolean = true,
        val paymentBypassed: Boolean = true,
        val requiresPayment: Boolean = false,
        val vipActiveUntil: String? = null,
        val unlimitedAnalyses: Boolean = true,
        val adsDisabled: Boolean = true
    )

    private fun httpGetWithAuth(endpoint: String, bearerToken: String?, vipCodeOverride: String? = null): Pair<Int, String> {
        var lastException: Exception? = null
        for (attempt in 0..1) {
            val url = URL("${getBaseUrl()}$endpoint")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = HTTP_CONNECT_TIMEOUT_MS
                readTimeout = HTTP_READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Accept-Encoding", "gzip")
                setRequestProperty("Connection", "keep-alive")
                setRequestProperty("User-Agent", "DRABO73-Android/${Constants.APP_VERSION_NAME}")
                if (!bearerToken.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $bearerToken")
                    setRequestProperty("X-Owner-Token", bearerToken)
                }
                val activeVip = vipCodeOverride?.takeIf { it.isNotBlank() } ?: Drabo73Application.instance.preferencesManager.activeVipCode
                if (bearerToken.isNullOrBlank() && !activeVip.isNullOrBlank()) {
                    setRequestProperty("X-VIP-Code", activeVip)
                }
            }
            try {
                val code = conn.responseCode
                val body = readHttpBody(conn, code)
                if (attempt == 0 && code in setOf(502, 503, 504)) {
                    Thread.sleep(HTTP_RETRY_DELAY_MS)
                    continue
                }
                return Pair(code, body)
            } catch (e: Exception) {
                lastException = e
                if (isNonRetryableNetworkError(e)) break
                if (attempt == 0) {
                    try {
                        Thread.sleep(HTTP_RETRY_DELAY_MS)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            } finally {
                conn.disconnect()
            }
        }
        throw (lastException ?: RuntimeException("Erreur réseau sur $endpoint"))
    }

    private fun httpJsonRequest(
        method: String,
        endpoint: String,
        payload: JsonObject? = null,
        bearerToken: String? = null
    ): Pair<Int, String> {
        var lastException: Exception? = null
        for (attempt in 0..1) {
            val url = URL("${getBaseUrl()}$endpoint")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = HTTP_CONNECT_TIMEOUT_MS
                readTimeout = HTTP_READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Accept-Encoding", "gzip")
                setRequestProperty("Connection", "keep-alive")
                setRequestProperty("User-Agent", "DRABO73-Android/${Constants.APP_VERSION_NAME}")
                if (payload != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }
                if (!bearerToken.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $bearerToken")
                    setRequestProperty("X-Owner-Token", bearerToken)
                }
            }
            try {
                if (payload != null) {
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                        writer.write(payload.toString())
                        writer.flush()
                    }
                }
                val code = conn.responseCode
                val body = readHttpBody(conn, code)
                if (attempt == 0 && (code == 502 || code == 504 || (code == 503 && !body.trimStart().startsWith("{")))) {
                    try { Thread.sleep(HTTP_RETRY_DELAY_MS) } catch (_: InterruptedException) { break }
                    continue
                }
                return Pair(code, body)
            } catch (e: Exception) {
                lastException = e
                if (isNonRetryableNetworkError(e)) break
                if (attempt == 0) {
                    try { Thread.sleep(HTTP_RETRY_DELAY_MS) } catch (_: InterruptedException) { break }
                }
            } finally {
                conn.disconnect()
            }
        }
        throw (lastException ?: RuntimeException("Erreur réseau sur $endpoint"))
    }

    private fun httpPostJson(endpoint: String, payload: JsonObject, bearerToken: String? = null): Pair<Int, String> {
        return httpJsonRequest("POST", endpoint, payload, bearerToken)
    }

    private fun factorial(n: Int): Double {
        var r = 1.0
        for (i in 2..n) r *= i
        return r
    }

    private fun poissonPmf(k: Int, lambda: Double): Double {
        if (k < 0 || lambda.isNaN() || lambda.isInfinite() || lambda < 0.0) return 0.0
        if (lambda == 0.0) return if (k == 0) 1.0 else 0.0
        return exp(-lambda) * lambda.pow(k.toDouble()) / factorial(k)
    }

    private fun round1(v: Double): Double = (v * 10.0).roundToInt() / 10.0

    private fun parseStrictNonNegInt(el: com.google.gson.JsonElement?): Int? {
        if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
        val prim = el.asJsonPrimitive
        if (prim.isBoolean) return null
        val d = try { prim.asString.trim().toDouble() } catch (_: Exception) { return null }
        if (!d.isFinite() || d < 0.0 || floor(d) != d) return null
        return d.toInt()
    }

    private data class PoissonSummary(
        val maxGoalsGrid: Int,
        val massCapturedPct: Double,
        val p1Raw: Double,
        val pxRaw: Double,
        val p2Raw: Double,
        val p1: Double,
        val px: Double,
        val p2: Double,
        val p1X: Double,
        val pX2: Double,
        val p12: Double,
        val over05Pct: Double,
        val over15Pct: Double,
        val over25Pct: Double,
        val over35Pct: Double = 0.0,
        val over45Pct: Double = 0.0,
        val under05Pct: Double = 0.0,
        val under15Pct: Double = 0.0,
        val under25Pct: Double = 0.0,
        val under35Pct: Double = 0.0,
        val under45Pct: Double = 0.0,
        val expectedTotalGoals: Double = 0.0,
        val mostLikelyGoalsRange: String = "",
        val mostLikelyGoalsRangePct: Double = 0.0,
        val bttsPct: Double,
        val bttsNoPct: Double = 0.0,
        val top3Scores: List<ExactScoreProb>
    )

    private fun computePoissonDistribution(lambdaHome: Double, lambdaAway: Double, maxGoalsOverride: Int? = null): PoissonSummary {
        require(lambdaHome.isFinite() && lambdaAway.isFinite() && lambdaHome >= 0.0 && lambdaAway >= 0.0) {
            "Paramètres Poisson invalides (λDom=$lambdaHome, λExt=$lambdaAway)"
        }
        val maxLam = max(max(lambdaHome, lambdaAway), 1.0)
        val maxGoals = maxGoalsOverride ?: max(12, kotlin.math.ceil(maxLam + 6.0 * kotlin.math.sqrt(maxLam)).toInt())

        data class Cell(val h: Int, val a: Int, val prob: Double)
        val grid = mutableListOf<Cell>()
        var total = 0.0
        var winH = 0.0
        var draw = 0.0
        var winA = 0.0
        for (i in 0..maxGoals) {
            val ph = poissonPmf(i, lambdaHome)
            for (j in 0..maxGoals) {
                val p = ph * poissonPmf(j, lambdaAway)
                grid.add(Cell(i, j, p))
                total += p
                when {
                    i > j -> winH += p
                    i == j -> draw += p
                    else -> winA += p
                }
            }
        }

        val sorted = grid.sortedWith(compareByDescending<Cell> { it.prob }.thenBy { it.h + it.a })

        val lambdaTotal = lambdaHome + lambdaAway
        fun poissonCdfRaw(k: Int, lam: Double): Double {
            var sum = 0.0
            var term = exp(-lam)
            sum += term
            for (idx in 1..k) {
                term *= lam / idx.toDouble()
                sum += term
            }
            return min(1.0, max(0.0, sum))
        }
        val over05Exact = min(1.0, max(0.0, 1.0 - poissonCdfRaw(0, lambdaTotal)))
        val over15Exact = min(1.0, max(0.0, 1.0 - poissonCdfRaw(1, lambdaTotal)))
        val over25Exact = min(1.0, max(0.0, 1.0 - poissonCdfRaw(2, lambdaTotal)))
        val over35Exact = min(1.0, max(0.0, 1.0 - poissonCdfRaw(3, lambdaTotal)))
        val over45Exact = min(1.0, max(0.0, 1.0 - poissonCdfRaw(4, lambdaTotal)))
        val bttsExact = min(1.0, max(0.0, (1.0 - exp(-lambdaHome)) * (1.0 - exp(-lambdaAway))))
        var bestRangeStart = 0
        var bestRangeProb = -1.0
        val maxRange = max(12, kotlin.math.ceil(lambdaTotal + 4.0 * kotlin.math.sqrt(max(lambdaTotal, 1.0))).toInt())
        for (r in 0..maxRange) {
            val pairP = poissonPmf(r, lambdaTotal) + poissonPmf(r + 1, lambdaTotal)
            if (pairP > bestRangeProb) {
                bestRangeProb = pairP
                bestRangeStart = r
            }
        }

        val p1Raw = winH * 100.0
        val pxRaw = draw * 100.0
        val p2Raw = winA * 100.0
        val top3 = sorted.take(3).map {
            ExactScoreProb("${it.h} - ${it.a}", String.format(Locale.US, "%.2f%%", it.prob * 100.0))
        }

        return PoissonSummary(
            maxGoalsGrid = maxGoals,
            massCapturedPct = (total * 100000.0).roundToInt() / 1000.0,
            p1Raw = p1Raw,
            pxRaw = pxRaw,
            p2Raw = p2Raw,
            p1 = round1(p1Raw),
            px = round1(pxRaw),
            p2 = round1(p2Raw),
            p1X = round1(p1Raw + pxRaw),
            pX2 = round1(pxRaw + p2Raw),
            p12 = round1(p1Raw + p2Raw),
            over05Pct = round1(over05Exact * 100.0),
            over15Pct = round1(over15Exact * 100.0),
            over25Pct = round1(over25Exact * 100.0),
            over35Pct = round1(over35Exact * 100.0),
            over45Pct = round1(over45Exact * 100.0),
            under05Pct = round1((1.0 - over05Exact) * 100.0),
            under15Pct = round1((1.0 - over15Exact) * 100.0),
            under25Pct = round1((1.0 - over25Exact) * 100.0),
            under35Pct = round1((1.0 - over35Exact) * 100.0),
            under45Pct = round1((1.0 - over45Exact) * 100.0),
            expectedTotalGoals = (lambdaTotal * 100.0).roundToInt() / 100.0,
            mostLikelyGoalsRange = "$bestRangeStart-${bestRangeStart + 1} buts",
            mostLikelyGoalsRangePct = round1(min(1.0, max(0.0, bestRangeProb)) * 100.0),
            bttsPct = round1(bttsExact * 100.0),
            bttsNoPct = round1(100.0 - round1(bttsExact * 100.0)),
            top3Scores = top3
        )
    }

    private fun formatHalfTimeSummary(htPoisson: PoissonSummary, htHomeCount: Int, htAwayCount: Int, hHtAvgFor: Double = -1.0, hHtAvgAg: Double = -1.0, aHtAvgFor: Double = -1.0, aHtAvgAg: Double = -1.0): String {
        val htU05 = round1(100.0 - htPoisson.over05Pct)
        val htU15 = round1(100.0 - htPoisson.over15Pct)
        val htBttsYes = htPoisson.bttsPct
        val htBttsNo = round1(100.0 - htBttsYes)
        val htBttsSum = round1(htBttsYes + htBttsNo)
        return buildString {
            if (hHtAvgFor >= 0.0 && aHtAvgFor >= 0.0) {
                appendLine("• Moy. buts 1ère MT : Dom BP " + String.format(Locale.US, "%.2f", hHtAvgFor) + " / BC " + String.format(Locale.US, "%.2f", hHtAvgAg) + " (" + htHomeCount + "M) | Ext BP " + String.format(Locale.US, "%.2f", aHtAvgFor) + " / BC " + String.format(Locale.US, "%.2f", aHtAvgAg) + " (" + htAwayCount + "M)")
            }
            appendLine("• 1 / N / 2 (1ère MT) : 1 = " + String.format(Locale.US, "%.1f", htPoisson.p1) + "% | N = " + String.format(Locale.US, "%.1f", htPoisson.px) + "% | 2 = " + String.format(Locale.US, "%.1f", htPoisson.p2) + "%")
            appendLine("• Double chance 1ère MT : 1X = " + String.format(Locale.US, "%.1f", htPoisson.p1X) + "% | X2 = " + String.format(Locale.US, "%.1f", htPoisson.pX2) + "% | 12 = " + String.format(Locale.US, "%.1f", htPoisson.p12) + "%")
            appendLine("• Total buts attendu 1ère MT : " + String.format(Locale.US, "%.2f", htPoisson.expectedTotalGoals))
            appendLine("• But 1ère MT : OUI = " + String.format(Locale.US, "%.1f", htPoisson.over05Pct) + "%  |  NON = " + String.format(Locale.US, "%.1f", htU05) + "%  (OUI+NON=" + String.format(Locale.US, "%.1f", round1(htPoisson.over05Pct + htU05)) + "%)")
            appendLine("• Plus de 0,5 but : " + String.format(Locale.US, "%.1f", htPoisson.over05Pct) + "%  |  Moins de 0,5 but : " + String.format(Locale.US, "%.1f", htU05) + "%")
            appendLine("• Plus de 1,5 but : " + String.format(Locale.US, "%.1f", htPoisson.over15Pct) + "%  |  Moins de 1,5 but : " + String.format(Locale.US, "%.1f", htU15) + "%")
            appendLine("• BTTS 1ère MT : OUI = " + String.format(Locale.US, "%.1f", htBttsYes) + "%  |  NON = " + String.format(Locale.US, "%.1f", htBttsNo) + "%  (OUI+NON=" + String.format(Locale.US, "%.1f", htBttsSum) + "%)")
            if (hHtAvgFor >= 0.0 && aHtAvgFor >= 0.0) {
                val hScore = round1((1.0 - kotlin.math.exp(-max(0.0, hHtAvgFor))) * 100.0)
                val hCs = round1(kotlin.math.exp(-max(0.0, hHtAvgAg)) * 100.0)
                val aScore = round1((1.0 - kotlin.math.exp(-max(0.0, aHtAvgFor))) * 100.0)
                val aCs = round1(kotlin.math.exp(-max(0.0, aHtAvgAg)) * 100.0)
                appendLine("• Analyse séparée des 2 équipes (1ère MT) :")
                appendLine("  - Domicile (" + htHomeCount + "M) : Marquer 1MT " + String.format(Locale.US, "%.1f", hScore) + "% | Clean sheet " + String.format(Locale.US, "%.1f", hCs) + "%")
                appendLine("  - Extérieur (" + htAwayCount + "M) : Marquer 1MT " + String.format(Locale.US, "%.1f", aScore) + "% | Clean sheet " + String.format(Locale.US, "%.1f", aCs) + "%")
            }
            appendLine("• 3 scores exacts estimés à la mi-temps :")
            htPoisson.top3Scores.forEachIndexed { idx, sc ->
                append("  #" + (idx + 1) + "  " + sc.score + " (" + sc.probability + ")")
                if (idx < htPoisson.top3Scores.lastIndex) appendLine()
            }
            if (htHomeCount > 0 || htAwayCount > 0) {
                append("\n• Source : score.halfTime officiel (" + htHomeCount + "M Dom / " + htAwayCount + "M Ext)")
            }
        }
    }

    private data class ConfidenceIndexResult(
        val score: Int,
        val label: String,
        val breakdownText: String
    )

    private fun computeDataConfidenceIndex(homeForm: TeamForm, awayForm: TeamForm, hasRealHT: Boolean): ConfidenceIndexResult {
        val ftAvail = if (homeForm.count >= 2 && awayForm.count >= 2) 15 else 0
        val venueAvail = (if (homeForm.homeMatchesCount >= 1) 2.5 else 0.0) + (if (awayForm.awayMatchesCount >= 1) 2.5 else 0.0)
        val htAvail = if (hasRealHT) 5.0 else min(5.0, ((homeForm.halfTimeCount + awayForm.halfTimeCount) / 10.0) * 5.0)
        val dataAvailability = min(30, (ftAvail + 5.0 + venueAvail + htAvail).roundToInt())

        val sampleComp = ((homeForm.count + awayForm.count) / 10.0) * 26.0
        val venueBonus = (if (homeForm.homeMatchesCount >= 2) 2.0 else 0.0) + (if (awayForm.awayMatchesCount >= 2) 2.0 else 0.0)
        val historyQuality = min(30, (sampleComp + venueBonus).roundToInt())

        val avgStd = ((homeForm.totalGoalsStdDev ?: 2.0) + (awayForm.totalGoalsStdDev ?: 2.0)) / 2.0
        val dispScore = max(0.0, min(12.0, 12.0 - max(0.0, avgStd - 1.2) * 3.5))
        val hDiff = homeForm.homeAvgGoalsFor?.let { abs(it - homeForm.avgGoalsForRaw) } ?: 1.0
        val aDiff = awayForm.awayAvgGoalsFor?.let { abs(it - awayForm.avgGoalsForRaw) } ?: 1.0
        val venueCons = max(0.0, min(8.0, 8.0 - ((hDiff + aDiff) / 2.0) * 2.5))
        val statConsistency = min(20, (dispScore + venueCons).roundToInt())

        val ages = listOfNotNull(homeForm.dataAgeDays, awayForm.dataAgeDays)
        val maxAge = ages.maxOrNull() ?: 999
        val freshness = when {
            maxAge <= 7 -> 20
            maxAge <= 14 -> 16
            maxAge <= 30 -> 11
            maxAge <= 60 -> 6
            maxAge <= 120 -> 3
            else -> 1
        }
        val total = (dataAvailability + historyQuality + statConsistency + freshness).coerceIn(0, 100)
        val label = when {
            total >= 80 -> "Données très fiables"
            total >= 60 -> "Données fiables"
            total >= 40 -> "Données partielles"
            else -> "Données limitées"
        }
        val breakdown = "Disponibilité $dataAvailability/30 • Qualité 5M $historyQuality/30 • Cohérence $statConsistency/20 • Fraîcheur $freshness/20"
        return ConfidenceIndexResult(total, label, breakdown)
    }

    private fun parseUtcDateMs(utcDate: String?): Long? {
        if (utcDate.isNullOrBlank()) return null
        val cleaned = utcDate.trim()
        val formats = arrayOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd"
        )
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                sdf.isLenient = false
                val target = if (pattern == "yyyy-MM-dd'T'HH:mm:ss" && cleaned.length >= 19) cleaned.substring(0, 19) else cleaned
                val parsed = sdf.parse(target)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun getTodayOuagaDateKey(): String {
        val tz = TimeZone.getTimeZone("Africa/Ouagadougou")
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = tz
        return sdf.format(Date())
    }

    private fun addDeduplicatedMatch(
        mergedById: LinkedHashMap<String, JsonObject>,
        idByFixtureKey: MutableMap<String, String>,
        obj: JsonObject
    ) {
        val mId = obj.get("id")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: return
        val utc = obj.get("utcDate")?.takeIf { !it.isJsonNull }?.asString
        val serverDateKey = obj.get("ouagaDateKey")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
        val serverKickoff = obj.get("kickoffTimeOuaga")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.matches(Regex("\\d{2}:\\d{2}")) }
        val dk = serverDateKey ?: formatDateKeyOuaga(utc)
        val ko = serverKickoff ?: formatKickoffTimeOuaga(utc)
        val homeObj = obj.safeObj("homeTeam")
        val awayObj = obj.safeObj("awayTeam")
        val homeName = (homeObj?.get("name")?.takeIf { !it.isJsonNull }?.asString ?: homeObj?.get("shortName")?.takeIf { !it.isJsonNull }?.asString ?: "").trim().lowercase(Locale.US)
        val awayName = (awayObj?.get("name")?.takeIf { !it.isJsonNull }?.asString ?: awayObj?.get("shortName")?.takeIf { !it.isJsonNull }?.asString ?: "").trim().lowercase(Locale.US)
        val fixtureKey = "$dk|$ko|$homeName|$awayName"
        val existingId = idByFixtureKey[fixtureKey]
        if (existingId != null && existingId != mId) {
            mergedById.remove(existingId)
        }
        mergedById[mId] = obj
        idByFixtureKey[fixtureKey] = mId
    }

    private fun formatShortDateUtc(utcDate: String?): String {
        val ms = parseUtcDateMs(utcDate) ?: return ""
        val sdf = SimpleDateFormat("dd/MM", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("Africa/Ouagadougou")
        return sdf.format(Date(ms))
    }

    private fun formatMatchDateTimeOuaga(utcDate: String?): String {
        val ms = parseUtcDateMs(utcDate)
        if (ms == null) return utcDate?.replace("T", " ")?.take(16) ?: "--/-- --:--"
        val sdf = SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE)
        sdf.timeZone = TimeZone.getTimeZone("Africa/Ouagadougou")
        return "${sdf.format(Date(ms))} GMT"
    }

    private fun formatDateKeyOuaga(utcDate: String?): String {
        val ms = parseUtcDateMs(utcDate) ?: return ""
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("Africa/Ouagadougou")
        return sdf.format(Date(ms))
    }

    private fun formatKickoffTimeOuaga(utcDate: String?): String {
        val ms = parseUtcDateMs(utcDate) ?: return "--:--"
        val sdf = SimpleDateFormat("HH:mm", Locale.FRANCE)
        sdf.timeZone = TimeZone.getTimeZone("Africa/Ouagadougou")
        return sdf.format(Date(ms))
    }

    private fun formatCurrentTimeGmtOuaga(): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.FRANCE)
        sdf.timeZone = TimeZone.getTimeZone("Africa/Ouagadougou")
        return "${sdf.format(Date())} GMT"
    }

    private fun resolveContinentName(serverContinent: String?, areaName: String, compName: String): String {
        val srv = serverContinent?.trim().orEmpty()
        if (srv in listOf("Europe", "Afrique", "Asie", "Amérique du Nord", "Amérique du Sud", "Océanie", "International")) {
            return srv
        }
        val norm = "$areaName $compName".lowercase(Locale.US)
        return when {
            norm.contains("world cup") || norm.contains("coupe du monde") || norm.contains("fifa") || areaName.equals("World", ignoreCase = true) -> "International"
            norm.contains("africa") || norm.contains("afrique") || norm.contains("caf") || norm.contains("burkina") || norm.contains("egypt") || norm.contains("morocco") || norm.contains("tunisia") || norm.contains("algeria") || norm.contains("senegal") || norm.contains("nigeria") || norm.contains("ghana") || norm.contains("cameroon") || norm.contains("south africa") || norm.contains("mali") -> "Afrique"
            norm.contains("asia") || norm.contains("asie") || norm.contains("afc") || norm.contains("japan") || norm.contains("korea") || norm.contains("saudi") || norm.contains("china") || norm.contains("qatar") || norm.contains("iran") || norm.contains("india") -> "Asie"
            norm.contains("concacaf") || norm.contains("mls") || norm.contains("north america") || norm.contains("central america") || norm.contains("usa") || norm.contains("united states") || norm.contains("mexico") || norm.contains("canada") -> "Amérique du Nord"
            norm.contains("south america") || norm.contains("conmebol") || norm.contains("brazil") || norm.contains("argentina") || norm.contains("uruguay") || norm.contains("colombia") || norm.contains("chile") || norm.contains("peru") || norm.contains("libertadores") || norm.contains("brasileir") -> "Amérique du Sud"
            norm.contains("oceania") || norm.contains("ofc") || norm.contains("australia") || norm.contains("new zealand") || norm.contains("fiji") -> "Océanie"
            norm.contains("europe") || norm.contains("uefa") || norm.contains("england") || norm.contains("france") || norm.contains("spain") || norm.contains("italy") || norm.contains("germany") || norm.contains("portugal") || norm.contains("netherlands") || norm.contains("belgium") || norm.contains("scotland") || norm.contains("championship") || norm.contains("premier league") || norm.contains("laliga") || norm.contains("primera") || norm.contains("serie a") || norm.contains("bundesliga") || norm.contains("ligue 1") || norm.contains("eredivisie") -> "Europe"
            else -> "International"
        }
    }

    private fun isValidMatchJson(obj: JsonObject?): Boolean {
        if (obj == null) return false
        val idVal = try {
            obj.get("id")?.takeIf { !it.isJsonNull }?.asString?.toLongOrNull() ?: -1L
        } catch (_: Exception) {
            -1L
        }
        if (idVal <= 0L) return false
        val utc = obj.get("utcDate")?.takeIf { !it.isJsonNull }?.asString ?: return false
        if (parseUtcDateMs(utc) == null) return false
        val homeObj = obj.safeObj("homeTeam") ?: return false
        val awayObj = obj.safeObj("awayTeam") ?: return false
        val hName = homeObj.get("name")?.takeIf { !it.isJsonNull }?.asString
            ?: homeObj.get("shortName")?.takeIf { !it.isJsonNull }?.asString ?: ""
        val aName = awayObj.get("name")?.takeIf { !it.isJsonNull }?.asString
            ?: awayObj.get("shortName")?.takeIf { !it.isJsonNull }?.asString ?: ""
        return hName.isNotBlank() && aName.isNotBlank()
    }

    private fun sanitizeHttpsUrl(raw: String?): String? {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isBlank() || cleaned.length > 500) return null
        if (!cleaned.startsWith("https://", ignoreCase = true)) return null
        if (cleaned.any { it.isWhitespace() }) return null
        return cleaned
    }

    private fun mapMatchStatusLabel(rawStatus: String?): String {
        return when (rawStatus?.uppercase(Locale.US)) {
            "IN_PLAY", "LIVE" -> "🔴 EN DIRECT"
            "PAUSED", "HALFTIME" -> "🔴 MI-TEMPS"
            "TIMED", "SCHEDULED" -> "⏰ À venir"
            "FINISHED" -> "✓ Terminé"
            "POSTPONED" -> "⏸ Reporté"
            "SUSPENDED" -> "⏸ Suspendu"
            "CANCELLED" -> "✕ Annulé"
            else -> rawStatus ?: "Officiel"
        }
    }

    private fun computeTeamLast5Form(
        teamId: Long,
        teamName: String,
        finishedMatches: List<JsonObject>
    ): TeamForm {
        val nowMs = System.currentTimeMillis()
        val seenIds = mutableSetOf<Long>()
        val seenComposite = mutableSetOf<String>()
        val validatedPairs = finishedMatches.mapNotNull { m ->
            val status = m.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
            if (status != "FINISHED") return@mapNotNull null

            val utcStr = m.get("utcDate")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: m.get("date")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
            val dateMs = parseUtcDateMs(utcStr) ?: return@mapNotNull null
            if (dateMs > nowMs) return@mapNotNull null

            val ft = m.safeObj("score")?.safeObj("fullTime") ?: return@mapNotNull null
            val hGoals = parseStrictNonNegInt(ft.get("home")) ?: return@mapNotNull null
            val aGoals = parseStrictNonNegInt(ft.get("away")) ?: return@mapNotNull null

            val homeObj = m.safeObj("homeTeam")
            val awayObj = m.safeObj("awayTeam")
            val hId = homeObj?.get("id")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong ?: -1L
            val aId = awayObj?.get("id")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong ?: -1L
            val hName = homeObj?.get("name")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
            val aName = awayObj?.get("name")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""

            val belongsToTeam = if (teamId > 0L && hId > 0L && aId > 0L) {
                hId != aId && ((hId == teamId) != (aId == teamId))
            } else {
                teamName.isNotBlank() && ((hName == teamName) != (aName == teamName))
            }
            if (!belongsToTeam) return@mapNotNull null

            val matchId = m.get("id")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong ?: -1L
            val dayKey = formatDateKeyOuaga(utcStr)
            val compKey = "$dayKey|${if (hId > 0L) hId else hName.lowercase(Locale.US)}|${if (aId > 0L) aId else aName.lowercase(Locale.US)}"
            if (matchId > 0L && !seenIds.add(matchId)) return@mapNotNull null
            if (!seenComposite.add(compKey)) return@mapNotNull null

            dateMs to m
        }.sortedByDescending { it.first }
        var venueHomeTotal = 0
        var venueHomeWins = 0
        var venueHomeGfSum = 0
        var venueHomeGaSum = 0
        var venueAwayTotal = 0
        var venueAwayWins = 0
        var venueAwayGfSum = 0
        var venueAwayGaSum = 0
        for (pair in validatedPairs) {
            val vm = pair.second
            val hObj = vm.safeObj("homeTeam")
            val hIdV = hObj?.get("id")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong ?: -1L
            val aIdV = vm.safeObj("awayTeam")?.get("id")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong ?: -1L
            val hNameV = hObj?.get("name")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
            val isHomeV = if (teamId > 0L && hIdV > 0L && aIdV > 0L) (hIdV == teamId) else (hNameV == teamName)
            val ftV = vm.safeObj("score")?.safeObj("fullTime") ?: continue
            val hGV = ftV.safeInt("home") ?: continue
            val aGV = ftV.safeInt("away") ?: continue
            if (isHomeV) {
                venueHomeTotal++
                venueHomeGfSum += hGV
                venueHomeGaSum += aGV
                if (hGV > aGV) venueHomeWins++
            } else {
                venueAwayTotal++
                venueAwayGfSum += aGV
                venueAwayGaSum += hGV
                if (aGV > hGV) venueAwayWins++
            }
        }
        val homeWinPctReal: Double? = if (venueHomeTotal > 0) ((venueHomeWins.toDouble() / venueHomeTotal) * 100.0).roundToInt().toDouble() else null
        val awayWinPctReal: Double? = if (venueAwayTotal > 0) ((venueAwayWins.toDouble() / venueAwayTotal) * 100.0).roundToInt().toDouble() else null
        val homeAvgGfReal: Double? = if (venueHomeTotal > 0) ((venueHomeGfSum.toDouble() / venueHomeTotal) * 100.0).roundToInt() / 100.0 else null
        val homeAvgGaReal: Double? = if (venueHomeTotal > 0) ((venueHomeGaSum.toDouble() / venueHomeTotal) * 100.0).roundToInt() / 100.0 else null
        val awayAvgGfReal: Double? = if (venueAwayTotal > 0) ((venueAwayGfSum.toDouble() / venueAwayTotal) * 100.0).roundToInt() / 100.0 else null
        val awayAvgGaReal: Double? = if (venueAwayTotal > 0) ((venueAwayGaSum.toDouble() / venueAwayTotal) * 100.0).roundToInt() / 100.0 else null
        val matched = validatedPairs.take(5).map { it.second }

        var wins = 0
        var draws = 0
        var losses = 0
        var gf = 0
        var ga = 0
        var over15Matches = 0
        var htCount = 0
        var htGf = 0
        var htGa = 0
        val formChars = mutableListOf<String>()
        val recentResults = mutableListOf<String>()

        for (m in matched) {
            val homeObj = m.safeObj("homeTeam")
            val awayObj = m.safeObj("awayTeam")
            val hId = homeObj?.get("id")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong ?: -1L
            val aId = awayObj?.get("id")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong ?: -1L
            val hName = homeObj?.get("name")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
            val isHome = if (teamId > 0L && hId > 0L && aId > 0L) (hId == teamId) else (hName == teamName)

            val ft = m.safeObj("score")?.safeObj("fullTime") ?: continue
            val hGoals = ft.safeInt("home") ?: continue
            val aGoals = ft.safeInt("away") ?: continue
            val teamG = if (isHome) hGoals else aGoals
            val oppG = if (isHome) aGoals else hGoals
            gf += teamG
            ga += oppG
            if (teamG + oppG >= 2) over15Matches++

            val ht = m.safeObj("score")?.safeObj("halfTime")
            val htH = parseStrictNonNegInt(ht?.get("home"))
            val htA = parseStrictNonNegInt(ht?.get("away"))
            if (htH != null && htA != null && htH <= hGoals && htA <= aGoals) {
                htCount++
                htGf += if (isHome) htH else htA
                htGa += if (isHome) htA else htH
            }

            val resChar = when {
                teamG > oppG -> {
                    wins++
                    "V"
                }
                teamG == oppG -> {
                    draws++
                    "N"
                }
                else -> {
                    losses++
                    "D"
                }
            }
            formChars.add(resChar)
            val datePrefix = formatShortDateUtc(m.get("utcDate")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: m.get("date")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString)
            val oppName = if (isHome) {
                awayObj?.get("name")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: awayObj?.get("shortName")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Adv"
            } else {
                homeObj?.get("name")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: homeObj?.get("shortName")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Adv"
            }
            val datePart = if (datePrefix.isNotEmpty()) "$datePrefix • " else ""
            recentResults.add("$datePart${if (isHome) "Dom" else "Ext"} vs $oppName : $teamG-$oppG ($resChar)")
        }
        val n = matched.size
        val avgGFRaw = if (n > 0) gf.toDouble() / n else 0.0
        val avgGARaw = if (n > 0) ga.toDouble() / n else 0.0
        val avgGF = (avgGFRaw * 100.0).roundToInt() / 100.0
        val avgGA = (avgGARaw * 100.0).roundToInt() / 100.0
        val totList = matched.mapNotNull { tm ->
            val ftm = tm.safeObj("score")?.safeObj("fullTime") ?: return@mapNotNull null
            val hT = ftm.safeInt("home") ?: return@mapNotNull null
            val aT = ftm.safeInt("away") ?: return@mapNotNull null
            hT + aT
        }
        val stdDev: Double? = if (totList.size >= 2) {
            val meanT = totList.average()
            val vari = totList.sumOf { (it - meanT) * (it - meanT) } / totList.size
            (kotlin.math.sqrt(vari) * 100.0).roundToInt() / 100.0
        } else null
        val newestMs = if (validatedPairs.isNotEmpty()) validatedPairs.first().first else null
        val newestUtc = if (matched.isNotEmpty()) matched.first().get("utcDate")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString else null
        val ageDays = newestMs?.let { max(0L, (nowMs - it) / 86_400_000L).toInt() }
        return TeamForm(
            count = n,
            wins = wins,
            draws = draws,
            losses = losses,
            goalsFor = gf,
            goalsAgainst = ga,
            avgGoalsFor = avgGF,
            avgGoalsAgainst = avgGA,
            halfTimeCount = htCount,
            halfTimeGoalsFor = htGf,
            halfTimeGoalsAgainst = htGa,
            formString = if (formChars.isNotEmpty()) formChars.joinToString("-") else "Indisponible",
            recentResults = recentResults,
            formResults = formChars.toList(),
            homeMatchesCount = venueHomeTotal,
            homeWinsCount = venueHomeWins,
            homeWinRatePct = homeWinPctReal,
            awayMatchesCount = venueAwayTotal,
            awayWinsCount = venueAwayWins,
            awayWinRatePct = awayWinPctReal,
            over15MatchesCount = over15Matches,
            over15RatePct = if (n > 0) ((over15Matches.toDouble() / n) * 100.0).roundToInt() else null,
            homeAvgGoalsFor = homeAvgGfReal,
            homeAvgGoalsAgainst = homeAvgGaReal,
            awayAvgGoalsFor = awayAvgGfReal,
            awayAvgGoalsAgainst = awayAvgGaReal,
            avgGoalsForRaw = avgGFRaw,
            avgGoalsAgainstRaw = avgGARaw,
            totalGoalsStdDev = stdDev,
            mostRecentMatchUtc = newestUtc,
            dataAgeDays = ageDays
        )
    }

    private fun computeLocalPoissonAnalysis(
        matchId: String,
        competition: String,
        utcDate: String,
        homeId: Long,
        homeName: String,
        awayId: Long,
        awayName: String,
        finishedMatches: List<JsonObject>
    ): MatchAnalysisDetail {
        val homeForm = computeTeamLast5Form(homeId, homeName, finishedMatches)
        val awayForm = computeTeamLast5Form(awayId, awayName, finishedMatches)

        if (homeForm.count < 2 || awayForm.count < 2) {
            return MatchAnalysisDetail(
                matchId = matchId,
                matchName = "$homeName vs $awayName",
                competition = competition,
                utcDate = utcDate,
                insufficientData = true,
                reason = "Données insuffisantes pour cette analyse (${homeForm.count}/5 matchs terminés pour $homeName, ${awayForm.count}/5 pour $awayName). Aucune statistique inventée.",
                lambdaHome = 0.0,
                lambdaAway = 0.0,
                homeForm = homeForm,
                awayForm = awayForm,
                homeTactical = TacticalRatings(0, null, 0),
                awayTactical = TacticalRatings(0, null, 0),
                prob1 = 0.0,
                probX = 0.0,
                prob2 = 0.0,
                prob1X = 0.0,
                probX2 = 0.0,
                prob12 = 0.0,
                exactScores = emptyList(),
                halfTimePrediction = "Données insuffisantes",
                halfTimeSourceNote = "Données insuffisantes : scores officiels score.halfTime indisponibles.",
                over15Pct = 0.0,
                over25Pct = 0.0,
                bttsPct = 0.0,
                confidencePercent = 0,
                cornersNote = "Données indisponibles : corners, possession, passes et compositions non fournis par football-data.org V4 (jamais inventés).",
                source = "football-data.org V4",
                updatedAtUtc = formatCurrentTimeGmtOuaga()
            )
        }

        val rawPoolAvg = (homeForm.avgGoalsForRaw + homeForm.avgGoalsAgainstRaw + awayForm.avgGoalsForRaw + awayForm.avgGoalsAgainstRaw) / 4.0
        val baselineGoals = min(2.2, max(0.75, if (rawPoolAvg > 0.0) rawPoolAvg else 1.25))

        val lambdaHomeRaw = min(4.5, max(0.15, baselineGoals * (homeForm.avgGoalsForRaw / baselineGoals) * (awayForm.avgGoalsAgainstRaw / baselineGoals) * 1.08))
        val lambdaAwayRaw = min(4.5, max(0.15, baselineGoals * (awayForm.avgGoalsForRaw / baselineGoals) * (homeForm.avgGoalsAgainstRaw / baselineGoals) * 0.94))

        val poisson = computePoissonDistribution(lambdaHomeRaw, lambdaAwayRaw)

        val hasRealHT = homeForm.halfTimeCount >= 2 && awayForm.halfTimeCount >= 2
        val htPick: String
        val htNote: String
        val htSummary: String
        if (hasRealHT) {
            val lambdaHtHomeRaw = min(2.5, max(0.1, ((homeForm.halfTimeGoalsFor.toDouble() / homeForm.halfTimeCount) + (awayForm.halfTimeGoalsAgainst.toDouble() / awayForm.halfTimeCount)) / 2.0))
            val lambdaHtAwayRaw = min(2.5, max(0.1, ((awayForm.halfTimeGoalsFor.toDouble() / awayForm.halfTimeCount) + (homeForm.halfTimeGoalsAgainst.toDouble() / homeForm.halfTimeCount)) / 2.0))
            val htPoisson = computePoissonDistribution(lambdaHtHomeRaw, lambdaHtAwayRaw)
            htPick = when {
                htPoisson.over05Pct >= 70.0 -> "Plus de 0,5 but 1ère MT (${htPoisson.over05Pct}%)"
                htPoisson.p1X >= 75.0 && htPoisson.p1Raw >= htPoisson.p2Raw -> "$homeName ou Nul 1ère MT (${htPoisson.p1X}%)"
                htPoisson.pX2 >= 75.0 && htPoisson.p2Raw > htPoisson.p1Raw -> "Nul ou $awayName 1ère MT (${htPoisson.pX2}%)"
                else -> "Moins de 1,5 but 1ère MT (${String.format(Locale.US, "%.1f", 100.0 - htPoisson.over15Pct)}%)"
            }
            htNote = "Calculé uniquement sur les scores officiels score.halfTime football-data.org V4 (${homeForm.halfTimeCount}M Dom / ${awayForm.halfTimeCount}M Ext) — jamais sur les scores finaux."
            htSummary = formatHalfTimeSummary(htPoisson, homeForm.halfTimeCount, awayForm.halfTimeCount, homeForm.halfTimeGoalsFor.toDouble() / homeForm.halfTimeCount, homeForm.halfTimeGoalsAgainst.toDouble() / homeForm.halfTimeCount, awayForm.halfTimeGoalsFor.toDouble() / awayForm.halfTimeCount, awayForm.halfTimeGoalsAgainst.toDouble() / awayForm.halfTimeCount)
        } else {
            htPick = "Données insuffisantes"
            htNote = "Données insuffisantes : scores officiels score.halfTime indisponibles (< 2 matchs valides par équipe). Aucun score final utilisé."
            htSummary = ""
        }

        val hAtk = min(96, max(35, (44.0 + homeForm.avgGoalsForRaw * 18.0).roundToInt()))
        val hDef = min(96, max(35, (92.0 - homeForm.avgGoalsAgainstRaw * 17.0).roundToInt()))
        val aAtk = min(96, max(35, (44.0 + awayForm.avgGoalsForRaw * 18.0).roundToInt()))
        val aDef = min(96, max(35, (92.0 - awayForm.avgGoalsAgainstRaw * 17.0).roundToInt()))

        val confIdx = computeDataConfidenceIndex(homeForm, awayForm, hasRealHT)

        return MatchAnalysisDetail(
            matchId = matchId,
            matchName = "$homeName vs $awayName",
            competition = competition,
            utcDate = utcDate,
            insufficientData = false,
            reason = null,
            lambdaHome = lambdaHomeRaw,
            lambdaAway = lambdaAwayRaw,
            homeForm = homeForm,
            awayForm = awayForm,
            homeTactical = TacticalRatings(hAtk, null, hDef),
            awayTactical = TacticalRatings(aAtk, null, aDef),
            prob1 = poisson.p1,
            probX = poisson.px,
            prob2 = poisson.p2,
            prob1X = poisson.p1X,
            probX2 = poisson.pX2,
            prob12 = poisson.p12,
            exactScores = poisson.top3Scores,
            halfTimePrediction = htPick,
            halfTimeSourceNote = htNote,
            halfTimeAvailable = hasRealHT,
            halfTimeSummaryText = htSummary,
            over15Pct = poisson.over15Pct,
            over25Pct = poisson.over25Pct,
            bttsPct = poisson.bttsPct,
            bttsNoPct = poisson.bttsNoPct,
            over05Pct = poisson.over05Pct,
            under05Pct = poisson.under05Pct,
            under15Pct = poisson.under15Pct,
            under25Pct = poisson.under25Pct,
            over35Pct = poisson.over35Pct,
            under35Pct = poisson.under35Pct,
            over45Pct = poisson.over45Pct,
            under45Pct = poisson.under45Pct,
            expectedTotalGoals = poisson.expectedTotalGoals,
            mostLikelyGoalsRange = poisson.mostLikelyGoalsRange,
            mostLikelyGoalsRangePct = poisson.mostLikelyGoalsRangePct,
            confidencePercent = confIdx.score,
            cornersNote = "Données indisponibles : corners, possession, passes et compositions non fournis par football-data.org V4 (jamais inventés).",
            source = "football-data.org V4",
            updatedAtUtc = formatCurrentTimeGmtOuaga(),
            confidenceLabel = confIdx.label,
            confidenceBreakdownText = confIdx.breakdownText,
            maxGoalsGrid = poisson.maxGoalsGrid,
            probabilityMassCapturedPct = poisson.massCapturedPct,
            numericalTolerancePct = 0.2
        )
    }

    private fun parsePctDouble(str: String?): Double {
        return str?.replace("%", "")?.trim()?.replace(",", ".")?.toDoubleOrNull() ?: 0.0
    }
    private fun parsePctString(str: String?): Int = parsePctDouble(str).roundToInt()

    fun buildMatchAnalysisFromForms(
        matchId: String,
        homeName: String,
        awayName: String,
        homeForm: TeamForm,
        awayForm: TeamForm
    ): MatchAnalysis {
        val homeParsed = MatchAnalysisCalculator.parseResults(
            formResults = homeForm.formResults,
            formString = homeForm.formString,
            recentResults = homeForm.recentResults
        )
        val awayParsed = MatchAnalysisCalculator.parseResults(
            formResults = awayForm.formResults,
            formString = awayForm.formString,
            recentResults = awayForm.recentResults
        )
        val homeSummary = TeamFormSummary(
            teamName = homeName,
            results = homeParsed,
            avgGoalsScored = homeForm.avgGoalsFor,
            avgGoalsConceded = homeForm.avgGoalsAgainst,
            over15MatchesCount = homeForm.over15MatchesCount,
            over15RatePct = homeForm.over15RatePct,
            venueMatchesCount = homeForm.homeMatchesCount,
            venueWinsCount = homeForm.homeWinsCount,
            venueWinRatePct = homeForm.homeWinRatePct,
            venueAvgGoalsScored = homeForm.homeAvgGoalsFor,
            venueAvgGoalsConceded = homeForm.homeAvgGoalsAgainst
        )
        val awaySummary = TeamFormSummary(
            teamName = awayName,
            results = awayParsed,
            avgGoalsScored = awayForm.avgGoalsFor,
            avgGoalsConceded = awayForm.avgGoalsAgainst,
            over15MatchesCount = awayForm.over15MatchesCount,
            over15RatePct = awayForm.over15RatePct,
            venueMatchesCount = awayForm.awayMatchesCount,
            venueWinsCount = awayForm.awayWinsCount,
            venueWinRatePct = awayForm.awayWinRatePct,
            venueAvgGoalsScored = awayForm.awayAvgGoalsFor,
            venueAvgGoalsConceded = awayForm.awayAvgGoalsAgainst
        )
        return MatchAnalysisCalculator.analyze(matchId, homeSummary, awaySummary)
    }

    private fun parseTeamFormFromJson(obj: JsonObject?): TeamForm {
        if (obj == null) return TeamForm(0, 0, 0, 0, 0, 0, 0.0, 0.0, 0, 0, 0, "Indisponible", emptyList())
        val recent = mutableListOf<String>()
        obj.safeArr("recentResults")?.forEach { it.safeAsStr()?.let { v -> recent.add(v) } }
        val parsedResults = mutableListOf<String>()
        obj.safeArr("formResults")?.forEach { el ->
            if (!el.isJsonNull && el.isJsonPrimitive) parsedResults.add(el.asString)
        }
        val rawFormStr = obj.get("formString")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Indisponible"
        return TeamForm(
            count = obj.get("matchesCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            wins = obj.get("wins")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            draws = obj.get("draws")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            losses = obj.get("losses")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            goalsFor = obj.get("goalsFor")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            goalsAgainst = obj.get("goalsAgainst")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            avgGoalsFor = obj.get("avgGoalsFor")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0,
            avgGoalsAgainst = obj.get("avgGoalsAgainst")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0,
            halfTimeCount = obj.get("halfTimeMatchesCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            halfTimeGoalsFor = obj.get("halfTimeGoalsFor")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            halfTimeGoalsAgainst = obj.get("halfTimeGoalsAgainst")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            formString = rawFormStr,
            recentResults = recent,
            formResults = parsedResults,
            homeMatchesCount = obj.get("homeMatchesCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            homeWinsCount = obj.get("homeWinsCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            homeWinRatePct = obj.get("homeWinRatePct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble,
            awayMatchesCount = obj.get("awayMatchesCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            awayWinsCount = obj.get("awayWinsCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            awayWinRatePct = obj.get("awayWinRatePct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble,
            over15MatchesCount = obj.get("over15MatchesCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
            over15RatePct = obj.get("over15RatePct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt,
            homeAvgGoalsFor = obj.get("homeAvgGoalsFor")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble,
            homeAvgGoalsAgainst = obj.get("homeAvgGoalsAgainst")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble,
            awayAvgGoalsFor = obj.get("awayAvgGoalsFor")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble,
            awayAvgGoalsAgainst = obj.get("awayAvgGoalsAgainst")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble
        )
    }

    suspend fun fetchMatchAnalysis(ticket: PronoTicket): Pair<MatchAnalysisDetail?, String?> {
        val res = fetchMatchAnalysisWithMeta(ticket, forceRefresh = false)
        return Pair(res.detail, res.errorMessage)
    }

    suspend fun fetchMatchAnalysisWithMeta(
        ticket: PronoTicket,
        forceRefresh: Boolean = false
    ): AnalysisFetchResult = withContext(Dispatchers.IO) {
        val sub = ticket.matches.firstOrNull()
            ?: return@withContext AnalysisFetchResult(null, "Match introuvable dans ce ticket.")

        if (!forceRefresh) {
            val cached = analysisCache[sub.id]
            if (cached != null && (System.currentTimeMillis() - cached.savedAtMs) < ANALYSIS_CACHE_TTL_MS) {
                return@withContext AnalysisFetchResult(cached.detail, null, 0, fromCache = true)
            }
        }

        val existingFlight = inFlightAnalysisRequests[sub.id]
        if (existingFlight != null) {
            return@withContext existingFlight.await()
        }

        val remainingCooldown = getRemainingCooldownSeconds()
        if (remainingCooldown > 0) {
            return@withContext AnalysisFetchResult(
                detail = null,
                errorMessage = "Limitation API HTTP 429 active : réessayez dans ${remainingCooldown}s.",
                retryAfterSeconds = remainingCooldown
            )
        }

        val deferred = CompletableDeferred<AnalysisFetchResult>()
        val race = inFlightAnalysisRequests.putIfAbsent(sub.id, deferred)
        if (race != null) {
            return@withContext race.await()
        }

        val result = try {
            val fetched = executeFetchMatchAnalysis(ticket, sub, forceRefresh)
            if (fetched.detail != null) {
                archiveStore.saveAnalysisDetail(sub.id, fetched.detail, rawAnalysisJsonCache[sub.id])
                fetched
            } else {
                val offline = archiveStore.loadAnalysisDetail(sub.id)
                if (offline != null) {
                    AnalysisFetchResult(offline, null, 0, fromCache = true)
                } else {
                    fetched
                }
            }
        } catch (e: Exception) {
            val offline = archiveStore.loadAnalysisDetail(sub.id)
            if (offline != null) {
                AnalysisFetchResult(offline, null, 0, fromCache = true)
            } else {
                AnalysisFetchResult(null, "Impossible de charger l'analyse Poisson : ${e.message ?: "Erreur réseau"}")
            }
        } finally {
            inFlightAnalysisRequests.remove(sub.id, deferred)
        }
        deferred.complete(result)
        result
    }

    private fun executeFetchMatchAnalysis(
        ticket: PronoTicket,
        sub: SubMatch,
        forceRefresh: Boolean = false
    ): AnalysisFetchResult {
        val refreshSuffix = if (forceRefresh) "?refresh=1" else ""
        val prefs = Drabo73Application.instance.preferencesManager
        val ownerToken = if (prefs.isOwnerAdmin) prefs.ownerSessionToken else null
        val resp = httpGetWithMeta("/api/analyses/${sub.id}$refreshSuffix", ownerToken)
        val code = resp.code
        val body = resp.body

        if (code == 200) {
            val root = parseJsonObjectSafe(body, resp.contentType)
                ?: return AnalysisFetchResult(null, buildInvalidJsonErrorMessage("/api/analyses/${sub.id}", resp))
            val statusStr = root.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
            val successBool = root.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean ?: false
            if (statusStr != "OK" && !successBool) {
                val msg = root.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Erreur API football-data.org"
                return AnalysisFetchResult(null, msg)
            }
            val a = root.safeObj("analysis")
                if (a == null) {
                    val histObj = root.safeObj("history")
                    val probsObj = root.safeObj("probabilities")
                    val xgObj = root.safeObj("expectedGoals")
                    val exactArrFlat = root.safeArr("exactScores")
                    val hNode = histObj?.safeObj("home")
                    val aNode = histObj?.safeObj("away")
                    if (hNode == null || aNode == null) {
                        return AnalysisFetchResult(null, "Réponse incomplète du serveur (données d'analyse manquantes).")
                    }

                    val mObj = root.safeObj("match")
                    val hId = mObj?.get("homeTeamId")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong ?: -1L
                    val aId = mObj?.get("awayTeamId")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong ?: -1L
                    val hMatchesJson = hNode.safeArr("matches")?.mapNotNull { el ->
                        if (el.isJsonObject) el.asJsonObject else null
                    } ?: emptyList()
                    val aMatchesJson = aNode.safeArr("matches")?.mapNotNull { el ->
                        if (el.isJsonObject) el.asJsonObject else null
                    } ?: emptyList()
                    val homeFormFlat = computeTeamLast5Form(hId, sub.homeTeam, hMatchesJson)
                    val awayFormFlat = computeTeamLast5Form(aId, sub.awayTeam, aMatchesJson)
                    val matchTitle = "${mObj?.get("homeTeam")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: sub.homeTeam} vs ${mObj?.get("awayTeam")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: sub.awayTeam}"
                    val compFlat = mObj?.get("competition")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: sub.league
                    val utcFlat = mObj?.get("date")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ticket.dateDisplay
                    val cornersFlat = "Corners, possession et compositions non fournis par football-data.org v4 (jamais inventés)."

                    if (homeFormFlat.count < 2 || awayFormFlat.count < 2) {
                        val insDetail = MatchAnalysisDetail(
                            matchId = sub.id,
                            matchName = matchTitle,
                            competition = compFlat,
                            utcDate = utcFlat,
                            insufficientData = true,
                            reason = "Données insuffisantes pour cette analyse (${homeFormFlat.count} match(s) terminé(s) pour ${sub.homeTeam}, ${awayFormFlat.count} pour ${sub.awayTeam}).",
                            lambdaHome = 0.0,
                            lambdaAway = 0.0,
                            homeForm = homeFormFlat,
                            awayForm = awayFormFlat,
                            homeTactical = TacticalRatings(0, null, 0),
                            awayTactical = TacticalRatings(0, null, 0),
                            prob1 = 0.0, probX = 0.0, prob2 = 0.0, prob1X = 0.0, probX2 = 0.0, prob12 = 0.0,
                            exactScores = emptyList(),
                            halfTimePrediction = "Données insuffisantes",
                            halfTimeSourceNote = "Données insuffisantes : scores officiels score.halfTime indisponibles.",
                            over15Pct = 0.0, over25Pct = 0.0, bttsPct = 0.0,
                            confidencePercent = 0,
                            cornersNote = cornersFlat,
                            source = "football-data.org V4",
                            updatedAtUtc = formatCurrentTimeGmtOuaga()
                        )
                        return AnalysisFetchResult(insDetail, null)
                    }

                    val rawPoolAvgFlat = (homeFormFlat.avgGoalsForRaw + homeFormFlat.avgGoalsAgainstRaw + awayFormFlat.avgGoalsForRaw + awayFormFlat.avgGoalsAgainstRaw) / 4.0
                    val baselineFlat = min(2.2, max(0.75, if (rawPoolAvgFlat > 0.0) rawPoolAvgFlat else 1.25))
                    val lHRaw = min(4.5, max(0.15, baselineFlat * (homeFormFlat.avgGoalsForRaw / baselineFlat) * (awayFormFlat.avgGoalsAgainstRaw / baselineFlat) * 1.08))
                    val lARaw = min(4.5, max(0.15, baselineFlat * (awayFormFlat.avgGoalsForRaw / baselineFlat) * (homeFormFlat.avgGoalsAgainstRaw / baselineFlat) * 0.94))

                    val pDist = computePoissonDistribution(lHRaw, lARaw)
                    val hasRealHT = homeFormFlat.halfTimeCount >= 2 && awayFormFlat.halfTimeCount >= 2
                    val htPick: String
                    val htNote: String
                    val htSummaryFlat: String
                    if (hasRealHT) {
                        val lHTHRaw = min(2.5, max(0.1, ((homeFormFlat.halfTimeGoalsFor.toDouble() / homeFormFlat.halfTimeCount) + (awayFormFlat.halfTimeGoalsAgainst.toDouble() / awayFormFlat.halfTimeCount)) / 2.0))
                        val lHTARaw = min(2.5, max(0.1, ((awayFormFlat.halfTimeGoalsFor.toDouble() / awayFormFlat.halfTimeCount) + (homeFormFlat.halfTimeGoalsAgainst.toDouble() / homeFormFlat.halfTimeCount)) / 2.0))
                        val htP = computePoissonDistribution(lHTHRaw, lHTARaw)
                        htPick = if (htP.over05Pct >= 70.0) {
                            "Plus de 0,5 but 1ère MT (" + htP.over05Pct + "%)"
                        } else if (htP.p1X >= 75.0 && htP.p1Raw >= htP.p2Raw) {
                            sub.homeTeam.take(12) + " ou Nul 1ère MT (" + htP.p1X + "%)"
                        } else if (htP.pX2 >= 75.0 && htP.p2Raw > htP.p1Raw) {
                            "Nul ou " + sub.awayTeam.take(12) + " 1ère MT (" + htP.pX2 + "%)"
                        } else {
                            "Moins de 1,5 but 1ère MT (" + String.format(Locale.US, "%.1f", 100.0 - htP.over15Pct) + "%)"
                        }
                        htNote = "Calculé uniquement sur les scores officiels score.halfTime football-data.org V4 — jamais sur les scores finaux."
                        htSummaryFlat = formatHalfTimeSummary(htP, homeFormFlat.halfTimeCount, awayFormFlat.halfTimeCount, homeFormFlat.halfTimeGoalsFor.toDouble() / homeFormFlat.halfTimeCount, homeFormFlat.halfTimeGoalsAgainst.toDouble() / homeFormFlat.halfTimeCount, awayFormFlat.halfTimeGoalsFor.toDouble() / awayFormFlat.halfTimeCount, awayFormFlat.halfTimeGoalsAgainst.toDouble() / awayFormFlat.halfTimeCount)
                    } else {
                        htPick = "Données insuffisantes"
                        htNote = "Données insuffisantes : scores officiels score.halfTime indisponibles (< 2 matchs valides par équipe). Aucun score final utilisé."
                        htSummaryFlat = ""
                    }

                    val hAtk = min(96, max(35, (44.0 + homeFormFlat.avgGoalsForRaw * 18.0).roundToInt()))
                    val hDef = min(96, max(35, (92.0 - homeFormFlat.avgGoalsAgainstRaw * 17.0).roundToInt()))
                    val aAtk = min(96, max(35, (44.0 + awayFormFlat.avgGoalsForRaw * 18.0).roundToInt()))
                    val aDef = min(96, max(35, (92.0 - awayFormFlat.avgGoalsAgainstRaw * 17.0).roundToInt()))

                    val confIdxFlat = computeDataConfidenceIndex(homeFormFlat, awayFormFlat, hasRealHT)

                    val detailFlat = MatchAnalysisDetail(
                        matchId = sub.id,
                        matchName = matchTitle,
                        competition = compFlat,
                        utcDate = utcFlat,
                        insufficientData = false,
                        reason = null,
                        lambdaHome = lHRaw,
                        lambdaAway = lARaw,
                        homeForm = homeFormFlat,
                        awayForm = awayFormFlat,
                        homeTactical = TacticalRatings(hAtk, null, hDef),
                        awayTactical = TacticalRatings(aAtk, null, aDef),
                        prob1 = pDist.p1,
                        probX = pDist.px,
                        prob2 = pDist.p2,
                        prob1X = pDist.p1X,
                        probX2 = pDist.pX2,
                        prob12 = pDist.p12,
                        exactScores = pDist.top3Scores,
                        halfTimePrediction = htPick,
                        halfTimeSourceNote = htNote,
                        halfTimeAvailable = hasRealHT,
                        halfTimeSummaryText = htSummaryFlat,
                        over15Pct = pDist.over15Pct,
                        over25Pct = pDist.over25Pct,
                        bttsPct = pDist.bttsPct,
                        bttsNoPct = pDist.bttsNoPct,
                        over05Pct = pDist.over05Pct,
                        under05Pct = pDist.under05Pct,
                        under15Pct = pDist.under15Pct,
                        under25Pct = pDist.under25Pct,
                        over35Pct = pDist.over35Pct,
                        under35Pct = pDist.under35Pct,
                        over45Pct = pDist.over45Pct,
                        under45Pct = pDist.under45Pct,
                        expectedTotalGoals = pDist.expectedTotalGoals,
                        mostLikelyGoalsRange = pDist.mostLikelyGoalsRange,
                        mostLikelyGoalsRangePct = pDist.mostLikelyGoalsRangePct,
                        confidencePercent = confIdxFlat.score,
                        cornersNote = cornersFlat,
                        source = "football-data.org V4",
                        updatedAtUtc = formatCurrentTimeGmtOuaga(),
                        confidenceLabel = confIdxFlat.label,
                        confidenceBreakdownText = confIdxFlat.breakdownText,
                        maxGoalsGrid = pDist.maxGoalsGrid,
                        probabilityMassCapturedPct = pDist.massCapturedPct,
                        numericalTolerancePct = 0.2
                    )
                    analysisCache[sub.id] = CachedAnalysisEntry(detailFlat, System.currentTimeMillis())
                    return AnalysisFetchResult(detailFlat, null)
                }

                val matchMeta = root.safeObj("match")
                val metaHome = matchMeta?.safeObj("homeTeam")?.let { h ->
                    h.get("name")?.takeIf { !it.isJsonNull }?.asString ?: h.get("shortName")?.takeIf { !it.isJsonNull }?.asString
                } ?: sub.homeTeam
                val metaAway = matchMeta?.safeObj("awayTeam")?.let { aw ->
                    aw.get("name")?.takeIf { !it.isJsonNull }?.asString ?: aw.get("shortName")?.takeIf { !it.isJsonNull }?.asString
                } ?: sub.awayTeam
                val metaComp = matchMeta?.safeObj("competition")?.get("name")?.takeIf { !it.isJsonNull }?.asString
                    ?: sub.league
                val metaUtc = matchMeta?.get("utcDate")?.takeIf { !it.isJsonNull }?.asString?.let { formatMatchDateTimeOuaga(it) }
                    ?: ticket.dateDisplay

                val parsed = parseServerAnalysisDetail(
                    a = a,
                    fallbackMatchId = sub.id,
                    fallbackMatchName = "$metaHome vs $metaAway",
                    fallbackComp = metaComp,
                    fallbackUtc = metaUtc,
                    fallbackConf = ticket.confidencePercent
                ) ?: return AnalysisFetchResult(null, "Données d'analyse Poisson incomplètes reçues du serveur (aucun calcul inventé).")

                rawAnalysisJsonCache[sub.id] = a
                if (!parsed.insufficientData) {
                    analysisCache[sub.id] = CachedAnalysisEntry(parsed, System.currentTimeMillis())
                }
                return AnalysisFetchResult(parsed, null)
            }

            if (code == 429) {
                val waitSec = registerRateLimitCooldown(extractRetryAfterSeconds(resp.retryAfterHeaderSeconds, body))
                val errJson = parseJsonObjectSafe(body, resp.contentType)
                val errMsg = errJson?.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Quota football-data.org atteint (10 req/min)."
                return AnalysisFetchResult(
                    detail = null,
                    errorMessage = "Limite API HTTP 429 : patientez ${waitSec}s avant de réessayer. $errMsg",
                    retryAfterSeconds = waitSec
                )
            }

            val errJson = parseJsonObjectSafe(body, resp.contentType)
            val errCode = errJson?.get("error")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
            val rawErrMsg = errJson?.get("message")?.takeIf { !it.isJsonNull }?.asString
            val errMsg = if (errJson == null && (looksLikeHtmlResponse(body, resp.contentType) || body.isBlank())) {
                buildInvalidJsonErrorMessage("/api/analyses/${sub.id}", resp)
            } else {
                normalizeApiErrorMessage(code, rawErrMsg, "/api/analyses/${sub.id}", errCode)
            }
            val isUnpublishedRoute = code == 404 && errCode.isEmpty() && body.contains("Route introuvable", ignoreCase = true)

            if (isUnpublishedRoute && cachedFinishedMatches.isNotEmpty()) {
                val pair = cachedTeamIdsByMatch[sub.id]
                val local = computeLocalPoissonAnalysis(
                    sub.id, sub.league, ticket.dateDisplay,
                    pair?.first ?: -1L, sub.homeTeam, pair?.second ?: -1L, sub.awayTeam, cachedFinishedMatches
                )
                if (!local.insufficientData) {
                    analysisCache[sub.id] = CachedAnalysisEntry(local, System.currentTimeMillis())
                    return AnalysisFetchResult(local, null)
                }
                return AnalysisFetchResult(
                    null,
                    "Render exécute encore l'ancienne version sans /api/analyses/${sub.id} (HTTP 404 Route introuvable) et l'historique 7 jours n'a que ${local.homeForm.count}/${local.awayForm.count} match(s). Déployez la mise à jour DRABO73 sur GitHub/Render."
                )
            }

            // Repli automatique par identifiants officiels des équipes (sans saisie manuelle) sur HTTP 404/500
            if (code == 404 || code >= 500) {
                val cachedPair = cachedTeamIdsByMatch[sub.id]
                val resolvedHomeId = cachedPair?.first?.takeIf { it > 0L } ?: ticket.homeTeamId
                val resolvedAwayId = cachedPair?.second?.takeIf { it > 0L } ?: ticket.awayTeamId
                if (resolvedHomeId > 0L && resolvedAwayId > 0L) {
                    val customPayload = JsonObject().apply {
                        addProperty("home", sub.homeTeam)
                        addProperty("away", sub.awayTeam)
                        addProperty("homeId", resolvedHomeId)
                        addProperty("awayId", resolvedAwayId)
                    }
                    val (cCode, cBody) = httpJsonRequest("POST", "/api/analyses/custom", customPayload, null)
                    if (cCode == 429) {
                        val waitSec = registerRateLimitCooldown(extractRetryAfterSeconds(null, cBody))
                        return AnalysisFetchResult(null, "Limite API HTTP 429 : patientez ${waitSec}s avant de réessayer.", retryAfterSeconds = waitSec)
                    }
                    if (cCode in 200..299) {
                        val cRoot = parseJsonObjectSafe(cBody)
                        val cAn = cRoot?.safeObj("analysis")
                        if (cAn != null && cRoot.get("success")?.takeIf { !it.isJsonNull }?.asBoolean == true) {
                            val parsedCustom = parseServerAnalysisDetail(
                                a = cAn,
                                fallbackMatchId = sub.id,
                                fallbackMatchName = "${sub.homeTeam} vs ${sub.awayTeam}",
                                fallbackComp = sub.league,
                                fallbackUtc = ticket.dateDisplay,
                                fallbackConf = ticket.confidencePercent
                            )
                            if (parsedCustom != null) {
                                if (!parsedCustom.insufficientData) {
                                    analysisCache[sub.id] = CachedAnalysisEntry(parsedCustom, System.currentTimeMillis())
                                }
                                return AnalysisFetchResult(parsedCustom, null)
                            }
                        }
                    }
                }
            }

            return AnalysisFetchResult(null, "HTTP $code : $errMsg")
    }

    private fun parseServerAnalysisDetail(
        a: JsonObject,
        fallbackMatchId: String,
        fallbackMatchName: String,
        fallbackComp: String,
        fallbackUtc: String,
        fallbackConf: Int
    ): MatchAnalysisDetail? {
        val insufficient = a.get("insufficientData")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean ?: false
        val homeForm = parseTeamFormFromJson(a.safeObj("homeForm"))
        val awayForm = parseTeamFormFromJson(a.safeObj("awayForm"))
        val matchId = a.get("matchId")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: fallbackMatchId
        val matchName = a.get("matchName")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: fallbackMatchName
        val comp = a.get("competition")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: fallbackComp
        val utc = a.get("utcDate")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: fallbackUtc
        val cornersNote = a.safeObj("cornersData")?.get("note")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
            ?: "Corners, possession et compositions non fournis par football-data.org v4 (jamais inventés)."

        if (insufficient) {
            return MatchAnalysisDetail(
                matchId = matchId,
                matchName = matchName,
                competition = comp,
                utcDate = utc,
                insufficientData = true,
                reason = a.get("reason")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Données insuffisantes pour cette analyse.",
                lambdaHome = 0.0,
                lambdaAway = 0.0,
                homeForm = homeForm,
                awayForm = awayForm,
                homeTactical = TacticalRatings(0, null, 0),
                awayTactical = TacticalRatings(0, null, 0),
                prob1 = 0.0, probX = 0.0, prob2 = 0.0, prob1X = 0.0, probX2 = 0.0, prob12 = 0.0,
                exactScores = emptyList(),
                halfTimePrediction = "Données insuffisantes",
                halfTimeSourceNote = "Données insuffisantes : scores officiels score.halfTime indisponibles.",
                over15Pct = 0.0, over25Pct = 0.0, bttsPct = 0.0,
                confidencePercent = 0,
                cornersNote = cornersNote,
                source = "football-data.org V4",
                updatedAtUtc = a.get("updatedAtUtc")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: formatCurrentTimeGmtOuaga()
            )
        }

        val params = a.safeObj("poissonParameters")
        val probs = a.safeObj("probabilities")
        val dc = a.safeObj("doubleChance")
        val tact = a.safeObj("tacticalRatings")
        val hTact = tact?.safeObj("home")
        val aTact = tact?.safeObj("away")
        val ht = a.safeObj("halfTimePrediction")
        val goals = a.safeObj("goalsEstimation")
        val exactArr = a.safeArr("exactScoresTop10")?.takeIf { it.size() > 0 } ?: a.safeArr("exactScoresTop5")?.takeIf { it.size() > 0 } ?: a.safeArr("exactScoresEstimated")

        if (probs != null && dc != null && hTact != null && aTact != null && exactArr != null && exactArr.size() >= 1) {
            val exactList = mutableListOf<ExactScoreProb>()
            exactArr.forEach { el ->
                val o = el.safeAsObj() ?: return@forEach
                exactList.add(ExactScoreProb(o.get("score")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "-", o.get("probability")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "-"))
            }

            val parsedLambdaHome = params?.get("lambdaHomeRaw")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble
                ?: params?.get("lambdaHome")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
            val parsedLambdaAway = params?.get("lambdaAwayRaw")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble
                ?: params?.get("lambdaAway")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0

            return MatchAnalysisDetail(
                matchId = matchId,
                matchName = matchName,
                competition = comp,
                utcDate = utc,
                insufficientData = false,
                reason = null,
                lambdaHome = parsedLambdaHome,
                lambdaAway = parsedLambdaAway,
                homeForm = homeForm,
                awayForm = awayForm,
                homeTactical = TacticalRatings(
                    hTact.get("attack")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
                    hTact.get("midfield")?.takeIf { !it.isJsonNull }?.asInt,
                    hTact.get("defense")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
                ),
                awayTactical = TacticalRatings(
                    aTact.get("attack")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
                    aTact.get("midfield")?.takeIf { !it.isJsonNull }?.asInt,
                    aTact.get("defense")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
                ),
                prob1 = parsePctDouble(probs.get("homeWin")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                probX = parsePctDouble(probs.get("draw")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                prob2 = parsePctDouble(probs.get("awayWin")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                prob1X = parsePctDouble(dc.safeObj("choice1X")?.get("estimatedProbability")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                probX2 = parsePctDouble(dc.safeObj("choiceX2")?.get("estimatedProbability")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                prob12 = parsePctDouble(dc.safeObj("choice12")?.get("estimatedProbability")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                exactScores = exactList,
                halfTimePrediction = ht?.get("prediction")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Données insuffisantes",
                halfTimeSourceNote = ht?.get("sourceNote")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Données insuffisantes : scores officiels score.halfTime indisponibles.",
                halfTimeAvailable = ht?.get("available")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true,
                halfTimeSummaryText = run {
                    val htAvail = ht?.get("available")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true
                    val hp = ht?.safeObj("probabilities")
                    if (!htAvail || hp == null) ""
                    else buildString {
                        val htHome = hp.get("home")?.takeIf { !it.isJsonNull }?.asString ?: "N/D"
                        val htDraw = hp.get("draw")?.takeIf { !it.isJsonNull }?.asString ?: "N/D"
                        val htAway = hp.get("away")?.takeIf { !it.isJsonNull }?.asString ?: "N/D"
                        val htO05 = hp.get("over0_5")?.takeIf { !it.isJsonNull }?.asString ?: "N/D"
                        val htU05 = hp.get("under0_5")?.takeIf { !it.isJsonNull }?.asString ?: "N/D"
                        val htO15 = hp.get("over1_5")?.takeIf { !it.isJsonNull }?.asString ?: "N/D"
                        val htU15 = hp.get("under1_5")?.takeIf { !it.isJsonNull }?.asString ?: "N/D"
                        val htBy = hp.get("bttsYes")?.takeIf { !it.isJsonNull }?.asString ?: "N/D"
                        val htBn = hp.get("bttsNo")?.takeIf { !it.isJsonNull }?.asString ?: "N/D"
                        val htBsum = hp.get("bttsSumCheckPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 100.0
                        val htExp = ht?.get("expectedGoalsTotal")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble
                        val htTa = ht?.safeObj("teamAverages")
                        val htHa = htTa?.safeObj("home")
                        val htAa = htTa?.safeObj("away")
                        if (htHa != null && htAa != null) {
                            val hhF = htHa.get("avgFor")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                            val hhA = htHa.get("avgAgainst")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                            val hhN = htHa.get("matchesCount")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                            val haF = htAa.get("avgFor")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                            val haA = htAa.get("avgAgainst")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                            val haN = htAa.get("matchesCount")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                            appendLine("• Moy. buts 1ère MT : Dom BP $hhF / BC $hhA (${hhN}M) | Ext BP $haF / BC $haA (${haN}M)")
                        }
                        appendLine("• 1 / N / 2 (1ère MT) : 1 = $htHome | N = $htDraw | 2 = $htAway")
                        val htDcObj = ht?.safeObj("doubleChance")
                        val ht1X = htDcObj?.safeObj("choice1X")?.get("estimatedProbability")?.takeIf { !it.isJsonNull }?.asString
                        val htX2 = htDcObj?.safeObj("choiceX2")?.get("estimatedProbability")?.takeIf { !it.isJsonNull }?.asString
                        val ht12 = htDcObj?.safeObj("choice12")?.get("estimatedProbability")?.takeIf { !it.isJsonNull }?.asString
                        if (!ht1X.isNullOrBlank() && !htX2.isNullOrBlank() && !ht12.isNullOrBlank()) {
                            appendLine("• Double chance 1ère MT : 1X = $ht1X | X2 = $htX2 | 12 = $ht12")
                        }
                        if (htExp != null) appendLine("• Total buts attendu 1ère MT : " + String.format(Locale.US, "%.2f", htExp))
                        val htGoalObj = ht?.safeObj("goalInFirstHalf")
                        val gYes = htGoalObj?.get("yes")?.takeIf { !it.isJsonNull }?.asString ?: htO05
                        val gNo = htGoalObj?.get("no")?.takeIf { !it.isJsonNull }?.asString ?: htU05
                        appendLine("• But 1ère MT : OUI = $gYes  |  NON = $gNo")
                        appendLine("• Plus de 0,5 but : $htO05  |  Moins de 0,5 but : $htU05")
                        appendLine("• Plus de 1,5 but : $htO15  |  Moins de 1,5 but : $htU15")
                        appendLine("• BTTS 1ère MT : OUI = $htBy  |  NON = $htBn  (OUI+NON=" + String.format(Locale.US, "%.1f", htBsum) + "%)")
                        val htTeamAn = ht?.safeObj("teamAnalysis")
                        val tHome = htTeamAn?.safeObj("home")
                        val tAway = htTeamAn?.safeObj("away")
                        if (tHome != null && tAway != null) {
                            appendLine("• Analyse séparée des 2 équipes (1ère MT) :")
                            val hn = tHome.get("teamName")?.takeIf { !it.isJsonNull }?.asString ?: "Domicile"
                            val hsc = tHome.get("probToScorePct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                            val hcs = tHome.get("cleanSheetPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                            val hsm = tHome.get("summary")?.takeIf { !it.isJsonNull }?.asString ?: ""
                            val an = tAway.get("teamName")?.takeIf { !it.isJsonNull }?.asString ?: "Extérieur"
                            val asc = tAway.get("probToScorePct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                            val acs = tAway.get("cleanSheetPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                            val asm = tAway.get("summary")?.takeIf { !it.isJsonNull }?.asString ?: ""
                            appendLine("  - $hn : Marquer 1MT " + String.format(Locale.US, "%.1f", hsc) + "% | CS " + String.format(Locale.US, "%.1f", hcs) + "%${if (hsm.isNotBlank()) " • $hsm" else ""}")
                            appendLine("  - $an : Marquer 1MT " + String.format(Locale.US, "%.1f", asc) + "% | CS " + String.format(Locale.US, "%.1f", acs) + "%${if (asm.isNotBlank()) " • $asm" else ""}")
                        }
                        val htRecent = ht?.safeObj("recentStats")
                        val htRecHome = htRecent?.safeArr("home")
                        val htRecAway = htRecent?.safeArr("away")
                        if ((htRecHome != null && htRecHome.size() > 0) || (htRecAway != null && htRecAway.size() > 0)) {
                            appendLine("• Scores récents 1ère MT (score.halfTime officiel) :")
                            if (htRecHome != null && htRecHome.size() > 0) {
                                val items = mutableListOf<String>()
                                for (i in 0 until minOf(5, htRecHome.size())) {
                                    val r = htRecHome[i].safeAsObj() ?: continue
                                    val d = r.get("dateDisplay")?.takeIf { !it.isJsonNull }?.asString ?: "--/--"
                                    val sc = r.get("scoreHT")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                                    val o = r.get("outcomeHT")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                                    items.add("$d $sc ($o)")
                                }
                                appendLine("  - Dom (${htRecHome.size()}M) : " + items.joinToString(" • "))
                            }
                            if (htRecAway != null && htRecAway.size() > 0) {
                                val items = mutableListOf<String>()
                                for (i in 0 until minOf(5, htRecAway.size())) {
                                    val r = htRecAway[i].safeAsObj() ?: continue
                                    val d = r.get("dateDisplay")?.takeIf { !it.isJsonNull }?.asString ?: "--/--"
                                    val sc = r.get("scoreHT")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                                    val o = r.get("outcomeHT")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                                    items.add("$d $sc ($o)")
                                }
                                appendLine("  - Ext (${htRecAway.size()}M) : " + items.joinToString(" • "))
                            }
                        }
                        val htScores = ht?.safeArr("exactScores")
                        if (htScores != null && htScores.size() > 0) {
                            appendLine("• 3 scores exacts estimés à la mi-temps :")
                            for (i in 0 until minOf(3, htScores.size())) {
                                val so = htScores[i].safeAsObj() ?: continue
                                val scStr = so.get("score")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                                val pStr = so.get("probability")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                                append("  #" + (i + 1) + "  $scStr ($pStr)")
                                if (i < minOf(3, htScores.size()) - 1) appendLine()
                            }
                        }
                    }
                },
                over15Pct = parsePctDouble(goals?.get("over1_5")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                over25Pct = parsePctDouble(goals?.get("over2_5")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                bttsPct = parsePctDouble(goals?.get("bttsYes")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                    ?: goals?.get("bothTeamsScore")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                bttsNoPct = goals?.get("bttsNoPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble
                    ?: round1(100.0 - parsePctDouble(goals?.get("bttsYes")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                        ?: goals?.get("bothTeamsScore")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString)),
                over05Pct = parsePctDouble(goals?.get("over0_5")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                under05Pct = parsePctDouble(goals?.get("under0_5")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                under15Pct = parsePctDouble(goals?.get("under1_5")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                under25Pct = parsePctDouble(goals?.get("under2_5")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                over35Pct = parsePctDouble(goals?.get("over3_5")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                under35Pct = parsePctDouble(goals?.get("under3_5")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                over45Pct = parsePctDouble(goals?.get("over4_5")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                under45Pct = parsePctDouble(goals?.get("under4_5")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                expectedTotalGoals = goals?.get("expectedTotalGoals")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: (parsedLambdaHome + parsedLambdaAway),
                mostLikelyGoalsRange = goals?.get("mostLikelyGoalsRange")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "",
                mostLikelyGoalsRangePct = parsePctDouble(goals?.get("mostLikelyGoalsRangePct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString),
                cornersAvailable = a.safeObj("cornersData")?.get("available")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true,
                cornersReliability = a.safeObj("cornersData")?.get("reliability")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Indisponible",
                cornersSource = a.safeObj("cornersData")?.get("source")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "football-data.org API V4",
                cornersUpdatedAtUtc = a.safeObj("cornersData")?.get("updatedAtUtc")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "",
                cornersTeamAveragesText = run {
                    val ta = a.safeObj("cornersData")?.safeObj("teamAverages")
                    val hObj = ta?.safeObj("home")
                    val aObj = ta?.safeObj("away")
                    if (hObj != null && aObj != null) {
                        val hFor = hObj.get("avgFor")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                        val hAg = hObj.get("avgAgainst")?.takeIf { !it.isJsonNull }?.asDouble
                        val aFor = aObj.get("avgFor")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                        val aAg = aObj.get("avgAgainst")?.takeIf { !it.isJsonNull }?.asDouble
                        val hM = hObj.get("matchesCount")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                        val aM = aObj.get("matchesCount")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                        val hHomeN = hObj.get("homeMatchesCount")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                        val hHomeFor = hObj.get("avgForHome")?.takeIf { !it.isJsonNull }?.asDouble
                        val hAwayN = hObj.get("awayMatchesCount")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                        val hAwayFor = hObj.get("avgForAway")?.takeIf { !it.isJsonNull }?.asDouble
                        val aHomeN = aObj.get("homeMatchesCount")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                        val aHomeFor = aObj.get("avgForHome")?.takeIf { !it.isJsonNull }?.asDouble
                        val aAwayN = aObj.get("awayMatchesCount")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                        val aAwayFor = aObj.get("avgForAway")?.takeIf { !it.isJsonNull }?.asDouble
                        val hVenue = listOfNotNull(
                            if (hHomeN > 0 && hHomeFor != null) "à dom. $hHomeFor ($hHomeN)" else null,
                            if (hAwayN > 0 && hAwayFor != null) "à l'ext. $hAwayFor ($hAwayN)" else null
                        ).joinToString(", ")
                        val aVenue = listOfNotNull(
                            if (aHomeN > 0 && aHomeFor != null) "à dom. $aHomeFor ($aHomeN)" else null,
                            if (aAwayN > 0 && aAwayFor != null) "à l'ext. $aAwayFor ($aAwayN)" else null
                        ).joinToString(", ")
                        val hSuffix = if (hVenue.isNotBlank()) " [$hVenue]" else ""
                        val aSuffix = if (aVenue.isNotBlank()) " [$aVenue]" else ""
                        "Dom ($hM M) : obtenus $hFor / concédés ${hAg ?: "N/D"}$hSuffix  |  Ext ($aM M) : obtenus $aFor / concédés ${aAg ?: "N/D"}$aSuffix"
                    } else ""
                },
                cornersSummaryText = run {
                    val cd = a.safeObj("cornersData")
                    val linesArr = cd?.safeArr("overUnderLines")
                    val reqArr = cd?.safeArr("requestedMarkets")
                    if (cd?.get("available")?.takeIf { !it.isJsonNull }?.asBoolean == true && linesArr != null && linesArr.size() > 0) {
                        val exp = cd.safeObj("expectedCorners")
                        val hC = exp?.get("home")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                        val aC = exp?.get("away")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                        val tC = exp?.get("total")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                        buildString {
                            appendLine("• Corners attendus : Dom $hC | Ext $aC | Total $tC")
                            if (reqArr != null && reqArr.size() > 0) {
                                reqArr.forEach { rel ->
                                    val ro = rel.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                                    val lbl = ro.get("label")?.takeIf { !it.isJsonNull }?.asString ?: return@forEach
                                    val pct = ro.get("probabilityPct")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                                    appendLine("• $lbl : ${String.format(Locale.US, "%.1f", pct)}%")
                                }
                            }
                            linesArr.forEach { el ->
                                val lo = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                                val ln = lo.get("line")?.takeIf { !it.isJsonNull }?.asDouble ?: return@forEach
                                val ov = lo.get("overPct")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                                val un = lo.get("underPct")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                                appendLine("  Seuil $ln : Over ${String.format(Locale.US, "%.1f", ov)}%  |  Under ${String.format(Locale.US, "%.1f", un)}%")
                            }
                            val fhc = cd.safeObj("firstHalfCorners")
                            val fhcLabel = fhc?.get("statusLabel")?.takeIf { !it.isJsonNull }?.asString ?: "Données insuffisantes"
                            appendLine("• Corners 1ère MT : $fhcLabel")
                            val relExp = cd.get("reliabilityExplanation")?.takeIf { !it.isJsonNull }?.asString ?: ""
                            if (relExp.isNotBlank()) appendLine("• Explication confiance : $relExp")
                            val dist = cd.safeObj("dataDistinction")
                            val offStr = dist?.get("official")?.takeIf { !it.isJsonNull }?.asString ?: ""
                            val estStr = dist?.get("estimated")?.takeIf { !it.isJsonNull }?.asString ?: ""
                            if (offStr.isNotBlank()) appendLine("• Statistiques officielles : $offStr")
                            if (estStr.isNotBlank()) appendLine("• Estimations statistiques : $estStr")
                        }.trim()
                    } else ""
                },
                confidencePercent = a.safeObj("confidence")?.get("percentage")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: fallbackConf,
                cornersNote = cornersNote,
                source = a.get("source")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "football-data.org V4",
                updatedAtUtc = a.get("updatedAtUtc")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: formatCurrentTimeGmtOuaga(),
                confidenceLabel = a.safeObj("confidence")?.get("label")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Indice qualité données",
                confidenceBreakdownText = a.safeObj("confidence")?.safeObj("breakdown")?.let { bd ->
                    "Disponibilité ${bd.get("dataAvailability")?.asInt ?: 0}/30 • Qualité 5M ${bd.get("historyQuality")?.asInt ?: 0}/30 • Cohérence ${bd.get("statisticalConsistency")?.asInt ?: 0}/20 • Fraîcheur ${bd.get("dataFreshness")?.asInt ?: 0}/20"
                } ?: "",
                maxGoalsGrid = params?.get("maxGoalsGrid")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 12,
                gridDimensions = params?.get("gridDimensions")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: a.safeObj("qualityIndicators")?.safeObj("statisticalProbability")?.get("gridDimensions")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "",
                decision = a.get("decision")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: a.safeObj("confidence")?.get("decision")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "",
                forecastConfidencePercent = a.safeObj("qualityIndicators")?.safeObj("forecastConfidence")?.get("score")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: (a.safeObj("confidence")?.get("forecastPercentage")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: -1),
                forecastConfidenceLabel = a.safeObj("qualityIndicators")?.safeObj("forecastConfidence")?.get("label")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "",
                probabilityMassCapturedPct = params?.get("probabilityMassCapturedPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 100.0,
                numericalTolerancePct = params?.get("numericalTolerancePct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.2,
                handicapAvailable = a.safeObj("handicapAnalysis")?.get("available")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean ?: false,
                handicapSummaryText = a.safeObj("handicapAnalysis")?.let { hc ->
                    val avail = hc.get("available")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean ?: false
                    if (!avail) return@let ""
                    val sb = StringBuilder()
                    val hName = hc.get("homeTeamName")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Domicile"
                    val aName = hc.get("awayTeamName")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Extérieur"
                    val gridD = hc.get("gridDimensions")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
                    if (gridD.isNotBlank()) sb.appendLine("• Grille exacte : $gridD (somme 100,0%)")
                    val ahObj = hc.safeObj("asian")
                    ahObj?.safeArr("home")?.let { arr ->
                        if (arr.size() > 0) {
                            sb.appendLine("— Handicap Asiatique $hName (Gain/½G/Remb/½P/Perte) —")
                            for (el in arr) {
                                val o = el.safeAsObj() ?: continue
                                val lbl = o.get("label")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: continue
                                val sumTxt = o.get("summary")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
                                sb.appendLine("  AH $lbl : $sumTxt")
                            }
                        }
                    }
                    ahObj?.safeArr("away")?.let { arr ->
                        if (arr.size() > 0) {
                            sb.appendLine("— Handicap Asiatique $aName (Gain/½G/Remb/½P/Perte) —")
                            for (el in arr) {
                                val o = el.safeAsObj() ?: continue
                                val lbl = o.get("label")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: continue
                                val sumTxt = o.get("summary")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
                                sb.appendLine("  AH $lbl : $sumTxt")
                            }
                        }
                    }
                    hc.safeArr("european")?.let { arr ->
                        if (arr.size() > 0) {
                            sb.appendLine("— Handicap Européen (-1, -2, +1, +2 • 1/N/2) —")
                            for (el in arr) {
                                val o = el.safeAsObj() ?: continue
                                val lbl = o.get("label")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: continue
                                val p1 = o.get("homePct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                                val pN = o.get("drawPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                                val p2 = o.get("awayPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                                sb.appendLine("  EH $lbl : 1=${p1}% | N=${pN}% | 2=${p2}%")
                            }
                        }
                    }
                    sb.appendLine("  (Explication : ligne entière = remboursée si écart exact ; ±0.5 = gain/perte sec ; quart = split 50/50)")
                    sb.toString().trim()
                } ?: "",
                handicapVipText = a.safeObj("handicapAnalysis")?.safeArr("recommendedPicks")?.let { arr ->
                    val sb = StringBuilder()
                    for (el in arr) {
                        val o = el.safeAsObj() ?: continue
                        val ml = o.get("marketLabel")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: continue
                        val pp = o.get("primaryProbabilityPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                        val jst = o.get("justification")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
                        sb.appendLine("• $ml (${pp}%) — $jst")
                    }
                    sb.toString().trim()
                } ?: "",
                teamTotalsSummaryText = run {
                    val sb = StringBuilder()
                    fun appendSide(title: String, node: JsonObject?) {
                        if (node == null) return
                        val exp = node.get("expectedGoals")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                        sb.append("$title (λ=${String.format(Locale.US, "%.2f", exp)}) : ")
                        val parts = mutableListOf<String>()
                        node.safeArr("overUnderLines")?.forEach { el ->
                            val o = el.safeAsObj() ?: return@forEach
                            val ln = o.get("line")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: return@forEach
                            val ov = o.get("overPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                            val un = o.get("underPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                            parts.add("+$ln=${ov.toInt()}%/-=${un.toInt()}%")
                        }
                        sb.appendLine(parts.joinToString(" | "))
                    }
                    appendSide("Total Domicile", goals?.safeObj("homeTeamTotal"))
                    appendSide("Total Extérieur", goals?.safeObj("awayTeamTotal"))
                    sb.toString().trim()
                },
                halfTimeHandicapText = ht?.safeObj("handicapAnalysis")?.let { hthc ->
                    if (hthc.get("available")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean != true) return@let ""
                    val sb = StringBuilder()
                    val core = setOf(-1.5, -1.0, -0.5, 0.5, 1.0, 1.5)
                    hthc.safeObj("asian")?.safeArr("home")?.forEach { el ->
                        val o = el.safeAsObj() ?: return@forEach
                        val ln = o.get("line")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: return@forEach
                        if (ln !in core) return@forEach
                        val lbl = o.get("label")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: return@forEach
                        val w = o.get("winPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                        val r = o.get("pushPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                        val p = o.get("lossPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble ?: 0.0
                        sb.appendLine("  HT AH $lbl : Gain ${w}% | Remb ${r}% | Perte ${p}%")
                    }
                    sb.toString().trim()
                } ?: "",
                indicatorsSummaryText = a.safeObj("statisticalIndicators")?.let { indObj ->
                    val sb = StringBuilder()
                    val keys = listOf("attack", "defense", "recentForm", "opponentStrength", "shots", "shotsOnTarget", "yellowCards", "possession", "historyQuality")
                    for (k in keys) {
                        val row = indObj.safeObj(k) ?: continue
                        val lbl = row.get("label")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: k
                        val st = row.get("statusLabel")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "DONNÉES INDISPONIBLES"
                        val hv = row.get("homeValue")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "DONNÉES INDISPONIBLES"
                        val av = row.get("awayValue")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "DONNÉES INDISPONIBLES"
                        val src = row.get("source")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
                        sb.appendLine("• $lbl [$st] : Dom $hv | Ext $av (${src})")
                    }
                    sb.toString().trim()
                } ?: "",
                isBlockedInconsistent = a.safeObj("consistencyCheck")?.get("isBlocked")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true,
                blockedReasonText = a.safeObj("consistencyCheck")?.get("blockedReason")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
            )
        }

        // Format 2 (Render compact /api/analyses & /api/analyses/:id) :
        // expectedGoals, probabilities {"1","N","2","1X","X2","12","over15","over25","bothTeamsToScore"}, form.home/away, sample, exactScores
        val availableFlag = a.get("available")?.takeIf { !it.isJsonNull }?.asBoolean
        val sampleObj = a.safeObj("sample")
        val sampleHome = sampleObj?.get("home")?.takeIf { !it.isJsonNull }?.asInt ?: 0
        val sampleAway = sampleObj?.get("away")?.takeIf { !it.isJsonNull }?.asInt ?: 0
        val formObj = a.safeObj("form")

        fun parseCompactTeamForm(node: JsonObject?, sampleFallback: Int): TeamForm {
            val cnt = node?.get("matches")?.takeIf { !it.isJsonNull }?.asInt ?: sampleFallback
            if (node == null && cnt <= 0) {
                return TeamForm(0, 0, 0, 0, 0, 0, 0.0, 0.0, 0, 0, 0, "Indisponible", emptyList())
            }
            val gf = node?.get("goalsScored")?.takeIf { !it.isJsonNull }?.asInt ?: 0
            val ga = node?.get("goalsConceded")?.takeIf { !it.isJsonNull }?.asInt ?: 0
            val avgGf = node?.get("goalsScoredAverage")?.takeIf { !it.isJsonNull }?.asDouble
                ?: if (cnt > 0) ((gf.toDouble() / cnt) * 100.0).roundToInt() / 100.0 else 0.0
            val avgGa = node?.get("goalsConcededAverage")?.takeIf { !it.isJsonNull }?.asDouble
                ?: if (cnt > 0) ((ga.toDouble() / cnt) * 100.0).roundToInt() / 100.0 else 0.0
            return TeamForm(
                count = cnt,
                wins = 0,
                draws = 0,
                losses = 0,
                goalsFor = gf,
                goalsAgainst = ga,
                avgGoalsFor = avgGf,
                avgGoalsAgainst = avgGa,
                halfTimeCount = 0,
                halfTimeGoalsFor = 0,
                halfTimeGoalsAgainst = 0,
                formString = node?.get("formString")?.takeIf { !it.isJsonNull }?.asString ?: if (cnt > 0) "$cnt/5 matchs réels" else "Indisponible",
                recentResults = if (cnt > 0) {
                    listOf("Synthèse $cnt dernier(s) match(s) FINISHED : $gf BP / $ga BC (moy ${String.format(Locale.US, "%.2f", avgGf)} / ${String.format(Locale.US, "%.2f", avgGa)})")
                } else emptyList(),
                formResults = buildList {
                    node?.safeArr("formResults")?.forEach { el ->
                        if (!el.isJsonNull && el.isJsonPrimitive) add(el.asString)
                    }
                },
                homeMatchesCount = node?.get("homeMatchesCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
                homeWinsCount = node?.get("homeWinsCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
                homeWinRatePct = node?.get("homeWinRatePct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble,
                awayMatchesCount = node?.get("awayMatchesCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
                awayWinsCount = node?.get("awayWinsCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
                awayWinRatePct = node?.get("awayWinRatePct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble,
                over15MatchesCount = node?.get("over15MatchesCount")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0,
                over15RatePct = node?.get("over15RatePct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt,
                homeAvgGoalsFor = node?.get("homeAvgGoalsFor")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble,
                homeAvgGoalsAgainst = node?.get("homeAvgGoalsAgainst")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble,
                awayAvgGoalsFor = node?.get("awayAvgGoalsFor")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble,
                awayAvgGoalsAgainst = node?.get("awayAvgGoalsAgainst")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble
            )
        }

        val compactHomeForm = if (formObj?.safeObj("home") != null || sampleHome > 0) {
            parseCompactTeamForm(formObj?.safeObj("home"), sampleHome)
        } else homeForm
        val compactAwayForm = if (formObj?.safeObj("away") != null || sampleAway > 0) {
            parseCompactTeamForm(formObj?.safeObj("away"), sampleAway)
        } else awayForm

        if (availableFlag == false || (probs == null && sampleObj != null && (compactHomeForm.count < 2 || compactAwayForm.count < 2))) {
            return MatchAnalysisDetail(
                matchId = matchId,
                matchName = matchName,
                competition = comp,
                utcDate = utc,
                insufficientData = true,
                reason = a.get("reason")?.takeIf { !it.isJsonNull }?.asString
                    ?: "Données insuffisantes pour cette analyse (${compactHomeForm.count}/5 matchs terminés domicile, ${compactAwayForm.count}/5 extérieur).",
                lambdaHome = 0.0,
                lambdaAway = 0.0,
                homeForm = compactHomeForm,
                awayForm = compactAwayForm,
                homeTactical = TacticalRatings(0, null, 0),
                awayTactical = TacticalRatings(0, null, 0),
                prob1 = 0.0, probX = 0.0, prob2 = 0.0, prob1X = 0.0, probX2 = 0.0, prob12 = 0.0,
                exactScores = emptyList(),
                halfTimePrediction = "Données insuffisantes",
                halfTimeSourceNote = "Données insuffisantes : scores officiels score.halfTime indisponibles.",
                over15Pct = 0.0, over25Pct = 0.0, bttsPct = 0.0,
                confidencePercent = 0,
                cornersNote = cornersNote,
                source = "football-data.org V4",
                updatedAtUtc = formatCurrentTimeGmtOuaga()
            )
        }

        val xgObj = a.safeObj("expectedGoals")
        val compactScoresArr = a.safeArr("exactScoresTop10")?.takeIf { it.size() > 0 } ?: a.safeArr("exactScoresTop5")?.takeIf { it.size() > 0 } ?: a.safeArr("exactScores")
        if (probs != null && xgObj != null) {
            fun readCompactProb(key: String): Double {
                val el = probs.get(key) ?: return 0.0
                if (el.isJsonNull) return 0.0
                return try {
                    if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) el.asDouble
                    else parsePctDouble(el.safeAsStr())
                } catch (_: Exception) { 0.0 }
            }
            val p1 = readCompactProb("1")
            val px = readCompactProb("N")
            val p2 = readCompactProb("2")
            val p1X = round1(p1 + px)
            val pX2 = round1(px + p2)
            val p12 = round1(p1 + p2)
            val o15 = readCompactProb("over15")
            val o25 = readCompactProb("over25")
            val btts = readCompactProb("bothTeamsToScore")

            val exactListCompact = mutableListOf<ExactScoreProb>()
            compactScoresArr?.forEach { el ->
                if (!el.isJsonObject) return@forEach
                val o = el.safeAsObj() ?: return@forEach
                val rawScore = o.get("score")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                val formattedScore = if (rawScore.contains("-") && !rawScore.contains(" - ")) {
                    rawScore.replace("-", " - ")
                } else rawScore
                val pEl = o.get("probability")
                val probLabel = if (pEl != null && !pEl.isJsonNull) {
                    if (pEl.isJsonPrimitive && pEl.asJsonPrimitive.isNumber) {
                        String.format(Locale.US, "%.1f%%", pEl.asDouble)
                    } else pEl.asString
                } else "-"
                exactListCompact.add(ExactScoreProb(formattedScore, probLabel))
            }

            val lH = xgObj.get("home")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
            val lA = xgObj.get("away")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
            val hAtk = min(96, max(35, (44.0 + compactHomeForm.avgGoalsFor * 18.0).roundToInt()))
            val hDef = min(96, max(35, (92.0 - compactHomeForm.avgGoalsAgainst * 17.0).roundToInt()))
            val aAtk = min(96, max(35, (44.0 + compactAwayForm.avgGoalsFor * 18.0).roundToInt()))
            val aDef = min(96, max(35, (92.0 - compactAwayForm.avgGoalsAgainst * 17.0).roundToInt()))
            val sampleCoverage = min(1.0, (compactHomeForm.count + compactAwayForm.count) / 10.0)
            val confComputed = (25.0 + sampleCoverage * 55.0).roundToInt().coerceIn(20, 100)
            val methodStr = a.get("method")?.takeIf { !it.isJsonNull }?.asString ?: "Poisson — 5 derniers matchs FINISHED"

            return MatchAnalysisDetail(
                matchId = matchId,
                matchName = matchName,
                competition = comp,
                utcDate = utc,
                insufficientData = false,
                reason = null,
                lambdaHome = lH,
                lambdaAway = lA,
                homeForm = compactHomeForm,
                awayForm = compactAwayForm,
                homeTactical = TacticalRatings(hAtk, null, hDef),
                awayTactical = TacticalRatings(aAtk, null, aDef),
                prob1 = p1,
                probX = px,
                prob2 = p2,
                prob1X = p1X,
                probX2 = pX2,
                prob12 = p12,
                exactScores = exactListCompact,
                halfTimePrediction = "Données insuffisantes",
                halfTimeSourceNote = methodStr,
                over15Pct = o15,
                over25Pct = o25,
                bttsPct = btts,
                bttsNoPct = round1(100.0 - btts),
                confidencePercent = confComputed,
                cornersNote = cornersNote,
                source = "football-data.org V4",
                updatedAtUtc = formatCurrentTimeGmtOuaga(),
                confidenceLabel = "Indice qualité (résumé serveur)"
            )
        }

        return null
    }

    /**
     * Récupère les vrais matchs à venir, l'historique réel et les analyses Poisson depuis le serveur Render.
     * ZÉRO DÉMO : aucun match fictif n'est jamais généré en cas d'erreur ou d'absence de données.
     */
    suspend fun loadUpcomingAndAnalyses(forceRefresh: Boolean = false): RepositoryLoadResult = withContext(Dispatchers.IO) {
        if (forceRefresh) {
            upcomingCache = null
            analysisCache.clear()
        } else {
            val cached = upcomingCache
            if (cached != null && (System.currentTimeMillis() - cached.savedAtMs) < UPCOMING_CACHE_TTL_MS) {
                return@withContext cached.result
            }
        }

        val existing = inFlightUpcomingRequest
        if (existing != null) {
            return@withContext existing.await()
        }

        val remainingCooldown = getRemainingCooldownSeconds()
        if (remainingCooldown > 0) {
            return@withContext RepositoryLoadResult(
                tickets = emptyList(),
                errorMessage = "Limitation API HTTP 429 active : réessayez dans ${remainingCooldown}s.",
                retryAfterSeconds = remainingCooldown
            )
        }

        var existingInsideLock: CompletableDeferred<RepositoryLoadResult>? = null
        var createdDeferred: CompletableDeferred<RepositoryLoadResult>? = null
        synchronized(upcomingLock) {
            val checkAgain = inFlightUpcomingRequest
            if (checkAgain != null) {
                existingInsideLock = checkAgain
            } else {
                val created = CompletableDeferred<RepositoryLoadResult>()
                inFlightUpcomingRequest = created
                createdDeferred = created
            }
        }
        if (existingInsideLock != null) {
            return@withContext existingInsideLock!!.await()
        }
        val deferred = createdDeferred!!

        val result = try {
            val fetched = executeLoadUpcomingAndAnalyses(forceRefresh)
            if (fetched.errorMessage == null && fetched.tickets.isNotEmpty() && !fetched.fromCache) {
                archiveStore.saveTickets(
                    tickets = fetched.tickets,
                    isHistory = false,
                    lastSyncedGmt = fetched.lastSyncedGmt,
                    serverTodayOuagaKey = fetched.serverTodayOuagaKey,
                    source = fetched.sourceInfo
                )
                fetched
            } else if (fetched.tickets.isEmpty() && fetched.errorMessage != null) {
                archiveStore.loadTickets(isHistory = false) ?: fetched
            } else {
                fetched
            }
        } catch (e: java.io.IOException) {
            val cachedFallback = loadDiskCachedMatches() ?: archiveStore.loadTickets(isHistory = false)
            val netErr = describeNetworkException(e, "/api/matches/upcoming")
            if (cachedFallback != null) {
                cachedFallback.copy(
                    errorMessage = "$netErr (cache local affiché — il y a ${cachedFallback.cacheAgeMinutes} min)",
                    fromCache = true
                )
            } else {
                RepositoryLoadResult(
                    tickets = emptyList(),
                    errorMessage = netErr
                )
            }
        } catch (e: Exception) {
            val cachedFallback = loadDiskCachedMatches()
            val errMsg = "Erreur de lecture JSON reçu de Render : ${e.message ?: e.javaClass.simpleName}"
            if (cachedFallback != null) {
                cachedFallback.copy(
                    errorMessage = "$errMsg (cache local affiché — il y a ${cachedFallback.cacheAgeMinutes} min)",
                    fromCache = true
                )
            } else {
                RepositoryLoadResult(
                    tickets = emptyList(),
                    errorMessage = errMsg
                )
            }
        } finally {
            synchronized(upcomingLock) {
                if (inFlightUpcomingRequest === deferred) {
                    inFlightUpcomingRequest = null
                }
            }
        }
        deferred.complete(result)
        result
    }

    private fun executeLoadUpcomingAndAnalyses(forceRefresh: Boolean = false): RepositoryLoadResult {
        val refreshQuery = if (forceRefresh) "?refresh=1" else ""
        var resolvedTodayOuaga = getTodayOuagaDateKey()
        val mergedById = LinkedHashMap<String, JsonObject>()
        val idByFixtureKey = mutableMapOf<String, String>()
        var upcomingError: String? = null
        var authOrRateLimitBlocked = false

        val todayQueryPrefetch = "?date=$resolvedTodayOuaga"
        val todayFuture = if (getRemainingCooldownSeconds() == 0) {
            parallelFetchPool.submit<HttpResponseData?> {
                try { httpGetWithMeta("/api/matches$todayQueryPrefetch") } catch (_: Exception) { null }
            }
        } else null
        val upcomingQuery = if (forceRefresh) "?days=10&refresh=1" else "?days=10"
        val upResp = httpGetWithMeta("/api/matches/upcoming$upcomingQuery")
        val upCode = upResp.code
        val upBody = upResp.body
        if (upCode != 200) {
            val errObj = parseJsonObjectSafe(upBody, upResp.contentType)
            val apiMsg = errObj?.get("message")?.takeIf { !it.isJsonNull }?.asString
            val errCodeStr = errObj?.get("error")?.takeIf { !it.isJsonNull }?.asString ?: ""
            if (upCode == 429) {
                val waitSec = registerRateLimitCooldown(extractRetryAfterSeconds(upResp.retryAfterHeaderSeconds, upBody))
                return RepositoryLoadResult(
                    tickets = emptyList(),
                    errorMessage = "Limitation HTTP 429 : patientez ${waitSec}s avant de réessayer. ${apiMsg ?: ""}".trim(),
                    retryAfterSeconds = waitSec,
                    lastSyncedGmt = formatCurrentTimeGmtOuaga(),
                    serverTodayOuagaKey = resolvedTodayOuaga
                )
            }
            if (errCodeStr == "INVALID_API_KEY" || errCodeStr == "API_KEY_MISSING" || (upCode == 401 && (apiMsg?.contains("football-data", ignoreCase = true) == true || apiMsg?.contains("api token", ignoreCase = true) == true))) {
                authOrRateLimitBlocked = true
            }
            upcomingError = if (errObj == null && (looksLikeHtmlResponse(upBody, upResp.contentType) || upBody.isBlank())) {
                buildInvalidJsonErrorMessage("/api/matches/upcoming", upResp)
            } else {
                normalizeApiErrorMessage(upCode, apiMsg, "/api/matches/upcoming", errCodeStr)
            }
        } else {
            val upJson = parseJsonObjectSafe(upBody, upResp.contentType)
            if (upJson == null) {
                upcomingError = buildInvalidJsonErrorMessage("/api/matches/upcoming", upResp)
            } else {
                val upStatus = upJson.get("status")?.takeIf { !it.isJsonNull }?.asString
                val upSuccess = upJson.get("success")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                if (upStatus != "OK" && !upSuccess) {
                    val msg = upJson.get("message")?.takeIf { !it.isJsonNull }?.asString
                    val upErrCode = upJson.get("error")?.takeIf { !it.isJsonNull }?.asString
                    upcomingError = normalizeApiErrorMessage(upCode, msg, "/api/matches/upcoming", upErrCode)
                } else {
                    val serverToday = upJson.get("today")?.takeIf { !it.isJsonNull }?.asString
                    if (!serverToday.isNullOrBlank() && serverToday.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) {
                        resolvedTodayOuaga = serverToday
                    }
                    val upArr = extractArraySafe(upJson, "matches")
                    if (upArr == null) {
                        upcomingError = "Format JSON invalide reçu de /api/matches/upcoming : champ 'matches' absent."
                    } else {
                        for (el in upArr) {
                            if (!el.isJsonObject) continue
                            val obj = el.safeAsObj() ?: continue
                            if (!isValidMatchJson(obj)) continue
                            addDeduplicatedMatch(mergedById, idByFixtureKey, obj)
                        }
                    }
                }
            }
        }

        // Récupérer explicitement les matchs réels du jour (/api/matches?date=YYYY-MM-DD, fuseau Africa/Ouagadougou)
        if (!authOrRateLimitBlocked && getRemainingCooldownSeconds() == 0) {
            try {
                val prefetched = try { todayFuture?.get() } catch (_: Exception) { null }
                val todayResp = prefetched ?: run {
                    val todayQuery = if (forceRefresh && upCode != 200) "?date=$resolvedTodayOuaga&refresh=1" else "?date=$resolvedTodayOuaga"
                    httpGetWithMeta("/api/matches$todayQuery")
                }
                if (todayResp.code == 200) {
                    val todayJson = parseJsonObjectSafe(todayResp.body, todayResp.contentType)
                    val todayStatus = todayJson?.get("status")?.takeIf { !it.isJsonNull }?.asString
                    val todaySuccess = todayJson?.get("success")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                    if (todayJson != null && (todayStatus == "OK" || todaySuccess)) {
                        val srvToday = todayJson.get("today")?.takeIf { !it.isJsonNull }?.asString
                        if (!srvToday.isNullOrBlank() && srvToday.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) {
                            resolvedTodayOuaga = srvToday
                        }
                        val todayArr = extractArraySafe(todayJson, "matches") ?: JsonArray()
                        for (el in todayArr) {
                            if (!el.isJsonObject) continue
                            val obj = el.safeAsObj() ?: continue
                            if (!isValidMatchJson(obj)) continue
                            val objDateKey = obj.get("ouagaDateKey")?.takeIf { !it.isJsonNull }?.asString
                                ?.takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
                                ?: formatDateKeyOuaga(obj.get("utcDate")?.takeIf { !it.isJsonNull }?.asString)
                            if (objDateKey.isNotBlank() && objDateKey != resolvedTodayOuaga) continue
                            // Les matchs live/du jour de /api/matches priment sur /api/matches/upcoming (zéro doublon)
                            addDeduplicatedMatch(mergedById, idByFixtureKey, obj)
                        }
                    }
                } else if (todayResp.code == 429) {
                    registerRateLimitCooldown(extractRetryAfterSeconds(todayResp.retryAfterHeaderSeconds, todayResp.body))
                }
            } catch (_: Exception) {
            }
        }

        if (mergedById.isEmpty() && upcomingError != null) {
            return RepositoryLoadResult(
                tickets = emptyList(),
                errorMessage = upcomingError,
                sourceInfo = "Render (${getBaseUrl()})",
                lastSyncedGmt = formatCurrentTimeGmtOuaga(),
                serverTodayOuagaKey = resolvedTodayOuaga
            )
        }

        val matchesArray = JsonArray().apply {
            for (obj in mergedById.values) add(obj)
        }
        if (matchesArray.size() == 0) {
            return RepositoryLoadResult(
                tickets = emptyList(),
                errorMessage = null,
                sourceInfo = "Render (${getBaseUrl()})",
                lastSyncedGmt = formatCurrentTimeGmtOuaga(),
                serverTodayOuagaKey = resolvedTodayOuaga
            )
        }

        val serverAnalysesByMatch = mutableMapOf<String, JsonObject>()
        var analysesNotice: String? = null
        val prefs = Drabo73Application.instance.preferencesManager
        val ownerToken = if (prefs.isOwnerAdmin) prefs.ownerSessionToken else null
        if (getRemainingCooldownSeconds() == 0) {
            try {
                val bulkLimit = matchesArray.size().coerceIn(30, 250)
                val bulkQuery = if (forceRefresh) "?limit=$bulkLimit&refresh=1" else "?limit=$bulkLimit"
                val anResp = httpGetWithMeta("/api/analyses$bulkQuery", ownerToken)
                if (anResp.code == 200) {
                    val anJson = parseJsonObjectSafe(anResp.body, anResp.contentType)
                    if (anJson != null) {
                        val anArr = extractArraySafe(anJson, "analyses") ?: JsonArray()
                        for (el in anArr) {
                            if (!el.isJsonObject) continue
                            val aObj = el.safeAsObj() ?: continue
                            val mId = aObj.get("matchId")?.takeIf { !it.isJsonNull }?.asString
                            if (!mId.isNullOrBlank()) {
                                serverAnalysesByMatch[mId] = aObj
                            }
                        }
                        if (serverAnalysesByMatch.isEmpty()) {
                            val bulkMatchesArr = extractArraySafe(anJson, "matches") ?: JsonArray()
                            for (el in bulkMatchesArr) {
                                if (!el.isJsonObject) continue
                                val mObj = el.safeAsObj() ?: continue
                                val nestedAnalysis = mObj.safeObj("analysis") ?: continue
                                val mId = nestedAnalysis.get("matchId")?.takeIf { !it.isJsonNull }?.asString
                                    ?: mObj.get("id")?.takeIf { !it.isJsonNull }?.asString
                                if (!mId.isNullOrBlank()) {
                                    serverAnalysesByMatch[mId] = nestedAnalysis
                                }
                            }
                        }
                        val note = anJson.get("rateLimitNote")?.takeIf { !it.isJsonNull }?.asString
                        if (!note.isNullOrBlank()) {
                            analysesNotice = note
                        }
                    } else {
                        analysesNotice = buildInvalidJsonErrorMessage("/api/analyses", anResp)
                    }
                } else if (anResp.code == 429) {
                    val waitSec = registerRateLimitCooldown(extractRetryAfterSeconds(anResp.retryAfterHeaderSeconds, anResp.body))
                    analysesNotice = "Limitation API HTTP 429 sur /api/analyses (patientez ${waitSec}s) — bascule sur l'historique récent."
                } else if (anResp.code == 404) {
                    analysesNotice = "Serveur Render non encore mis à jour (/api/analyses HTTP 404) — calcul Poisson local actif sur les matchs récents ; appuyez sur un match pour tenter l'analyse."
                } else {
                    val bulkErrObj = parseJsonObjectSafe(anResp.body, anResp.contentType)
                    val bulkErrMsg = bulkErrObj?.get("message")?.takeIf { !it.isJsonNull }?.asString
                    analysesNotice = if (!bulkErrMsg.isNullOrBlank()) bulkErrMsg else "Service /api/analyses indisponible (HTTP ${anResp.code}) — calcul local sur l'historique récent."
                }
            } catch (e: Exception) {
                analysesNotice = "Impossible de charger /api/analyses (${e.message ?: "Erreur réseau"}) — appuyez sur un match pour charger ses 5 derniers matchs."
            }
        }

        val finishedMatches = mutableListOf<JsonObject>()
        if ((serverAnalysesByMatch.isEmpty() || serverAnalysesByMatch.size < matchesArray.size()) && getRemainingCooldownSeconds() == 0) {
            try {
                val histResp = httpGetWithMeta("/api/matches/history$refreshQuery")
                if (histResp.code == 200) {
                    val histJson = parseJsonObjectSafe(histResp.body, histResp.contentType)
                    val histArr = extractArraySafe(histJson, "matches") ?: JsonArray()
                    for (el in histArr) {
                        if (!el.isJsonObject) continue
                        val obj = el.safeAsObj() ?: continue
                        if (obj.get("status")?.takeIf { !it.isJsonNull }?.asString == "FINISHED") {
                            finishedMatches.add(obj)
                        }
                    }
                } else if (histResp.code == 429) {
                    registerRateLimitCooldown(extractRetryAfterSeconds(histResp.retryAfterHeaderSeconds, histResp.body))
                }
            } catch (_: Exception) {
            }
        }
        cachedFinishedMatches = finishedMatches

        val teamMap = mutableMapOf<String, Pair<Long, Long>>()
        val resultTickets = mutableListOf<PronoTicket>()
        for (i in 0 until matchesArray.size()) {
            val el = matchesArray[i]
            if (!el.isJsonObject) continue
            val m = el.safeAsObj() ?: continue
            val idStr = m.get("id")?.takeIf { !it.isJsonNull }?.asString ?: "m_$i"
            val rawUtc = m.get("utcDate")?.takeIf { !it.isJsonNull }?.asString
            val formattedDate = formatMatchDateTimeOuaga(rawUtc)
            val serverDateKey = m.get("ouagaDateKey")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
            val serverKickoff = m.get("kickoffTimeOuaga")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.matches(Regex("\\d{2}:\\d{2}")) }
            val dateKeyStr = serverDateKey ?: formatDateKeyOuaga(rawUtc)
            val kickoffStr = serverKickoff ?: formatKickoffTimeOuaga(rawUtc)
            val statusStr = mapMatchStatusLabel(m.get("status")?.takeIf { !it.isJsonNull }?.asString)
            val compObj = m.get("competition")?.takeIf { it.isJsonObject }?.asJsonObject
            val compName = compObj?.get("name")?.takeIf { !it.isJsonNull }?.asString ?: "Compétition Officielle"
            val compEmblem = sanitizeHttpsUrl(compObj?.get("emblem")?.takeIf { !it.isJsonNull }?.asString)
            val areaObj = m.get("area")?.takeIf { it.isJsonObject }?.asJsonObject
            val areaName = areaObj?.get("name")?.takeIf { !it.isJsonNull }?.asString ?: ""
            val areaFlag = sanitizeHttpsUrl(areaObj?.get("flag")?.takeIf { !it.isJsonNull }?.asString)
            val venueName = m.get("venue")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val stadiumImgUrl = sanitizeHttpsUrl(m.get("stadiumImageUrl")?.takeIf { !it.isJsonNull }?.asString)
            val homePlayerImgUrl = sanitizeHttpsUrl(m.get("homePlayerImageUrl")?.takeIf { !it.isJsonNull }?.asString)
            val awayPlayerImgUrl = sanitizeHttpsUrl(m.get("awayPlayerImageUrl")?.takeIf { !it.isJsonNull }?.asString)
            val homeObj = m.get("homeTeam")?.takeIf { it.isJsonObject }?.asJsonObject
            val awayObj = m.get("awayTeam")?.takeIf { it.isJsonObject }?.asJsonObject
            val homeId = homeObj?.get("id")?.takeIf { !it.isJsonNull }?.asLong ?: -1L
            val awayId = awayObj?.get("id")?.takeIf { !it.isJsonNull }?.asLong ?: -1L
            val homeName = homeObj?.get("name")?.takeIf { !it.isJsonNull }?.asString
                ?: homeObj?.get("shortName")?.takeIf { !it.isJsonNull }?.asString ?: "Domicile"
            val awayName = awayObj?.get("name")?.takeIf { !it.isJsonNull }?.asString
                ?: awayObj?.get("shortName")?.takeIf { !it.isJsonNull }?.asString ?: "Extérieur"
            val homeCrest = sanitizeHttpsUrl(homeObj?.get("crest")?.takeIf { !it.isJsonNull }?.asString)
            val awayCrest = sanitizeHttpsUrl(awayObj?.get("crest")?.takeIf { !it.isJsonNull }?.asString)
            val scoreObj = m.get("score")?.takeIf { it.isJsonObject }?.asJsonObject
            val ftScoreObj = scoreObj?.get("fullTime")?.takeIf { it.isJsonObject }?.asJsonObject
            val ftHome = ftScoreObj?.get("home")?.takeIf { !it.isJsonNull }?.asInt
            val ftAway = ftScoreObj?.get("away")?.takeIf { !it.isJsonNull }?.asInt
            val scoreStr = if (ftHome != null && ftAway != null) {
                "$ftHome - $ftAway"
            } else {
                "VS"
            }
            val htScoreObj = scoreObj?.get("halfTime")?.takeIf { it.isJsonObject }?.asJsonObject
            val htHome = htScoreObj?.get("home")?.takeIf { !it.isJsonNull }?.asInt
            val htAway = htScoreObj?.get("away")?.takeIf { !it.isJsonNull }?.asInt
            val htScoreStr = if (htHome != null && htAway != null) "MT $htHome - $htAway" else ""
            teamMap[idStr] = Pair(homeId, awayId)

            val serverObj = serverAnalysesByMatch[idStr]
            val predictionText: String
            val confidencePct: Int
            val category: TicketCategory
            val isVipOnly: Boolean
            var hasAnalysis5m = false
            var autoMatchAnalysis: MatchAnalysis? = null
            var ticketCornersAvailable = false
            var prono1N2Text = "1N2 • —"
            var pronoDcText = "DC • —"
            var pronoOuText = "+2.5 • —"
            var pronoBttsText = "BTTS • —"
            var pronoCornersText = "INDISP."

            if (serverObj != null) {
                val parsedBulk = try {
                    parseServerAnalysisDetail(
                        a = serverObj,
                        fallbackMatchId = idStr,
                        fallbackMatchName = "$homeName vs $awayName",
                        fallbackComp = compName,
                        fallbackUtc = formattedDate,
                        fallbackConf = 60
                    )
                } catch (_: Exception) {
                    null
                }
                if (parsedBulk != null && !parsedBulk.insufficientData) {
                    analysisCache[idStr] = CachedAnalysisEntry(parsedBulk, System.currentTimeMillis())
                    hasAnalysis5m = true
                    autoMatchAnalysis = parsedBulk.matchAnalysis
                    ticketCornersAvailable = parsedBulk.cornersAvailable
                    prono1N2Text = when {
                        parsedBulk.prob1 >= parsedBulk.probX && parsedBulk.prob1 >= parsedBulk.prob2 -> "1 (${parsedBulk.prob1.roundToInt()}%)"
                        parsedBulk.prob2 >= parsedBulk.prob1 && parsedBulk.prob2 >= parsedBulk.probX -> "2 (${parsedBulk.prob2.roundToInt()}%)"
                        else -> "N (${parsedBulk.probX.roundToInt()}%)"
                    }
                    pronoDcText = if (parsedBulk.prob1X >= parsedBulk.probX2) {
                        "1X (${parsedBulk.prob1X.roundToInt()}%)"
                    } else {
                        "X2 (${parsedBulk.probX2.roundToInt()}%)"
                    }
                    pronoOuText = if (parsedBulk.over25Pct >= 50.0) {
                        "+2.5 (${parsedBulk.over25Pct.roundToInt()}%)"
                    } else {
                        "-2.5 (${(100.0 - parsedBulk.over25Pct).coerceIn(0.0, 100.0).roundToInt()}%)"
                    }
                    pronoBttsText = if (parsedBulk.bttsPct >= 50.0) {
                        "OUI (${parsedBulk.bttsPct.roundToInt()}%)"
                    } else {
                        "NON (${(100.0 - parsedBulk.bttsPct).coerceIn(0.0, 100.0).roundToInt()}%)"
                    }
                    pronoCornersText = if (parsedBulk.cornersAvailable && parsedBulk.cornersSummaryText.isNotBlank()) {
                        parsedBulk.cornersSummaryText.lineSequence().firstOrNull()?.take(14).orEmpty().ifBlank { "VIP OK" }
                    } else {
                        "INDISP."
                    }
                    val topScore = parsedBulk.exactScores.firstOrNull()?.score ?: "-"
                    val bestDcLabel = if (parsedBulk.prob1X >= parsedBulk.probX2) {
                        "Poisson 1X (${parsedBulk.prob1X}%)"
                    } else {
                        "Poisson X2 (${parsedBulk.probX2}%)"
                    }
                    predictionText = "$bestDcLabel • Score est. $topScore • Appuyer pour détails 5M"
                    confidencePct = parsedBulk.confidencePercent
                    category = if (confidencePct >= 70) TicketCategory.VIP_GOLD else TicketCategory.SAFE
                    isVipOnly = category == TicketCategory.VIP_GOLD
                } else {
                    predictionText = "Appuyer pour charger les 5 derniers matchs officiels (/api/analyses/$idStr)"
                    confidencePct = 0
                    category = TicketCategory.SAFE
                    isVipOnly = false
                }
            } else {
                val analysis = computeLocalPoissonAnalysis(
                    idStr, compName, formattedDate, homeId, homeName, awayId, awayName, finishedMatches
                )
                if (!analysis.insufficientData) {
                    analysisCache[idStr] = CachedAnalysisEntry(analysis, System.currentTimeMillis())
                    hasAnalysis5m = true
                    autoMatchAnalysis = analysis.matchAnalysis
                    prono1N2Text = when {
                        analysis.prob1 >= analysis.probX && analysis.prob1 >= analysis.prob2 -> "1 (${analysis.prob1.roundToInt()}%)"
                        analysis.prob2 >= analysis.prob1 && analysis.prob2 >= analysis.probX -> "2 (${analysis.prob2.roundToInt()}%)"
                        else -> "N (${analysis.probX.roundToInt()}%)"
                    }
                    pronoDcText = if (analysis.prob1X >= analysis.probX2) {
                        "1X (${analysis.prob1X.roundToInt()}%)"
                    } else {
                        "X2 (${analysis.probX2.roundToInt()}%)"
                    }
                    pronoOuText = if (analysis.over25Pct >= 50.0) {
                        "+2.5 (${analysis.over25Pct.roundToInt()}%)"
                    } else {
                        "-2.5 (${(100.0 - analysis.over25Pct).coerceIn(0.0, 100.0).roundToInt()}%)"
                    }
                    pronoBttsText = if (analysis.bttsPct >= 50.0) {
                        "OUI (${analysis.bttsPct.roundToInt()}%)"
                    } else {
                        "NON (${(100.0 - analysis.bttsPct).coerceIn(0.0, 100.0).roundToInt()}%)"
                    }
                    pronoCornersText = "INDISP."
                    val topScore = analysis.exactScores.firstOrNull()?.score ?: "-"
                    predictionText = if (analysis.prob1X >= analysis.probX2) {
                        "Poisson 1X (${analysis.prob1X}%) • Score est. $topScore • Appuyer pour détails 5M"
                    } else {
                        "Poisson X2 (${analysis.probX2}%) • Score est. $topScore • Appuyer pour détails 5M"
                    }
                    confidencePct = analysis.confidencePercent
                    category = if (confidencePct >= 70) TicketCategory.VIP_GOLD else TicketCategory.SAFE
                    isVipOnly = category == TicketCategory.VIP_GOLD
                } else {
                    predictionText = "Appuyer pour charger l'analyse Poisson 5M (football-data.org v4)"
                    confidencePct = 0
                    category = TicketCategory.SAFE
                    isVipOnly = false
                }
            }

            val shortSummary = if (hasAnalysis5m) {
                predictionText.substringBefore(" • Appuyer")
            } else {
                "Analyse Poisson 5M • Appuyer pour charger"
            }
            resultTickets.add(
                PronoTicket(
                    id = "real_$idStr",
                    title = "$homeName vs $awayName",
                    category = category,
                    dateDisplay = "$compName • $formattedDate • $statusStr",
                    totalOdds = 0.0,
                    confidencePercent = confidencePct,
                    isVipOnly = isVipOnly,
                    hasAnalysis5m = hasAnalysis5m,
                    dateKey = dateKeyStr,
                    kickoffTime = kickoffStr,
                    competitionName = compName,
                    competitionEmblemUrl = compEmblem,
                    areaName = areaName,
                    areaFlagUrl = areaFlag,
                    continent = resolveContinentName(m.get("continent")?.takeIf { !it.isJsonNull }?.asString, areaName, compName),
                    country = m.get("country")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() } ?: areaName.ifBlank { "International" },
                    venueName = venueName,
                    stadiumImageUrl = stadiumImgUrl,
                    homePlayerImageUrl = homePlayerImgUrl,
                    awayPlayerImageUrl = awayPlayerImgUrl,
                    homeTeamName = homeName,
                    awayTeamName = awayName,
                    homeTeamId = if (homeId > 0L) homeId else 0L,
                    awayTeamId = if (awayId > 0L) awayId else 0L,
                    homeCrestUrl = homeCrest,
                    awayCrestUrl = awayCrest,
                    scoreText = scoreStr,
                    halfTimeScoreText = htScoreStr,
                    homeScore = ftHome,
                    awayScore = ftAway,
                    statusLabel = statusStr,
                    pronosticSummary = shortSummary,
                    prono1N2 = prono1N2Text,
                    pronoDoubleChance = pronoDcText,
                    pronoOverUnder = pronoOuText,
                    pronoBtts = pronoBttsText,
                    pronoCorners = pronoCornersText,
                    matchAnalysis = autoMatchAnalysis,
                    cornersAvailable = ticketCornersAvailable,
                    matches = listOf(
                        SubMatch(
                            id = idStr,
                            league = compName,
                            homeTeam = homeName,
                            awayTeam = awayName,
                            prediction = predictionText,
                            odds = 0.0
                        )
                    )
                )
            )
        }
        cachedTeamIdsByMatch = teamMap

        val dedupedTickets = resultTickets.distinctBy { it.id }
        val loaded = RepositoryLoadResult(
            tickets = dedupedTickets,
            sourceInfo = "Render (${getBaseUrl()})",
            analysesNotice = analysesNotice,
            lastSyncedGmt = formatCurrentTimeGmtOuaga(),
            serverTodayOuagaKey = resolvedTodayOuaga
        )
        upcomingCache = CachedUpcomingEntry(loaded, System.currentTimeMillis())
        saveUpcomingDiskCache(loaded)
        return loaded
    }

    fun getTodayTickets(): Flow<List<PronoTicket>> = flow {
        val res = loadUpcomingAndAnalyses()
        emit(res.tickets)
    }.flowOn(Dispatchers.IO)

    suspend fun loadRealHistory(forceRefresh: Boolean = false): RepositoryLoadResult = withContext(Dispatchers.IO) {
        val rem = getRemainingCooldownSeconds()
        if (rem > 0) {
            return@withContext RepositoryLoadResult(
                tickets = emptyList(),
                errorMessage = "Limitation API HTTP 429 active : réessayez dans ${rem}s.",
                retryAfterSeconds = rem
            )
        }
        try {
            val refreshQuery = if (forceRefresh) "?refresh=1" else ""
            val resp = httpGetWithMeta("/api/matches/history$refreshQuery")
            val code = resp.code
            val body = resp.body
            if (code == 429) {
                val waitSec = registerRateLimitCooldown(extractRetryAfterSeconds(resp.retryAfterHeaderSeconds, body))
                return@withContext RepositoryLoadResult(
                    tickets = emptyList(),
                    errorMessage = "Limitation HTTP 429 sur /api/matches/history : patientez ${waitSec}s avant de réessayer.",
                    retryAfterSeconds = waitSec
                )
            }
            if (code != 200) {
                val errObj = parseJsonObjectSafe(body, resp.contentType)
                val apiMsg = errObj?.get("message")?.takeIf { !it.isJsonNull }?.asString
                val histErrCode = errObj?.get("error")?.takeIf { !it.isJsonNull }?.asString
                val resolvedHistErr = if (errObj == null && (looksLikeHtmlResponse(body, resp.contentType) || body.isBlank())) {
                    buildInvalidJsonErrorMessage("/api/matches/history", resp)
                } else {
                    normalizeApiErrorMessage(code, apiMsg, "/api/matches/history", histErrCode)
                }
                return@withContext RepositoryLoadResult(
                    tickets = emptyList(),
                    errorMessage = resolvedHistErr
                )
            }
            val json = parseJsonObjectSafe(body, resp.contentType)
                ?: return@withContext RepositoryLoadResult(
                    tickets = emptyList(),
                    errorMessage = buildInvalidJsonErrorMessage("/api/matches/history", resp)
                )
            val histStatus = json.get("status")?.takeIf { !it.isJsonNull }?.asString
            val histSuccess = json.get("success")?.takeIf { !it.isJsonNull }?.asBoolean
            if (histStatus == "ERROR" || histSuccess == false) {
                val msg = json.get("message")?.takeIf { !it.isJsonNull }?.asString ?: "Erreur API /api/matches/history"
                return@withContext RepositoryLoadResult(emptyList(), msg)
            }
            val arr = extractArraySafe(json, "matches")
                ?: return@withContext RepositoryLoadResult(
                    tickets = emptyList(),
                    errorMessage = "Format JSON invalide reçu de /api/matches/history : champ 'matches' absent."
                )
            val list = mutableListOf<PronoTicket>()

            for (i in 0 until arr.size()) {
                val el = arr[i]
                if (!el.isJsonObject) continue
                val m = el.safeAsObj() ?: continue
                if (m.get("status")?.takeIf { !it.isJsonNull }?.asString != "FINISHED") continue
                val idStr = m.get("id")?.takeIf { !it.isJsonNull }?.asString ?: "hist_$i"
                val rawHistUtc = m.get("utcDate")?.takeIf { !it.isJsonNull }?.asString
                val formattedDate = formatMatchDateTimeOuaga(rawHistUtc)
                val histDateKey = formatDateKeyOuaga(rawHistUtc)
                val histKickoff = formatKickoffTimeOuaga(rawHistUtc)
                val compObj = m.get("competition")?.takeIf { it.isJsonObject }?.asJsonObject
                val compName = compObj?.get("name")?.takeIf { !it.isJsonNull }?.asString ?: "Compétition Officielle"
                val compEmblem = sanitizeHttpsUrl(compObj?.get("emblem")?.takeIf { !it.isJsonNull }?.asString)
                val areaObj = m.get("area")?.takeIf { it.isJsonObject }?.asJsonObject
                val areaName = areaObj?.get("name")?.takeIf { !it.isJsonNull }?.asString ?: ""
                val areaFlag = sanitizeHttpsUrl(areaObj?.get("flag")?.takeIf { !it.isJsonNull }?.asString)
                val venueName = m.get("venue")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                val homeObj = m.get("homeTeam")?.takeIf { it.isJsonObject }?.asJsonObject
                val awayObj = m.get("awayTeam")?.takeIf { it.isJsonObject }?.asJsonObject
                val homeId = homeObj?.get("id")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                val awayId = awayObj?.get("id")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                val homeName = homeObj?.get("name")?.takeIf { !it.isJsonNull }?.asString
                    ?: homeObj?.get("shortName")?.takeIf { !it.isJsonNull }?.asString ?: "Domicile"
                val awayName = awayObj?.get("name")?.takeIf { !it.isJsonNull }?.asString
                    ?: awayObj?.get("shortName")?.takeIf { !it.isJsonNull }?.asString ?: "Extérieur"
                val homeCrest = sanitizeHttpsUrl(homeObj?.get("crest")?.takeIf { !it.isJsonNull }?.asString)
                val awayCrest = sanitizeHttpsUrl(awayObj?.get("crest")?.takeIf { !it.isJsonNull }?.asString)
                val scoreObj = m.get("score")?.takeIf { it.isJsonObject }?.asJsonObject
                val ft = scoreObj?.get("fullTime")?.takeIf { it.isJsonObject }?.asJsonObject
                val hScoreInt = ft?.get("home")?.takeIf { !it.isJsonNull }?.asInt
                val aScoreInt = ft?.get("away")?.takeIf { !it.isJsonNull }?.asInt
                val hScore = hScoreInt?.toString() ?: "?"
                val aScore = aScoreInt?.toString() ?: "?"
                val ht = scoreObj?.get("halfTime")?.takeIf { it.isJsonObject }?.asJsonObject
                val htH = ht?.get("home")?.takeIf { !it.isJsonNull }?.asInt
                val htA = ht?.get("away")?.takeIf { !it.isJsonNull }?.asInt
                val htStr = if (htH != null && htA != null) "MT $htH - $htA" else ""

                list.add(
                    PronoTicket(
                        id = "hist_$idStr",
                        title = "$homeName $hScore - $aScore $awayName",
                        category = TicketCategory.SAFE,
                        dateDisplay = "$compName • $formattedDate • ✓ Terminé",
                        totalOdds = 0.0,
                        confidencePercent = 100,
                        isVipOnly = false,
                        status = BetStatus.WON,
                        dateKey = histDateKey,
                        kickoffTime = histKickoff,
                        competitionName = compName,
                        competitionEmblemUrl = compEmblem,
                        areaName = areaName,
                        areaFlagUrl = areaFlag,
                        continent = resolveContinentName(m.get("continent")?.takeIf { !it.isJsonNull }?.asString, areaName, compName),
                        country = m.get("country")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() } ?: areaName.ifBlank { "International" },
                        venueName = venueName,
                        homeTeamName = homeName,
                        awayTeamName = awayName,
                        homeTeamId = if (homeId > 0L) homeId else 0L,
                        awayTeamId = if (awayId > 0L) awayId else 0L,
                        homeCrestUrl = homeCrest,
                        awayCrestUrl = awayCrest,
                        scoreText = "$hScore - $aScore",
                        halfTimeScoreText = htStr,
                        homeScore = hScoreInt,
                        awayScore = aScoreInt,
                        statusLabel = "✓ Terminé",
                        pronosticSummary = "Score final officiel : $hScore - $aScore",
                        matches = listOf(
                            SubMatch(
                                id = idStr,
                                league = compName,
                                homeTeam = homeName,
                                awayTeam = awayName,
                                prediction = "Score final officiel : $hScore - $aScore",
                                odds = 0.0
                            )
                        )
                    )
                )
                if (list.size >= 500) break
            }

            val dedupedHist = list.distinctBy { it.id }
            if (dedupedHist.isNotEmpty()) {
                archiveStore.saveTickets(
                    tickets = dedupedHist,
                    isHistory = true,
                    lastSyncedGmt = formatCurrentTimeGmtOuaga(),
                    serverTodayOuagaKey = "",
                    source = "Render /api/matches/history"
                )
            }
            RepositoryLoadResult(
                tickets = dedupedHist,
                errorMessage = null,
                lastSyncedGmt = formatCurrentTimeGmtOuaga()
            )
        } catch (e: Exception) {
            archiveStore.loadTickets(isHistory = true) ?: RepositoryLoadResult(
                tickets = emptyList(),
                errorMessage = "Erreur connexion /api/matches/history : ${e.message}"
            )
        }
    }

    fun getHistoryTickets(): Flow<List<PronoTicket>> = flow {
        emit(loadRealHistory().tickets)
    }.flowOn(Dispatchers.IO)

    suspend fun runServerDiagnostics(): List<EndpointCheck> = withContext(Dispatchers.IO) {
        val endpoints = listOf(
            "/api/status",
            "/api/health",
            "/api/matches/upcoming",
            "/api/matches/history",
            "/api/football-diagnostic",
            "/api/analyses"
        )
        endpoints.map { ep ->
            try {
                val resp = httpGetWithMeta(ep)
                val code = resp.code
                val jsonObj = parseJsonObjectSafe(resp.body, resp.contentType)
                if (jsonObj == null) {
                    EndpointCheck(ep, code, false, buildInvalidJsonErrorMessage(ep, resp))
                } else {
                    val footballDataObj = if (ep == "/api/status" && jsonObj.get("footballData")?.isJsonObject == true) {
                        jsonObj.safeObj("footballData")
                    } else {
                        null
                    }
                    val statusField = jsonObj.get("status")?.takeIf { !it.isJsonNull }?.asString
                    val successField = jsonObj.get("success")?.takeIf { !it.isJsonNull }?.asBoolean
                    val fbConnected = footballDataObj?.get("connected")?.takeIf { !it.isJsonNull }?.asBoolean ?: true
                    val fbCode = footballDataObj?.get("httpStatus")?.takeIf { !it.isJsonNull }?.asInt ?: code
                    val parsedMsg = footballDataObj?.get("message")?.takeIf { !it.isJsonNull }?.asString
                        ?: jsonObj.get("message")?.takeIf { !it.isJsonNull }?.asString
                    val okCheck = code == 200 && fbConnected && statusField != "ERROR" && successField != false
                    val ownerConfiguredFlag = if (ep == "/api/status") {
                        jsonObj.get("ownerConfigured")?.takeIf { !it.isJsonNull }?.asBoolean
                    } else null
                    val ownerSuffix = when (ownerConfiguredFlag) {
                        true -> " • ADMIN Render configuré"
                        false -> " • ADMIN Render non configuré"
                        else -> ""
                    }
                    val summary = when {
                        okCheck -> "OK (HTTP 200$ownerSuffix)"
                        !parsedMsg.isNullOrBlank() -> "HTTP $fbCode • $parsedMsg"
                        else -> "HTTP $code • Réponse inattendue"
                    }
                    EndpointCheck(ep, fbCode, okCheck, summary)
                }
            } catch (e: Exception) {
                EndpointCheck(ep, 0, false, "Erreur : ${e.message}")
            }
        }
    }

    suspend fun verifyStoredOwnerSession(ownerToken: String): OwnerSessionCheckResult = withContext(Dispatchers.IO) {
        val cleanToken = Constants.stripInvisibleChars(ownerToken).trim()
        if (cleanToken.isBlank()) return@withContext OwnerSessionCheckResult(valid = false, explicitRejected = true)
        try {
            var (code, body) = httpGetWithAuth("/api/owner/access", cleanToken)
            if (code == 404 || code == 405) {
                val fallback1 = httpGetWithAuth("/api/owner/verify", cleanToken)
                code = fallback1.first
                body = fallback1.second
            }
            if (code == 404 || code == 405) {
                val fallback2 = httpGetWithAuth("/api/vip/owner-status", cleanToken)
                code = fallback2.first
                body = fallback2.second
            }
            if (code == 404 || code == 405) {
                val fallback3 = httpPostJson("/api/vip/owner-status", JsonObject(), ownerToken)
                code = fallback3.first
                body = fallback3.second
            }
            if (code in 200..299) {
                val json = parseJsonObjectSafe(body)
                val isOwner = (json?.get("isOwner")?.takeIf { !it.isJsonNull }?.asBoolean == true) ||
                    (json?.get("owner")?.takeIf { !it.isJsonNull }?.asBoolean == true)
                val role = json?.get("role")?.takeIf { !it.isJsonNull }?.asString?.uppercase() ?: ""
                val vipPlan = json?.get("vipPlan")?.takeIf { !it.isJsonNull }?.asString?.uppercase() ?: ""
                val vipLifetime = (json?.get("vipLifetime")?.takeIf { !it.isJsonNull }?.asBoolean == true) ||
                    (json?.get("vipUnlimited")?.takeIf { !it.isJsonNull }?.asBoolean == true) ||
                    vipPlan == "ADMIN_LIFETIME" ||
                    (isOwner && (role == "ADMIN" || role.isBlank()))
                val isRoleAdmin = role == "ADMIN" || (isOwner && role.isBlank())
                val paymentBypassed = json?.get("paymentBypassed")?.takeIf { !it.isJsonNull }?.asBoolean != false
                val requiresPayment = (json?.get("requiresPayment")?.takeIf { !it.isJsonNull }?.asBoolean == true) ||
                    (json?.get("paymentRequired")?.takeIf { !it.isJsonNull }?.asBoolean == true)
                val vipActiveUntilNull = json?.let { !it.has("vipActiveUntil") || it.get("vipActiveUntil").isJsonNull } ?: true
                val email = json?.get("ownerEmail")?.takeIf { !it.isJsonNull }?.asString ?: Constants.OWNER_EMAIL
                return@withContext if (isOwner && isRoleAdmin && vipLifetime && paymentBypassed && !requiresPayment && vipActiveUntilNull) {
                    OwnerSessionCheckResult(
                        valid = true,
                        ownerEmail = email,
                        role = "ADMIN",
                        vipPlan = if (vipPlan.isNotBlank()) vipPlan else "ADMIN_LIFETIME",
                        vipLifetime = true,
                        paymentBypassed = true,
                        requiresPayment = false,
                        vipActiveUntil = null
                    )
                } else {
                    OwnerSessionCheckResult(valid = false, explicitRejected = true)
                }
            }
            if (code == 401 || code == 403) {
                return@withContext OwnerSessionCheckResult(valid = false, explicitRejected = true)
            }
            OwnerSessionCheckResult(valid = false, explicitRejected = false)
        } catch (_: Exception) {
            OwnerSessionCheckResult(valid = false, explicitRejected = false)
        }
    }

    suspend fun verifyOwnerAccess(
        identifier: String,
        passcode: String
    ): OwnerVerifyResult = withContext(Dispatchers.IO) {
        val cleanIdentifier = Constants.stripInvisibleChars(identifier).trim()
        val cleanPasscode = Constants.stripInvisibleChars(passcode).trim()
        if (cleanIdentifier.isBlank()) {
            return@withContext OwnerVerifyResult(
                ok = false,
                message = "Saisissez votre identifiant (ARON73 ou DRABO ARON) et votre code secret."
            )
        }
        if (!Constants.isOwnerLoginIdentifier(cleanIdentifier)) {
            return@withContext OwnerVerifyResult(
                ok = false,
                message = "Identifiant Propriétaire invalide. Utilisez ARON73 ou DRABO ARON (et saisissez votre mot de passe dans le second champ)."
            )
        }
        if (cleanPasscode.isBlank()) {
            return@withContext OwnerVerifyResult(
                ok = false,
                message = "Code secret Propriétaire requis."
            )
        }
        try {
            val payload = JsonObject().apply {
                addProperty("identifier", cleanIdentifier)
                addProperty("identifiant", cleanIdentifier)
                addProperty("passcode", cleanPasscode)
                addProperty("code", cleanPasscode)
                addProperty("accessCode", cleanPasscode)
                addProperty("ownerAccessCode", cleanPasscode)
                addProperty("ownerCode", cleanPasscode)
                addProperty("adminCode", cleanPasscode)
                addProperty("password", cleanPasscode)
            }
            var (code, body) = httpPostJson("/api/vip/owner-verify", payload)
            if (code == 404 || code == 405) {
                val fallback1 = httpPostJson("/api/owner/verify", payload)
                code = fallback1.first
                body = fallback1.second
            }
            if (code == 404 || code == 405) {
                val fallback2 = httpPostJson("/api/owner/access", payload)
                code = fallback2.first
                body = fallback2.second
            }
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            val isOwner = (json.get("isOwner")?.takeIf { !it.isJsonNull }?.asBoolean == true) ||
                (json.get("owner")?.takeIf { !it.isJsonNull }?.asBoolean == true)
            val role = json.get("role")?.takeIf { !it.isJsonNull }?.asString?.uppercase() ?: ""
            val vipPlan = json.get("vipPlan")?.takeIf { !it.isJsonNull }?.asString?.uppercase() ?: ""
            val vipLifetime = (json.get("vipLifetime")?.takeIf { !it.isJsonNull }?.asBoolean == true) ||
                (json.get("vipUnlimited")?.takeIf { !it.isJsonNull }?.asBoolean == true) ||
                vipPlan == "ADMIN_LIFETIME" ||
                (isOwner && (role == "ADMIN" || role.isBlank()))
            val isRoleAdmin = role == "ADMIN" || (isOwner && role.isBlank())
            val paymentBypassed = json.get("paymentBypassed")?.takeIf { !it.isJsonNull }?.asBoolean != false
            val requiresPayment = (json.get("requiresPayment")?.takeIf { !it.isJsonNull }?.asBoolean == true) ||
                (json.get("paymentRequired")?.takeIf { !it.isJsonNull }?.asBoolean == true)
            val vipActiveUntilNull = !json.has("vipActiveUntil") || json.get("vipActiveUntil").isJsonNull
            val token = json.get("ownerToken")?.takeIf { !it.isJsonNull }?.asString
                ?: json.get("token")?.takeIf { !it.isJsonNull }?.asString
            val email = json.get("ownerEmail")?.takeIf { !it.isJsonNull }?.asString ?: Constants.OWNER_EMAIL
            val claimedNow = json.get("claimedNow")?.takeIf { !it.isJsonNull }?.asBoolean == true
            val serverMsg = json.get("message")?.takeIf { !it.isJsonNull }?.asString
            val msg = when {
                code == 404 -> "Route d'authentification Admin introuvable (HTTP 404). Redéployez DRABO73-SERVEUR-V4.0.1.zip sur Render."
                code in 200..299 && isOwner && isRoleAdmin && vipLifetime && !token.isNullOrBlank() ->
                    serverMsg ?: "Compte Propriétaire DRABO ARON / ARON73 authentifié : ADMIN_LIFETIME • VIP À VIE sans paiement."
                else -> serverMsg ?: "Réponse serveur (HTTP $code)"
            }

            if (code in 200..299 && isOwner && isRoleAdmin && vipLifetime && paymentBypassed && !requiresPayment && vipActiveUntilNull && !token.isNullOrBlank()) {
                OwnerVerifyResult(
                    ok = true,
                    ownerToken = token,
                    ownerEmail = email,
                    claimedNow = claimedNow,
                    role = "ADMIN",
                    vipPlan = if (vipPlan.isNotBlank()) vipPlan else "ADMIN_LIFETIME",
                    vipLifetime = true,
                    paymentBypassed = true,
                    requiresPayment = false,
                    vipActiveUntil = null,
                    message = msg
                )
            } else {
                OwnerVerifyResult(ok = false, message = msg)
            }
        } catch (e: Exception) {
            OwnerVerifyResult(
                ok = false,
                message = "Erreur réseau lors de l'authentification Propriétaire : ${e.message}"
            )
        }
    }

    suspend fun fetchOwnerCoupons(ownerToken: String): Pair<String, String?> = withContext(Dispatchers.IO) {
        try {
            val (code, body) = httpGetWithAuth("/api/vip/coupons", ownerToken)
            val json = parseJsonObjectSafe(body)
            if (code in 200..299 && json != null) {
                val couponsObj = json.safeObj("coupons")
                if (couponsObj == null) {
                    return@withContext Pair("", "Aucun coupon généré pour le moment.")
                }
                val sec = couponsObj.safeArr("securite") ?: JsonArray()
                val duo = couponsObj.safeArr("duo") ?: JsonArray()
                val trio = couponsObj.safeArr("trio") ?: JsonArray()
                val sb = StringBuilder()
                val maxAuto = (json.get("maxMatchesPerAutoCoupon")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 3).coerceIn(1, 3)
                val metaObj = json.safeObj("couponMeta")
                fun appendSection(title: String, arr: JsonArray, metaKey: String?) {
                    val capped = (0 until minOf(arr.size(), maxAuto)).map { arr.get(it) }
                    sb.append(title).append(" (").append(capped.size).append("/").append(maxAuto).append(" max)\n")
                    if (capped.isEmpty()) {
                        val refusal = metaKey?.let { metaObj?.safeObj(it)?.get("refusalReason")?.takeIf { r -> !r.isJsonNull }?.asString }
                        sb.append("  ").append(refusal ?: "Indisponible sur l'historique actuel (aucun pick faible forcé).").append("\n")
                    } else {
                        capped.forEach { el ->
                            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                            val matchName = o.get("matchName")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                            val pick = o.get("pick")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                            val prob = o.get("probabilityPct")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble
                            val conf = prob?.let { String.format(Locale.US, "%.1f", it) }
                                ?: (o.get("confidence")?.takeIf { !it.isJsonNull }?.asInt ?: 0).toString()
                            sb.append("  • ").append(matchName).append(" → ").append(pick).append(" (").append(conf).append("%)\n")
                        }
                    }
                }
                appendSection("🛡️ Coupon Sécurité", sec, "securite")
                appendSection("⚡ Coupon Duo", duo, "duo")
                appendSection("🔥 Coupon Trio", trio, "trio")
                val cornersArr = couponsObj.safeArr("corners") ?: JsonArray()
                val cornersVipObj = json.safeObj("cornersVip")
                if (cornersArr.size() > 0) {
                    appendSection("🚩 CORNERS VIP (6.5 → 11.5)", cornersArr, null)
                } else {
                    val cReason = cornersVipObj?.get("reason")?.takeIf { !it.isJsonNull }?.asString
                        ?: "DONNÉES INDISPONIBLES : aucune statistique réelle API-Football v3 disponible."
                    sb.append("🚩 CORNERS VIP (6.5 → 11.5)\n  ").append(cReason).append("\n")
                }
                val published = json.safeArr("publishedCoupons") ?: JsonArray()
                if (published.size() > 0) {
                    sb.append("\n📢 Coupons VIP publiés par ARON73 (").append(published.size()).append(")\n")
                    published.forEach { el ->
                        val c = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                        val cId = c.get("id")?.takeIf { !it.isJsonNull }?.asString ?: ""
                        val cTitle = c.get("title")?.takeIf { !it.isJsonNull }?.asString ?: "Coupon VIP"
                        val cCat = c.get("category")?.takeIf { !it.isJsonNull }?.asString ?: "VIP_GOLD"
                        val cDate = c.get("dateKey")?.takeIf { !it.isJsonNull }?.asString ?: ""
                        val cNote = c.get("note")?.takeIf { !it.isJsonNull }?.asString ?: ""
                        sb.append("• [").append(cCat).append("] ").append(cTitle)
                        if (cDate.isNotBlank()) sb.append(" (").append(cDate).append(")")
                        if (cId.isNotBlank()) sb.append(" #").append(cId)
                        sb.append("\n")
                        val cPicks = c.safeArr("picks") ?: JsonArray()
                        cPicks.forEach { pe ->
                            val po = pe.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                            val mn = po.get("matchName")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                            val pk = po.get("pick")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                            sb.append("   - ").append(mn).append(" → ").append(pk).append("\n")
                        }
                        if (cNote.isNotBlank()) sb.append("   Note : ").append(cNote).append("\n")
                    }
                }
                Pair(sb.toString().trim(), null)
            } else if (code == 404) {
                Pair("", "Route /api/vip/coupons non encore déployée sur Render (HTTP 404). Utilisez l'onglet Combinés (calcul Poisson réel local) ou redéployez server.ts.")
            } else {
                Pair("", json?.get("message")?.takeIf { !it.isJsonNull }?.asString ?: "Coupons indisponibles (HTTP $code)")
            }
        } catch (e: Exception) {
            Pair("", "Erreur réseau coupons : ${e.message}")
        }
    }

    suspend fun activateStandardVipCode(codeInput: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val cleanUpper = codeInput.trim().uppercase().replace(Regex("\\s+"), "")
        if (Constants.isReservedOwnerIdentity(codeInput) || Constants.isReservedOwnerIdentity(cleanUpper)) {
            return@withContext Pair(
                false,
                "Identifiant Propriétaire réservé : utilisez « Connexion Propriétaire Admin » avec votre code secret."
            )
        }
        try {
            val payload = JsonObject().apply {
                addProperty("code", cleanUpper)
                addProperty("vipCode", cleanUpper)
            }
            val endpoints = listOf("/api/vip/activate-code", "/api/vip/verify", "/api/vip/validate")
            var code = 0
            var body = ""
            for (ep in endpoints) {
                val resp = httpPostJson(ep, payload)
                code = resp.first
                body = resp.second
                if (code != 404) break
            }
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            val ok = code in 200..299 && (json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true || json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK")
            val msg = when {
                code == 404 -> "Service validation VIP (/api/vip/activate-code) absent sur le serveur Render actif (HTTP 404). Redéployez DRABO73-SERVEUR-V4.0.1.zip sur GitHub/Render."
                else -> json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Réponse serveur (HTTP $code)"
            }
            Pair(ok, msg)
        } catch (e: Exception) {
            Pair(false, "Erreur réseau lors de la validation du code : ${e.message}")
        }
    }

    suspend fun fetchAdminSubscriptions(ownerToken: String): Pair<List<JsonObject>, String?> = withContext(Dispatchers.IO) {
        try {
            val (code, body) = httpGetWithAuth("/api/vip/subscriptions", ownerToken)
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            if (code in 200..299 && (json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true || json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK")) {
                val arr = json.safeArr("subscriptions") ?: JsonArray()
                val items = arr.mapNotNull { el -> if (el.isJsonObject) el.asJsonObject else null }
                Pair(items, null)
            } else if (code == 404) {
                Pair(emptyList(), "Route /api/vip/subscriptions non encore déployée sur Render (HTTP 404). Redéployez DRABO73-SERVEUR-V4.0.1.zip.")
            } else {
                Pair(emptyList(), json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Accès admin refusé (HTTP $code)")
            }
        } catch (e: Exception) {
            Pair(emptyList(), "Erreur réseau : ${e.message}")
        }
    }

    suspend fun reviewAdminSubscription(
        ownerToken: String,
        id: String,
        action: String
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val payload = JsonObject().apply {
                addProperty("id", id)
                addProperty("action", action)
            }
            val (code, body) = httpPostJson("/api/vip/admin/approve", payload, ownerToken)
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            val ok = code in 200..299 && (json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true || json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK")
            val msg = json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Réponse serveur (HTTP $code)"
            Pair(ok, msg)
        } catch (e: Exception) {
            Pair(false, "Erreur réseau : ${e.message}")
        }
    }

    data class PaymentMethodInfo(
        val id: String,
        val label: String,
        val phone: String
    )

    data class PaymentMethodsResponse(
        val ok: Boolean,
        val receivingPhone: String = Constants.OFFICIAL_PAYMENT_PHONE_DISPLAY,
        val beneficiary: String = "DRABO ARON / DRABO73 VIP",
        val autoConfirm: Boolean = false,
        val methods: List<PaymentMethodInfo> = listOf(
            PaymentMethodInfo("ORANGE_MONEY", "Orange Money", Constants.OFFICIAL_PAYMENT_PHONE_DISPLAY),
            PaymentMethodInfo("WAVE", "Wave", Constants.OFFICIAL_PAYMENT_PHONE_DISPLAY)
        ),
        val errorMessage: String? = null
    )

    data class VipSubscriptionResult(
        val ok: Boolean,
        val message: String,
        val subscriptionId: String? = null,
        val paymentReference: String? = null,
        val status: String = "PENDING_VALIDATION",
        val priceFCFA: Int = 0,
        val paymentMethod: String? = null,
        val hasProofImage: Boolean = false,
        val createdAt: String? = null
    )

    suspend fun fetchPaymentMethods(): PaymentMethodsResponse = withContext(Dispatchers.IO) {
        try {
            val (code, body) = httpGet("/api/vip/payment-methods")
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            if (code in 200..299 && (json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true || json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK")) {
                val phone = json.get("receivingPhone")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                    ?: Constants.OFFICIAL_PAYMENT_PHONE_DISPLAY
                val benef = json.get("beneficiary")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                    ?: "DRABO ARON / DRABO73 VIP"
                val arr = json.safeArr("methods") ?: JsonArray()
                val parsedMethods = arr.mapNotNull { el ->
                    val o = el.safeAsObj() ?: return@mapNotNull null
                    val id = o.get("id")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: return@mapNotNull null
                    val label = o.get("label")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: id
                    val mPhone = o.get("phone")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: phone
                    PaymentMethodInfo(id, label, mPhone)
                }.ifEmpty {
                    listOf(
                        PaymentMethodInfo("ORANGE_MONEY", "Orange Money", phone),
                        PaymentMethodInfo("WAVE", "Wave", phone)
                    )
                }
                PaymentMethodsResponse(
                    ok = true,
                    receivingPhone = phone,
                    beneficiary = benef,
                    autoConfirm = false,
                    methods = parsedMethods
                )
            } else {
                val err = json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                    ?: "Impossible de charger les moyens de paiement (HTTP $code)."
                PaymentMethodsResponse(ok = false, errorMessage = err)
            }
        } catch (e: Exception) {
            PaymentMethodsResponse(ok = false, errorMessage = "Erreur réseau : ${e.message}")
        }
    }

    suspend fun submitVipSubscriptionDetailed(
        name: String,
        phone: String,
        plan: String,
        paymentMethod: String,
        transactionRef: String,
        paymentReference: String? = null,
        proofNote: String? = null,
        proofFileName: String? = null,
        proofImageData: String? = null
    ): VipSubscriptionResult = withContext(Dispatchers.IO) {
        if (
            Constants.isReservedOwnerIdentity(name) ||
            Constants.isReservedOwnerIdentity(phone) ||
            Constants.isReservedOwnerIdentity(transactionRef) ||
            Constants.isReservedOwnerIdentity(paymentReference) ||
            Constants.isReservedOwnerIdentity(proofNote)
        ) {
            return@withContext VipSubscriptionResult(
                ok = false,
                message = "Action refusée : les comptes publics ne peuvent pas utiliser l'identité protégée DRABO ARON / ARON73."
            )
        }
        try {
            val payload = JsonObject().apply {
                addProperty("name", name)
                addProperty("phone", phone)
                addProperty("plan", plan)
                addProperty("paymentMethod", paymentMethod)
                addProperty("transactionRef", transactionRef)
                if (!paymentReference.isNullOrBlank()) addProperty("paymentReference", paymentReference)
                if (!proofNote.isNullOrBlank()) addProperty("proofNote", proofNote)
                if (!proofFileName.isNullOrBlank() && !proofImageData.isNullOrBlank()) {
                    addProperty("proofFileName", proofFileName)
                }
                if (!proofImageData.isNullOrBlank()) {
                    addProperty("proofImageData", proofImageData)
                }
            }
            // Endpoint réel de création côté server.ts : POST /api/vip/subscribe (jamais auto-confirmé)
            val (code, body) = httpPostJson("/api/vip/subscribe", payload)
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            val msg = json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                ?: "Réponse serveur (HTTP $code)"
            val ok = code in 200..299 && (
                json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true ||
                    json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK"
                )
            val subObj = json.safeObj("subscription")
            val subId = subObj?.get("id")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
            val refOut = subObj?.get("paymentReference")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                ?: json.get("paymentReference")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                ?: paymentReference
            val stOut = subObj?.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                ?: "PENDING_VALIDATION"
            val priceOut = subObj?.get("priceFCFA")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
            val methodOut = subObj?.get("paymentMethod")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                ?: paymentMethod
            val hasImgOut = subObj?.get("hasProofImage")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean
                ?: !proofImageData.isNullOrBlank()
            val createdAtOut = subObj?.get("createdAt")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
            VipSubscriptionResult(
                ok = ok,
                message = msg,
                subscriptionId = subId,
                paymentReference = refOut,
                status = stOut,
                priceFCFA = priceOut,
                paymentMethod = methodOut,
                hasProofImage = hasImgOut,
                createdAt = createdAtOut
            )
        } catch (e: Exception) {
            VipSubscriptionResult(
                ok = false,
                message = "Erreur réseau lors de l'envoi : ${e.message}"
            )
        }
    }

    suspend fun submitVipSubscription(
        name: String,
        phone: String,
        plan: String,
        paymentMethod: String,
        transactionRef: String
    ): Pair<Boolean, String> {
        val res = submitVipSubscriptionDetailed(name, phone, plan, paymentMethod, transactionRef)
        return Pair(res.ok, res.message)
    }

    suspend fun submitPaymentProof(
        subscriptionId: String,
        paymentReference: String,
        phone: String,
        proofNote: String? = null,
        proofFileName: String? = null,
        proofImageData: String? = null
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (Constants.isReservedOwnerIdentity(proofNote)) {
            return@withContext Pair(false, "Action refusée : identité Propriétaire protégée.")
        }
        try {
            val payload = JsonObject().apply {
                addProperty("paymentReference", paymentReference)
                addProperty("phone", phone)
                if (!proofNote.isNullOrBlank()) addProperty("proofNote", proofNote)
                if (!proofFileName.isNullOrBlank() && !proofImageData.isNullOrBlank()) {
                    addProperty("proofFileName", proofFileName)
                }
                if (!proofImageData.isNullOrBlank()) {
                    addProperty("proofImageData", proofImageData)
                }
            }
            val (code, body) = httpPostJson("/api/vip/subscriptions/$subscriptionId/proof", payload)
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            val ok = code in 200..299 && (
                json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true ||
                    json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK"
                )
            val msg = json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                ?: "Réponse serveur (HTTP $code)"
            Pair(ok, msg)
        } catch (e: Exception) {
            Pair(false, "Erreur réseau lors de l'envoi de la preuve : ${e.message}")
        }
    }

    suspend fun deleteAdminSubscription(
        ownerToken: String,
        id: String
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val (code, body) = httpJsonRequest("DELETE", "/api/vip/admin/subscriptions/$id", null, ownerToken)
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            val ok = code in 200..299 && (json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true || json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK")
            val msg = json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Réponse serveur (HTTP $code)"
            Pair(ok, msg)
        } catch (e: Exception) {
            Pair(false, "Erreur réseau : ${e.message}")
        }
    }

    suspend fun fetchAdminVipUsers(ownerToken: String): Pair<List<JsonObject>, String?> = withContext(Dispatchers.IO) {
        try {
            val (code, body) = httpGetWithAuth("/api/vip/admin/users", ownerToken)
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            if (code in 200..299 && (json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true || json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK")) {
                val arr = json.safeArr("users") ?: JsonArray()
                val items = arr.mapNotNull { el -> if (el.isJsonObject) el.asJsonObject else null }
                Pair(items, null)
            } else if (code == 404) {
                Pair(emptyList(), "Route /api/vip/admin/users non encore déployée sur Render (HTTP 404). Redéployez DRABO73-SERVEUR-V4.0.1.zip.")
            } else {
                Pair(emptyList(), json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Accès admin refusé (HTTP $code)")
            }
        } catch (e: Exception) {
            Pair(emptyList(), "Erreur réseau : ${e.message}")
        }
    }

    suspend fun createAdminVipUser(
        ownerToken: String,
        name: String,
        phone: String,
        plan: String,
        customCode: String? = null
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val payload = JsonObject().apply {
                addProperty("name", name)
                addProperty("phone", phone)
                addProperty("plan", plan)
                if (!customCode.isNullOrBlank()) {
                    addProperty("code", customCode.trim().uppercase())
                }
            }
            val (code, body) = httpJsonRequest("POST", "/api/vip/admin/users", payload, ownerToken)
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            val ok = code in 200..299 && (json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true || json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK")
            val issuedCode = json.safeObj("user")?.get("code")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: json.safeObj("user")?.get("vipCode")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
            val baseMsg = json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Réponse serveur (HTTP $code)"
            val fullMsg = if (ok && !issuedCode.isNullOrBlank()) "$baseMsg (Code: $issuedCode)" else baseMsg
            Pair(ok, fullMsg)
        } catch (e: Exception) {
            Pair(false, "Erreur réseau : ${e.message}")
        }
    }

    suspend fun updateAdminVipUserStatus(
        ownerToken: String,
        id: String,
        status: String? = null,
        extendDays: Int? = null
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val payload = JsonObject().apply {
                if (!status.isNullOrBlank()) addProperty("status", status)
                if (extendDays != null && extendDays > 0) addProperty("extendDays", extendDays)
            }
            val (code, body) = httpJsonRequest("PATCH", "/api/vip/admin/users/$id", payload, ownerToken)
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            val ok = code in 200..299 && (json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true || json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK")
            val msg = json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Réponse serveur (HTTP $code)"
            Pair(ok, msg)
        } catch (e: Exception) {
            Pair(false, "Erreur réseau : ${e.message}")
        }
    }

    suspend fun deleteAdminVipUser(ownerToken: String, id: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val (code, body) = httpJsonRequest("DELETE", "/api/vip/admin/users/$id", null, ownerToken)
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            val ok = code in 200..299 && (json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true || json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK")
            val msg = json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Réponse serveur (HTTP $code)"
            Pair(ok, msg)
        } catch (e: Exception) {
            Pair(false, "Erreur réseau : ${e.message}")
        }
    }

    suspend fun fetchPublishedCoupons(ownerToken: String? = null, vipCode: String? = null): Pair<List<JsonObject>, String?> = withContext(Dispatchers.IO) {
        try {
            val (code, body) = if (!ownerToken.isNullOrBlank()) {
                httpGetWithAuth("/api/vip/coupons", ownerToken)
            } else {
                httpGetWithAuth("/api/vip/coupons", null, vipCode)
            }
            val json = parseJsonObjectSafe(body)
            if (code in 200..299 && json != null) {
                val arr = json.safeArr("publishedCoupons") ?: JsonArray()
                val items = arr.mapNotNull { el -> if (el.isJsonObject) el.asJsonObject else null }
                Pair(items, null)
            } else {
                val msg = json?.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                    ?: "Coupons indisponibles (HTTP $code)"
                Pair(emptyList(), msg)
            }
        } catch (e: Exception) {
            Pair(emptyList(), "Erreur réseau : ${e.message}")
        }
    }

    suspend fun publishAdminCoupon(
        ownerToken: String,
        title: String,
        category: String,
        note: String,
        picks: List<Pair<String, String>>,
        totalOdds: String = ""
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val picksArr = JsonArray()
            picks.forEach { (matchName, pick) ->
                if (matchName.isNotBlank() && pick.isNotBlank()) {
                    picksArr.add(JsonObject().apply {
                        addProperty("matchName", matchName.trim())
                        addProperty("pick", pick.trim())
                    })
                }
            }
            val payload = JsonObject().apply {
                addProperty("title", title.trim())
                addProperty("category", category.trim().uppercase())
                if (note.isNotBlank()) addProperty("note", note.trim())
                if (totalOdds.isNotBlank()) addProperty("totalOdds", totalOdds.trim())
                add("picks", picksArr)
            }
            val (code, body) = httpJsonRequest("POST", "/api/vip/coupons", payload, ownerToken)
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            val ok = code in 200..299 && (json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true || json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK")
            val msg = json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Réponse serveur (HTTP $code)"
            Pair(ok, msg)
        } catch (e: Exception) {
            Pair(false, "Erreur réseau : ${e.message}")
        }
    }

    suspend fun deleteAdminCoupon(
        ownerToken: String,
        couponId: String
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val (code, body) = httpJsonRequest("DELETE", "/api/vip/coupons/$couponId", null, ownerToken)
            val json = parseJsonObjectSafe(body) ?: JsonObject()
            val ok = code in 200..299 && (json.get("success")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true || json.get("status")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString == "OK")
            val msg = json.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: "Réponse serveur (HTTP $code)"
            Pair(ok, msg)
        } catch (e: Exception) {
            Pair(false, "Erreur réseau : ${e.message}")
        }
    }

    data class StandingsResponse(
        val competitionCode: String,
        val competitionName: String,
        val seasonRange: String,
        val currentMatchday: Int?,
        val rows: List<JsonObject>,
        val errorMessage: String? = null
    )

    suspend fun fetchCompetitionStandingsDetailed(competitionCode: String): StandingsResponse = withContext(Dispatchers.IO) {
        val cleanCode = competitionCode.trim().uppercase().ifBlank { "PL" }
        try {
            val (code, body) = httpGet("/api/standings?competition=$cleanCode")
            val json = parseJsonObjectSafe(body)
            if (code in 200..299 && json != null && json.get("status")?.takeIf { !it.isJsonNull }?.asString == "OK") {
                val arr = json.safeArr("table") ?: JsonArray()
                val rows = arr.mapNotNull { el -> if (el.isJsonObject) el.asJsonObject else null }
                val compObj = json.safeObj("competition")
                val compName = compObj?.get("name")?.takeIf { !it.isJsonNull }?.asString ?: cleanCode
                val compCodeOut = compObj?.get("code")?.takeIf { !it.isJsonNull }?.asString ?: cleanCode
                val seasonObj = json.safeObj("season")
                val startD = seasonObj?.get("startDate")?.takeIf { !it.isJsonNull }?.asString ?: ""
                val endD = seasonObj?.get("endDate")?.takeIf { !it.isJsonNull }?.asString ?: ""
                val seasonRange = if (startD.isNotBlank() && endD.isNotBlank()) "$startD → $endD" else "Saison en cours"
                val md = seasonObj?.get("currentMatchday")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt
                val notice = if (rows.isEmpty()) "Aucune donnée de classement officielle retournée pour $compName." else null
                val out = StandingsResponse(compCodeOut, compName, seasonRange, md, rows, notice)
                if (rows.isNotEmpty()) {
                    archiveStore.saveStandings(out)
                }
                out
            } else if (code == 404) {
                StandingsResponse(cleanCode, cleanCode, "N/D", null, emptyList(), "Route /api/standings non encore déployée sur Render (HTTP 404).")
            } else {
                val msg = json?.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                    ?: "Classement officiel indisponible (HTTP $code)."
                StandingsResponse(cleanCode, cleanCode, "N/D", null, emptyList(), msg)
            }
        } catch (e: Exception) {
            archiveStore.loadStandings(cleanCode)
                ?: StandingsResponse(cleanCode, cleanCode, "N/D", null, emptyList(), "Erreur réseau classement : ${e.message}")
        }
    }

    suspend fun fetchCompetitionStandings(competitionCode: String): Pair<List<JsonObject>, String?> {
        val r = fetchCompetitionStandingsDetailed(competitionCode)
        return Pair(r.rows, r.errorMessage)
    }

    data class OfficialTeamCandidate(
        val id: Int,
        val name: String,
        val shortName: String,
        val tla: String,
        val crest: String?
    )

    data class CustomMatchAnalysisResponse(
        val status: String,
        val success: Boolean,
        val message: String? = null,
        val errorCode: String? = null,
        val retryAfterSeconds: Int = 0,
        val homeTeam: OfficialTeamCandidate? = null,
        val awayTeam: OfficialTeamCandidate? = null,
        val homeCandidates: List<OfficialTeamCandidate> = emptyList(),
        val awayCandidates: List<OfficialTeamCandidate> = emptyList(),
        val insufficientData: Boolean = false,
        val complete5Matches: Boolean = false,
        val reliabilityWarning: String? = null,
        val probHome: String = "—",
        val probDraw: String = "—",
        val probAway: String = "—",
        val dc1X: String = "—",
        val dcX2: String = "—",
        val dc12: String = "—",
        val over15: String = "—",
        val over25: String = "—",
        val bttsYes: String = "—",
        val bttsNo: String = "—",
        val exactScores: List<Pair<String, String>> = emptyList(),
        val homeAvgFor: String = "—",
        val homeAvgAgainst: String = "—",
        val homeFormText: String = "—",
        val awayAvgFor: String = "—",
        val awayAvgAgainst: String = "—",
        val awayFormText: String = "—",
        val cornersAvailable: Boolean = false,
        val cornersStatusLabel: String = "DONNÉES INDISPONIBLES",
        val cornersReliability: String = "Indisponible",
        val cornersSummaryText: String = "",
        val expectedTotalGoals: String = "—",
        val halfTimeStatus: String = "Données insuffisantes",
        val halfTimeSummary: String = "",
        val cornersNote: String = "",
        val disclaimer: String = "Estimations statistiques (modèle de Poisson), jamais des garanties. LA CONFIANCE RESTE."
    )

    private fun parseTeamCandidate(obj: JsonObject?): OfficialTeamCandidate? {
        if (obj == null) return null
        val id = obj.get("id")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: return null
        val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString ?: return null
        val shortName = obj.get("shortName")?.takeIf { !it.isJsonNull }?.asString ?: name
        val tla = obj.get("tla")?.takeIf { !it.isJsonNull }?.asString ?: ""
        val crest = obj.get("crest")?.takeIf { !it.isJsonNull }?.asString
        return OfficialTeamCandidate(id, name, shortName, tla, crest)
    }

    suspend fun searchTeams(query: String): Pair<List<OfficialTeamCandidate>, String?> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext Pair(emptyList(), "Saisissez au moins 2 caractères.")
        try {
            val encoded = java.net.URLEncoder.encode(clean, "UTF-8")
            val (code, body) = httpGet("/api/teams/search?q=$encoded")
            val json = parseJsonObjectSafe(body)
            if (code == 429) {
                val wait = registerRateLimitCooldown(extractRetryAfterSeconds(null, body))
                return@withContext Pair(emptyList(), "Limite HTTP 429 atteinte. Patientez ${wait}s.")
            }
            if (code !in 200..299 || json == null) {
                val msg = json?.get("message")?.takeIf { !it.isJsonNull }?.asString ?: "Erreur serveur (HTTP $code)."
                return@withContext Pair(emptyList(), msg)
            }
            val arr = json.safeArr("teams") ?: JsonArray()
            val list = arr.mapNotNull { el -> if (el.isJsonObject) parseTeamCandidate(el.asJsonObject) else null }
            val notice = if (list.isEmpty()) json.get("message")?.takeIf { !it.isJsonNull }?.asString else null
            Pair(list, notice)
        } catch (e: Exception) {
            Pair(emptyList(), "Erreur réseau : ${e.message}")
        }
    }

    suspend fun analyzeCustomMatchup(
        homeQuery: String,
        awayQuery: String,
        homeId: Int? = null,
        awayId: Int? = null
    ): CustomMatchAnalysisResponse = withContext(Dispatchers.IO) {
        val rem = getRemainingCooldownSeconds()
        if (rem > 0) {
            return@withContext CustomMatchAnalysisResponse(
                status = "ERROR",
                success = false,
                errorCode = "RATE_LIMIT_EXCEEDED",
                retryAfterSeconds = rem,
                message = "Limite HTTP 429 active. Patientez ${rem}s avant de relancer."
            )
        }
        try {
            val payload = JsonObject().apply {
                addProperty("home", homeQuery.trim())
                addProperty("away", awayQuery.trim())
                if (homeId != null && homeId > 0) addProperty("homeId", homeId)
                if (awayId != null && awayId > 0) addProperty("awayId", awayId)
            }
            val (code, body) = httpJsonRequest("POST", "/api/analyses/custom", payload, null)
            val json = parseJsonObjectSafe(body)
            if (code == 429 || json?.get("error")?.takeIf { !it.isJsonNull }?.asString == "RATE_LIMIT_EXCEEDED") {
                val wait = registerRateLimitCooldown(extractRetryAfterSeconds(null, body))
                return@withContext CustomMatchAnalysisResponse(
                    status = "ERROR",
                    success = false,
                    errorCode = "RATE_LIMIT_EXCEEDED",
                    retryAfterSeconds = wait,
                    message = json?.get("message")?.takeIf { !it.isJsonNull }?.asString
                        ?: "Limite HTTP 429 atteinte sur football-data.org V4. Patientez ${wait}s."
                )
            }
            if (code == 404 && json?.get("error") == null) {
                return@withContext CustomMatchAnalysisResponse(
                    status = "ERROR",
                    success = false,
                    errorCode = "ENDPOINT_NOT_DEPLOYED",
                    message = "Route /api/analyses/custom non encore déployée sur Render. Synchronisez le serveur puis réessayez."
                )
            }
            if (json == null) {
                return@withContext CustomMatchAnalysisResponse(
                    status = "ERROR",
                    success = false,
                    errorCode = "HTTP_$code",
                    message = "Réponse inattendue du serveur (HTTP $code)."
                )
            }
            val statusStr = json.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "ERROR"
            if (statusStr == "AMBIGUOUS") {
                val hArr = json.safeArr("homeCandidates") ?: JsonArray()
                val aArr = json.safeArr("awayCandidates") ?: JsonArray()
                return@withContext CustomMatchAnalysisResponse(
                    status = "AMBIGUOUS",
                    success = false,
                    errorCode = "AMBIGUOUS_TEAM",
                    message = json.get("message")?.takeIf { !it.isJsonNull }?.asString ?: "Sélectionnez les équipes exactes.",
                    homeCandidates = hArr.mapNotNull { if (it.isJsonObject) parseTeamCandidate(it.asJsonObject) else null },
                    awayCandidates = aArr.mapNotNull { if (it.isJsonObject) parseTeamCandidate(it.asJsonObject) else null }
                )
            }
            if (code !in 200..299 || statusStr == "ERROR" || json.get("success")?.takeIf { !it.isJsonNull }?.asBoolean != true) {
                return@withContext CustomMatchAnalysisResponse(
                    status = "ERROR",
                    success = false,
                    errorCode = json.get("error")?.takeIf { !it.isJsonNull }?.asString ?: "HTTP_$code",
                    message = json.get("message")?.takeIf { !it.isJsonNull }?.asString ?: "Équipe introuvable ou erreur API (HTTP $code)."
                )
            }
            val hTeam = parseTeamCandidate(json.safeObj("homeTeam"))
            val aTeam = parseTeamCandidate(json.safeObj("awayTeam"))
            val an = json.safeObj("analysis")
            val rel = json.safeObj("reliability")
            val probs = an?.safeObj("probabilities")
            val dc = an?.safeObj("doubleChance")
            val goals = an?.safeObj("goalsEstimation")
            val hf = an?.safeObj("homeForm")
            val af = an?.safeObj("awayForm")
            val scoresArr = an?.safeArr("exactScoresTop10")?.takeIf { it.size() > 0 } ?: an?.safeArr("exactScoresTop5")?.takeIf { it.size() > 0 } ?: an?.safeArr("exactScoresEstimated") ?: JsonArray()
            val scoresList = scoresArr.take(10).mapNotNull { el ->
                val o = el.safeAsObj()
                if (o == null) null else {
                    val sc = o.get("score")?.takeIf { !it.isJsonNull }?.asString ?: ""
                    val pr = o.get("probability")?.takeIf { !it.isJsonNull }?.asString ?: ""
                    if (sc.isNotBlank()) Pair(sc, pr) else null
                }
            }
            CustomMatchAnalysisResponse(
                status = "OK",
                success = true,
                homeTeam = hTeam,
                awayTeam = aTeam,
                insufficientData = an?.get("insufficientData")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                complete5Matches = rel?.get("complete5Matches")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                reliabilityWarning = rel?.get("warning")?.takeIf { !it.isJsonNull }?.asString,
                probHome = probs?.get("homeWin")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                probDraw = probs?.get("draw")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                probAway = probs?.get("awayWin")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                dc1X = dc?.safeObj("choice1X")?.get("estimatedProbability")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                dcX2 = dc?.safeObj("choiceX2")?.get("estimatedProbability")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                dc12 = dc?.safeObj("choice12")?.get("estimatedProbability")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                over15 = goals?.get("over1_5")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                over25 = goals?.get("over2_5")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                bttsYes = goals?.get("bttsYes")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                bttsNo = goals?.get("bttsNo")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                exactScores = scoresList,
                homeAvgFor = hf?.get("avgGoalsFor")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                homeAvgAgainst = hf?.get("avgGoalsAgainst")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                homeFormText = hf?.get("formString")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                awayAvgFor = af?.get("avgGoalsFor")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                awayAvgAgainst = af?.get("avgGoalsAgainst")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                awayFormText = af?.get("formString")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                cornersAvailable = an?.safeObj("cornersData")?.get("available")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true,
                cornersStatusLabel = an?.safeObj("cornersData")?.get("statusLabel")?.takeIf { !it.isJsonNull }?.asString ?: "DONNÉES INDISPONIBLES",
                cornersReliability = an?.safeObj("cornersData")?.get("reliability")?.takeIf { !it.isJsonNull }?.asString ?: "Indisponible",
                expectedTotalGoals = goals?.get("expectedTotalGoals")?.takeIf { !it.isJsonNull }?.asString ?: "—",
                halfTimeStatus = an?.safeObj("halfTimePrediction")?.get("prediction")?.takeIf { !it.isJsonNull }?.asString ?: "Données insuffisantes",
                halfTimeSummary = run {
                    val ht = an?.safeObj("halfTimePrediction")
                    val htProbs = ht?.safeObj("probabilities")
                    if (ht != null && ht.get("available")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true && htProbs != null) {
                        val h1 = htProbs.get("home")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                        val hn = htProbs.get("draw")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                        val h2 = htProbs.get("away")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                        val o05 = htProbs.get("over0_5")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                        "1=$h1 | N=$hn | 2=$h2 | +0.5=$o05"
                    } else ""
                },
                cornersNote = an?.safeObj("cornersData")?.get("note")?.takeIf { !it.isJsonNull }?.asString ?: "",
                cornersSummaryText = run {
                    val cd = an?.safeObj("cornersData")
                    if (cd != null && cd.get("available")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true) {
                        buildString {
                            val exp = cd.safeObj("expectedCorners")
                            if (exp != null) {
                                val hC = exp.get("home")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                                val aC = exp.get("away")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                                val tC = exp.get("total")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                                appendLine("Corners attendus : Dom $hC | Ext $aC | Total $tC")
                            }
                            val linesArr = cd.safeArr("overUnderLines")
                            if (linesArr != null && linesArr.size() > 0) {
                                linesArr.forEach { le ->
                                    val lo = le.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                                    val lv = lo.get("line")?.takeIf { !it.isJsonNull }?.asString ?: return@forEach
                                    val ov = lo.get("overPct")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                                    val un = lo.get("underPct")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                                    appendLine("  • +$lv : $ov% | -$lv : $un%")
                                }
                            }
                            val mc = cd.safeObj("mostCorners")
                            if (mc != null) {
                                val p1 = mc.get("homeWinPct")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                                val px = mc.get("drawPct")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                                val p2 = mc.get("awayWinPct")?.takeIf { !it.isJsonNull }?.asString ?: "—"
                                appendLine("  • Plus de corners : 1=$p1% | X=$px% | 2=$p2%")
                            }
                            val fhc = cd.safeObj("firstHalfCorners")
                            val fhcLbl = fhc?.get("statusLabel")?.takeIf { !it.isJsonNull }?.asString ?: "Données insuffisantes"
                            append("  • Corners 1ère MT : $fhcLbl")
                        }.trim()
                    } else ""
                },
                disclaimer = json.get("disclaimer")?.takeIf { !it.isJsonNull }?.asString
                    ?: "Estimations statistiques (modèle de Poisson), jamais des garanties. LA CONFIANCE RESTE."
            )
        } catch (e: Exception) {
            CustomMatchAnalysisResponse(
                status = "ERROR",
                success = false,
                errorCode = "NETWORK_ERROR",
                message = "Erreur réseau : ${e.message}"
            )
        }
    }
}
