package com.drabo73.vip.pronos.data.repository

import com.drabo73.vip.pronos.Drabo73Application
import com.drabo73.vip.pronos.data.model.ExactScoreApiResult
import com.drabo73.vip.pronos.data.model.ExactScoreBoard
import com.drabo73.vip.pronos.data.model.ExactScoreCandidate
import com.drabo73.vip.pronos.data.model.ExactScoreComparisonMetrics
import com.drabo73.vip.pronos.data.model.ExactScoreComparisonsPayload
import com.drabo73.vip.pronos.data.model.ExactScoreDetail
import com.drabo73.vip.pronos.data.model.ExactScoreEvaluation
import com.drabo73.vip.pronos.data.model.ExactScoreMatchItem
import com.drabo73.vip.pronos.data.model.ExactScorePair
import com.drabo73.vip.pronos.data.model.ExactScoreProbs1N2
import com.drabo73.vip.pronos.data.model.ExactScoreTrackedRecord
import com.drabo73.vip.pronos.util.Constants
import com.drabo73.vip.pronos.util.SafeJson
import com.drabo73.vip.pronos.util.safeArr
import com.drabo73.vip.pronos.util.safeAsObj
import com.drabo73.vip.pronos.util.safeBool
import com.drabo73.vip.pronos.util.safeDouble
import com.drabo73.vip.pronos.util.safeInt
import com.drabo73.vip.pronos.util.safeObj
import com.drabo73.vip.pronos.util.safeStr
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLException

class ExactScoresRepository {

    private data class HttpReply(val code: Int, val body: String, val retryAfterSeconds: Int = 0)

    private val liveStatuses = setOf("IN_PLAY", "PAUSED", "LIVE", "EXTRA_TIME", "PENALTY_SHOOTOUT")
    private val finishedStatuses = setOf("FINISHED", "AWARDED")

    private fun baseUrl(): String {
        val raw = try {
            Drabo73Application.instance.preferencesManager.serverBaseUrl
        } catch (_: Exception) {
            Constants.RENDER_SERVER_URL
        }
        return raw.trim().trimEnd('/').ifBlank { Constants.RENDER_SERVER_URL }
    }

    private fun getRequest(urlStr: String): HttpReply {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Encoding", "gzip")
            setRequestProperty("User-Agent", "DRABO73-VIP-Android/${Constants.APP_VERSION_NAME}")
        }
        return try {
            val code = conn.responseCode
            val retryAfter = conn.getHeaderField("Retry-After")?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val streamRaw = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = if (streamRaw == null) "" else {
                val isGzip = conn.contentEncoding?.contains("gzip", ignoreCase = true) == true
                val stream = if (isGzip) GZIPInputStream(streamRaw) else streamRaw
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            }
            HttpReply(code, body, retryAfter)
        } finally {
            conn.disconnect()
        }
    }

    private fun formatError(e: Exception): String = when (e) {
        is UnknownHostException -> "Serveur Render inaccessible (vérifiez Internet)."
        is SSLException -> "Erreur SSL/TLS lors de la connexion sécurisée à Render."
        is SocketTimeoutException -> "Délai dépassé : le serveur Render répond lentement (réessayez)."
        else -> "Erreur réseau : ${e.message ?: "connexion interrompue"}"
    }

    suspend fun fetchBoard(forceRefresh: Boolean = false): ExactScoreApiResult<ExactScoreBoard> =
        withContext(Dispatchers.IO) {
            try {
                val refreshQ = if (forceRefresh) "&refresh=1" else ""
                val reply = getRequest("${baseUrl()}/api/exact-scores/board?days=7$refreshQ")
                if (reply.code == 404) {
                    return@withContext fetchBoardFallback(forceRefresh)
                }
                if (reply.code == 429) {
                    val wait = if (reply.retryAfterSeconds > 0) reply.retryAfterSeconds else 20
                    return@withContext ExactScoreApiResult(false, errorMessage = "Quota Render atteint. Réessayez dans ${wait}s.")
                }
                val json = SafeJson.parseObject(reply.body)
                    ?: return@withContext ExactScoreApiResult(false, errorMessage = "Réponse invalide (HTTP ${reply.code}).")
                if (reply.code !in 200..299 || json.safeBool("success") == false) {
                    return@withContext ExactScoreApiResult(false, errorMessage = json.safeStr("message") ?: "Scores exacts indisponibles (HTTP ${reply.code}).")
                }
                val warnings = mutableListOf<String>()
                json.safeArr("warnings")?.forEach { el ->
                    el.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }?.let { warnings.add(it) }
                }
                val board = ExactScoreBoard(
                    liveMatches = parseMatchList(json.safeArr("liveMatches")),
                    todayMatches = parseMatchList(json.safeArr("todayMatches")),
                    recentFinished = parseMatchList(json.safeArr("recentFinished")),
                    metrics = parseMetrics(json.safeObj("comparisonMetrics")),
                    warnings = warnings,
                    usedFallback = false
                )
                ExactScoreApiResult(true, data = board)
            } catch (e: Exception) {
                ExactScoreApiResult(false, errorMessage = formatError(e))
            }
        }

    private fun fetchBoardFallback(forceRefresh: Boolean): ExactScoreApiResult<ExactScoreBoard> {
        return try {
            val rf = if (forceRefresh) "?refresh=1" else ""
            val tReply = getRequest("${baseUrl()}/api/matches/today$rf")
            val hReply = getRequest("${baseUrl()}/api/matches/history?days=7${if (forceRefresh) "&refresh=1" else ""}")
            val tArr = SafeJson.parseObject(tReply.body)?.safeArr("matches")
            val hArr = SafeJson.parseObject(hReply.body)?.safeArr("matches")
            val tList = parseFallbackMatchList(tArr)
            val hList = parseFallbackMatchList(hArr)
            val board = ExactScoreBoard(
                liveMatches = tList.filter { it.isLive },
                todayMatches = tList.filter { !it.isLive && !it.isFinished },
                recentFinished = hList.filter { it.isFinished },
                metrics = null,
                warnings = listOf("Mode compatibilité actif : suivi automatique de précision indisponible tant que le backend V4.0.7 complet n'est pas déployé sur Render."),
                usedFallback = true
            )
            ExactScoreApiResult(true, data = board)
        } catch (e: Exception) {
            ExactScoreApiResult(false, errorMessage = formatError(e))
        }
    }

    suspend fun fetchComparisons(): ExactScoreApiResult<ExactScoreComparisonsPayload> =
        withContext(Dispatchers.IO) {
            try {
                val reply = getRequest("${baseUrl()}/api/exact-scores/comparisons")
                if (reply.code == 404) {
                    return@withContext ExactScoreApiResult(true, data = ExactScoreComparisonsPayload(emptyList(), null))
                }
                val json = SafeJson.parseObject(reply.body)
                    ?: return@withContext ExactScoreApiResult(false, errorMessage = "Réponse comparaison invalide.")
                if (reply.code !in 200..299 || json.safeBool("success") == false) {
                    return@withContext ExactScoreApiResult(false, errorMessage = json.safeStr("message") ?: "Comparaisons indisponibles.")
                }
                val records = json.safeArr("records")?.mapNotNull { el ->
                    val o = el.safeAsObj() ?: return@mapNotNull null
                    val pred = o.safeObj("prediction")
                    val off = o.safeObj("officialResult")
                    val ftPair = parseScorePair(off?.safeObj("fullTime"))
                    val htPair = parseScorePair(off?.safeObj("halfTime"))
                    ExactScoreTrackedRecord(
                        matchId = o.safeStr("matchId") ?: return@mapNotNull null,
                        matchName = o.safeStr("matchName") ?: "Match",
                        competitionName = o.safeStr("competitionName"),
                        predictedTop1Score = pred?.safeStr("mostLikelyScore"),
                        predictedTop1Pct = pred?.safeDouble("mostLikelyScorePct"),
                        officialFullTimeLabel = ftPair.label(),
                        officialHalfTimeLabel = htPair.label(),
                        evaluation = parseEvaluation(o.safeObj("evaluation"))
                    )
                } ?: emptyList()
                ExactScoreApiResult(true, data = ExactScoreComparisonsPayload(records, parseMetrics(json.safeObj("comparisonMetrics"))))
            } catch (e: Exception) {
                ExactScoreApiResult(false, errorMessage = formatError(e))
            }
        }

    suspend fun fetchMatchDetail(matchId: String, forceRefresh: Boolean = false): ExactScoreApiResult<ExactScoreDetail> =
        withContext(Dispatchers.IO) {
            val cleanId = matchId.replace("real_", "").trim()
            if (cleanId.isBlank() || !cleanId.all { it.isDigit() }) {
                return@withContext ExactScoreApiResult(false, errorMessage = "Identifiant match invalide.")
            }
            try {
                val rf = if (forceRefresh) "?refresh=1" else ""
                val reply = getRequest("${baseUrl()}/api/exact-scores/match/$cleanId$rf")
                if (reply.code == 404) {
                    return@withContext fetchMatchDetailFallback(cleanId)
                }
                if (reply.code == 429) {
                    val wait = if (reply.retryAfterSeconds > 0) reply.retryAfterSeconds else 20
                    return@withContext ExactScoreApiResult(false, errorMessage = "Quota Render atteint. Réessayez dans ${wait}s.")
                }
                val json = SafeJson.parseObject(reply.body)
                    ?: return@withContext ExactScoreApiResult(false, errorMessage = "Réponse détail invalide (HTTP ${reply.code}).")
                if (reply.code !in 200..299 || json.safeBool("success") == false) {
                    return@withContext ExactScoreApiResult(false, errorMessage = json.safeStr("message") ?: "Détail score exact indisponible.")
                }
                val off = json.safeObj("official")
                val pred = json.safeObj("prediction")
                val p1n2 = pred?.safeObj("probabilities1N2")?.let {
                    val h = it.safeDouble("homeWinPct")
                    val d = it.safeDouble("drawPct")
                    val a = it.safeDouble("awayWinPct")
                    if (h != null && d != null && a != null) ExactScoreProbs1N2(h, d, a) else null
                }
                val btts = pred?.safeObj("btts")
                val detail = ExactScoreDetail(
                    matchId = cleanId,
                    matchName = json.safeStr("matchName") ?: "Match #$cleanId",
                    competitionName = json.safeStr("competitionName"),
                    status = off?.safeStr("status") ?: "UNKNOWN",
                    isLive = off?.safeBool("isLive") == true,
                    isFinished = off?.safeBool("isFinished") == true,
                    fullTime = parseScorePair(off?.safeObj("fullTime")),
                    halfTime = parseScorePair(off?.safeObj("halfTime")),
                    predictionAvailable = pred?.safeBool("available") == true,
                    method = pred?.safeStr("method") ?: "Moteur unifié Dixon-Coles",
                    lambdaHome = pred?.safeDouble("lambdaHome"),
                    lambdaAway = pred?.safeDouble("lambdaAway"),
                    expectedTotalGoals = pred?.safeDouble("expectedTotalGoals"),
                    topScores = parseCandidates(pred?.safeArr("topScores")),
                    probabilities1N2 = p1n2,
                    bttsYesPct = btts?.safeDouble("yesPct"),
                    bttsNoPct = btts?.safeDouble("noPct"),
                    halfTimeAvailable = pred?.safeBool("halfTimeAvailable") == true,
                    halfTimeTopScores = parseCandidates(pred?.safeArr("halfTimeTopScores")),
                    halfTimeNote = pred?.safeStr("halfTimeNote") ?: "INDISPONIBLE",
                    evaluation = parseEvaluation(json.safeObj("evaluation")),
                    disclaimer = json.safeStr("disclaimer") ?: "Estimations statistiques, jamais des garanties. LA CONFIANCE RESTE."
                )
                ExactScoreApiResult(true, data = detail)
            } catch (e: Exception) {
                ExactScoreApiResult(false, errorMessage = formatError(e))
            }
        }

    private fun fetchMatchDetailFallback(cleanId: String): ExactScoreApiResult<ExactScoreDetail> {
        return try {
            val reply = getRequest("${baseUrl()}/api/analyses/$cleanId")
            val json = SafeJson.parseObject(reply.body)
                ?: return ExactScoreApiResult(false, errorMessage = "Analyse fallback invalide.")
            val an = json.safeObj("analysis")
                ?: return ExactScoreApiResult(false, errorMessage = json.safeStr("message") ?: "Analyse indisponible.")
            val topArr = an.safeArr("exactScoresTop10")?.takeIf { it.size() > 0 } ?: an.safeArr("exactScoresTop5")
            val topScores = parseCandidates(topArr)
            val htObj = an.safeObj("halfTimePrediction")
            val htScores = if (htObj?.safeBool("available") == true) parseCandidates(htObj.safeArr("exactScores")) else emptyList()
            val detail = ExactScoreDetail(
                matchId = cleanId,
                matchName = an.safeStr("matchName") ?: "Match #$cleanId",
                competitionName = an.safeStr("competition"),
                status = "UNKNOWN",
                isLive = false,
                isFinished = false,
                fullTime = ExactScorePair(null, null),
                halfTime = ExactScorePair(null, null),
                predictionAvailable = topScores.isNotEmpty() && an.safeBool("insufficientData") != true,
                method = an.safeStr("modelVersion") ?: "Dixon-Coles V4",
                lambdaHome = an.safeObj("expectedGoals")?.safeDouble("home"),
                lambdaAway = an.safeObj("expectedGoals")?.safeDouble("away"),
                expectedTotalGoals = an.safeObj("goalsEstimation")?.safeDouble("expectedTotalGoals"),
                topScores = topScores,
                probabilities1N2 = null,
                bttsYesPct = null,
                bttsNoPct = null,
                halfTimeAvailable = htScores.isNotEmpty(),
                halfTimeTopScores = htScores,
                halfTimeNote = htObj?.safeStr("sourceNote") ?: "INDISPONIBLE",
                evaluation = null,
                disclaimer = json.safeStr("disclaimer") ?: "Estimations statistiques, jamais des garanties. LA CONFIANCE RESTE."
            )
            ExactScoreApiResult(true, data = detail)
        } catch (e: Exception) {
            ExactScoreApiResult(false, errorMessage = formatError(e))
        }
    }

    private fun parseScorePair(obj: JsonObject?): ExactScorePair {
        if (obj == null) return ExactScorePair(null, null)
        return ExactScorePair(obj.safeInt("home"), obj.safeInt("away"))
    }

    private fun parseMatchList(arr: JsonArray?): List<ExactScoreMatchItem> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val o = el.safeAsObj() ?: return@mapNotNull null
            val sc = o.safeObj("score")
            val tracked = o.safeObj("trackedPrediction")
            ExactScoreMatchItem(
                matchId = o.safeStr("matchId") ?: return@mapNotNull null,
                utcDate = o.safeStr("utcDate"),
                status = o.safeStr("status") ?: "UNKNOWN",
                isLive = o.safeBool("isLive") == true,
                isFinished = o.safeBool("isFinished") == true,
                competitionName = o.safeStr("competitionName"),
                homeTeamName = o.safeObj("homeTeam")?.safeStr("name") ?: "INDISPONIBLE",
                homeCrestUrl = o.safeObj("homeTeam")?.safeStr("crest"),
                awayTeamName = o.safeObj("awayTeam")?.safeStr("name") ?: "INDISPONIBLE",
                awayCrestUrl = o.safeObj("awayTeam")?.safeStr("crest"),
                fullTime = parseScorePair(sc?.safeObj("fullTime")),
                halfTime = parseScorePair(sc?.safeObj("halfTime")),
                predictedTop1Score = tracked?.safeStr("mostLikelyScore"),
                predictedTop1Pct = tracked?.safeDouble("mostLikelyScorePct"),
                evaluation = parseEvaluation(tracked?.safeObj("evaluation"))
            )
        }
    }

    private fun parseFallbackMatchList(arr: JsonArray?): List<ExactScoreMatchItem> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val o = el.safeAsObj() ?: return@mapNotNull null
            val id = o.safeStr("id") ?: return@mapNotNull null
            val st = (o.safeStr("status") ?: "UNKNOWN").uppercase()
            val sc = o.safeObj("score")
            ExactScoreMatchItem(
                matchId = id,
                utcDate = o.safeStr("utcDate"),
                status = st,
                isLive = liveStatuses.contains(st),
                isFinished = finishedStatuses.contains(st),
                competitionName = o.safeObj("competition")?.safeStr("name"),
                homeTeamName = o.safeObj("homeTeam")?.safeStr("name") ?: "INDISPONIBLE",
                homeCrestUrl = o.safeObj("homeTeam")?.safeStr("crest"),
                awayTeamName = o.safeObj("awayTeam")?.safeStr("name") ?: "INDISPONIBLE",
                awayCrestUrl = o.safeObj("awayTeam")?.safeStr("crest"),
                fullTime = parseScorePair(sc?.safeObj("fullTime")),
                halfTime = parseScorePair(sc?.safeObj("halfTime")),
                predictedTop1Score = null,
                predictedTop1Pct = null,
                evaluation = null
            )
        }
    }

    private fun parseCandidates(arr: JsonArray?): List<ExactScoreCandidate> {
        if (arr == null) return emptyList()
        return arr.take(10).mapNotNull { el ->
            val o = el.safeAsObj() ?: return@mapNotNull null
            val sc = o.safeStr("score") ?: return@mapNotNull null
            val parts = sc.split("-").map { it.trim().toIntOrNull() ?: 0 }
            val prob = o.safeDouble("probabilityPct")
                ?: o.safeDouble("rawProbability")
                ?: o.safeStr("probability")?.replace("%", "")?.replace(",", ".")?.trim()?.toDoubleOrNull()
                ?: 0.0
            ExactScoreCandidate(
                score = sc,
                homeGoals = o.safeInt("homeGoals") ?: parts.getOrElse(0) { 0 },
                awayGoals = o.safeInt("awayGoals") ?: parts.getOrElse(1) { 0 },
                probabilityPct = prob,
                label = o.safeStr("label") ?: "Score probable"
            )
        }
    }

    private fun parseEvaluation(obj: JsonObject?): ExactScoreEvaluation? {
        if (obj == null || obj.safeBool("evaluated") != true) return null
        return ExactScoreEvaluation(
            evaluated = true,
            actualScoreLabel = obj.safeStr("actualScoreLabel") ?: "INDISPONIBLE",
            actualHalfTimeLabel = obj.safeStr("actualHalfTimeLabel") ?: "INDISPONIBLE",
            actualOutcome1N2 = obj.safeStr("actualOutcome1N2") ?: "—",
            predictedOutcome1N2 = obj.safeStr("predictedOutcome1N2"),
            outcome1N2Hit = obj.safeBool("outcome1N2Hit"),
            top1PredictedScore = obj.safeStr("top1PredictedScore"),
            exactTop1Hit = obj.safeBool("exactTop1Hit") == true,
            exactTop3Hit = obj.safeBool("exactTop3Hit") == true,
            exactTop5Hit = obj.safeBool("exactTop5Hit") == true,
            exactTop10Hit = obj.safeBool("exactTop10Hit") == true,
            exactRank = obj.safeInt("exactRank"),
            verdictBadge = obj.safeStr("verdictBadge") ?: "MANQUE"
        )
    }

    private fun parseMetrics(obj: JsonObject?): ExactScoreComparisonMetrics? {
        if (obj == null) return null
        return ExactScoreComparisonMetrics(
            totalTracked = obj.safeInt("totalTracked") ?: 0,
            totalEvaluated = obj.safeInt("totalEvaluated") ?: 0,
            pendingCount = obj.safeInt("pendingCount") ?: 0,
            top1Hits = obj.safeInt("top1Hits") ?: 0,
            top1RatePct = obj.safeDouble("top1RatePct"),
            top3Hits = obj.safeInt("top3Hits") ?: 0,
            top3RatePct = obj.safeDouble("top3RatePct"),
            top5Hits = obj.safeInt("top5Hits") ?: 0,
            top5RatePct = obj.safeDouble("top5RatePct"),
            top10Hits = obj.safeInt("top10Hits") ?: 0,
            top10RatePct = obj.safeDouble("top10RatePct"),
            outcome1N2Hits = obj.safeInt("outcome1N2Hits") ?: 0,
            outcome1N2RatePct = obj.safeDouble("outcome1N2RatePct"),
            bttsRatePct = obj.safeDouble("bttsRatePct"),
            over25RatePct = obj.safeDouble("over25RatePct"),
            halfTimeTop1Hits = obj.safeInt("halfTimeTop1Hits") ?: 0,
            halfTimeTop1Evaluated = obj.safeInt("halfTimeTop1Evaluated") ?: 0,
            halfTimeTop1RatePct = obj.safeDouble("halfTimeTop1RatePct")
        )
    }
}
