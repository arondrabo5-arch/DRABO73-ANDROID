package com.drabo73.vip.pronos.data.repository

import com.drabo73.vip.pronos.Drabo73Application
import com.drabo73.vip.pronos.data.model.IntelComparisonMetrics
import com.drabo73.vip.pronos.data.model.IntelDefensiveMetrics
import com.drabo73.vip.pronos.data.model.IntelEngineIntegration
import com.drabo73.vip.pronos.data.model.IntelExactScore
import com.drabo73.vip.pronos.data.model.IntelFormTrend
import com.drabo73.vip.pronos.data.model.IntelH2HItem
import com.drabo73.vip.pronos.data.model.IntelH2HSummary
import com.drabo73.vip.pronos.data.model.IntelManualOverride
import com.drabo73.vip.pronos.data.model.IntelMatchItem
import com.drabo73.vip.pronos.data.model.IntelOffensiveMetrics
import com.drabo73.vip.pronos.data.model.IntelOverUnderLine
import com.drabo73.vip.pronos.data.model.IntelPredictions
import com.drabo73.vip.pronos.data.model.IntelSourceSummary
import com.drabo73.vip.pronos.data.model.IntelSplitStats
import com.drabo73.vip.pronos.data.model.IntelStanding
import com.drabo73.vip.pronos.data.model.TeamIntelApiResult
import com.drabo73.vip.pronos.data.model.TeamIntelOcrExtraction
import com.drabo73.vip.pronos.data.model.TeamIntelComparison
import com.drabo73.vip.pronos.data.model.TeamIntelProfile
import com.drabo73.vip.pronos.data.model.TeamIntelSearchOption
import com.drabo73.vip.pronos.util.Constants
import com.drabo73.vip.pronos.util.SafeJson
import com.drabo73.vip.pronos.util.safeArr
import com.drabo73.vip.pronos.util.safeAsObj
import com.drabo73.vip.pronos.util.safeAsStr
import com.drabo73.vip.pronos.util.safeBool
import com.drabo73.vip.pronos.util.safeDouble
import com.drabo73.vip.pronos.util.safeInt
import com.drabo73.vip.pronos.util.safeLong
import com.drabo73.vip.pronos.util.safeObj
import com.drabo73.vip.pronos.util.safeStr
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLException

class TeamIntelligenceRepository {

    private data class HttpReply(
        val code: Int,
        val body: String,
        val retryAfterSeconds: Int = 0
    )

    private fun baseUrl(): String {
        val raw = try {
            Drabo73Application.instance.preferencesManager.serverBaseUrl
        } catch (_: Exception) {
            Constants.RENDER_SERVER_URL
        }
        return raw.trim().trimEnd('/').ifBlank { Constants.RENDER_SERVER_URL }
    }

    private fun executeRequest(
        urlStr: String,
        method: String = "GET",
        jsonBody: String? = null
    ): HttpReply {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 25_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Encoding", "gzip")
            setRequestProperty("User-Agent", "DRABO73-VIP-Android/${Constants.APP_VERSION_NAME}")
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
        }
        return try {
            if (jsonBody != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(jsonBody)
                    writer.flush()
                }
            }
            val code = conn.responseCode
            val retryAfter = conn.getHeaderField("Retry-After")?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val rawStream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = if (rawStream == null) {
                ""
            } else {
                val isGzip = conn.contentEncoding?.contains("gzip", ignoreCase = true) == true
                val stream = if (isGzip) GZIPInputStream(rawStream) else rawStream
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            }
            HttpReply(code = code, body = body, retryAfterSeconds = retryAfter)
        } finally {
            conn.disconnect()
        }
    }

    private fun formatNetworkError(e: Exception): String {
        return when (e) {
            is UnknownHostException -> "Serveur Render inaccessible (vérifiez la connexion Internet)."
            is SSLException -> "Erreur de sécurité SSL/TLS lors de la connexion à Render."
            is SocketTimeoutException -> "Délai dépassé : le serveur Render met du temps à répondre (réessayez)."
            else -> "Erreur réseau : ${e.message ?: "connexion interrompue"}"
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    suspend fun searchTeams(query: String, forceRefresh: Boolean = false): TeamIntelApiResult<List<TeamIntelSearchOption>> =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.length < 2) {
                return@withContext TeamIntelApiResult(
                    success = false,
                    errorMessage = "Saisissez au moins 2 caractères pour rechercher une équipe."
                )
            }
            try {
                val refreshParam = if (forceRefresh) "&refresh=1" else ""
                val primaryUrl = "${baseUrl()}/api/team-intel/search?q=${enc(clean)}&limit=12$refreshParam"
                var reply = executeRequest(primaryUrl)
                if (reply.code == 404) {
                    val fallbackUrl = "${baseUrl()}/api/teams/search?q=${enc(clean)}&limit=12$refreshParam"
                    reply = executeRequest(fallbackUrl)
                }
                if (reply.code == 429) {
                    val waitSec = if (reply.retryAfterSeconds > 0) reply.retryAfterSeconds else 20
                    return@withContext TeamIntelApiResult(
                        success = false,
                        retryAfterSeconds = waitSec,
                        errorMessage = "Quota Render temporairement atteint. Réessayez dans ${waitSec}s."
                    )
                }
                val json = SafeJson.parseObject(reply.body)
                    ?: return@withContext TeamIntelApiResult(
                        success = false,
                        errorMessage = "Réponse invalide du serveur Render (HTTP ${reply.code})."
                    )
                if (reply.code !in 200..299 || json.safeBool("success") == false) {
                    return@withContext TeamIntelApiResult(
                        success = false,
                        errorMessage = json.safeStr("message") ?: "Recherche indisponible (HTTP ${reply.code})."
                    )
                }
                val results = mutableListOf<TeamIntelSearchOption>()
                json.safeArr("teams")?.forEach { el ->
                    val o = el.safeAsObj() ?: return@forEach
                    val name = o.safeStr("name") ?: o.safeStr("shortName") ?: return@forEach
                    results.add(
                        TeamIntelSearchOption(
                            id = o.safeLong("id"),
                            key = o.safeStr("id")?.let { "id_$it" } ?: "name_$name",
                            name = name,
                            shortName = o.safeStr("shortName"),
                            crestUrl = o.safeStr("crest") ?: o.safeStr("crestUrl"),
                            competitionCode = o.safeStr("competitionCode"),
                            competitionName = o.safeStr("competitionName"),
                            sourceKind = "AUTO"
                        )
                    )
                }
                json.safeArr("manualMatches")?.forEach { el ->
                    val o = el.safeAsObj() ?: return@forEach
                    val name = o.safeStr("name") ?: return@forEach
                    results.add(
                        TeamIntelSearchOption(
                            id = o.safeLong("id"),
                            key = o.safeStr("key") ?: "manual_$name",
                            name = name,
                            shortName = null,
                            crestUrl = null,
                            competitionCode = o.safeStr("competitionCode"),
                            competitionName = o.safeStr("competitionName"),
                            sourceKind = "MANUAL"
                        )
                    )
                }
                TeamIntelApiResult(success = true, data = results)
            } catch (e: Exception) {
                TeamIntelApiResult(success = false, errorMessage = formatNetworkError(e))
            }
        }

    suspend fun compareTeams(
        homeId: Long?,
        homeName: String,
        awayId: Long?,
        awayName: String,
        competitionCode: String?,
        matchId: String?,
        limit: Int = 10,
        forceRefresh: Boolean = false
    ): TeamIntelApiResult<TeamIntelComparison> = withContext(Dispatchers.IO) {
        val hClean = homeName.trim()
        val aClean = awayName.trim()
        if ((homeId == null || homeId <= 0L) && hClean.isBlank()) {
            return@withContext TeamIntelApiResult(success = false, errorMessage = "Renseignez l'équipe à domicile.")
        }
        if ((awayId == null || awayId <= 0L) && aClean.isBlank()) {
            return@withContext TeamIntelApiResult(success = false, errorMessage = "Renseignez l'équipe à l'extérieur.")
        }
        try {
            val params = mutableListOf<String>()
            if (homeId != null && homeId > 0L) params.add("homeId=$homeId")
            if (awayId != null && awayId > 0L) params.add("awayId=$awayId")
            if (hClean.isNotBlank()) params.add("homeName=${enc(hClean)}")
            if (aClean.isNotBlank()) params.add("awayName=${enc(aClean)}")
            val cleanComp = competitionCode?.trim()?.uppercase().orEmpty()
            if (cleanComp.isNotBlank()) params.add("competition=${enc(cleanComp)}")
            val numericMatchId = matchId?.replace("real_", "")?.trim().orEmpty()
            if (numericMatchId.isNotBlank() && numericMatchId.all { it.isDigit() }) {
                params.add("matchId=$numericMatchId")
            }
            params.add("limit=${limit.coerceIn(5, 10)}")
            if (forceRefresh) params.add("refresh=1")

            val url = "${baseUrl()}/api/team-intel/compare?${params.joinToString("&")}"
            val reply = executeRequest(url)

            if (reply.code == 404) {
                return@withContext fallbackCompareViaAnalyses(
                    homeId = homeId,
                    homeName = hClean,
                    awayId = awayId,
                    awayName = aClean,
                    competitionCode = cleanComp.ifBlank { null },
                    matchId = numericMatchId.ifBlank { null }
                )
            }
            if (reply.code == 429) {
                val waitSec = if (reply.retryAfterSeconds > 0) reply.retryAfterSeconds else 20
                return@withContext TeamIntelApiResult(
                    success = false,
                    retryAfterSeconds = waitSec,
                    errorMessage = "Quota Render temporairement atteint. Réessayez dans ${waitSec}s."
                )
            }
            val json = SafeJson.parseObject(reply.body)
                ?: return@withContext TeamIntelApiResult(
                    success = false,
                    errorMessage = "Réponse JSON invalide depuis Render (HTTP ${reply.code})."
                )
            if (reply.code !in 200..299 || json.safeBool("success") == false) {
                return@withContext TeamIntelApiResult(
                    success = false,
                    errorMessage = json.safeStr("message") ?: "Comparaison indisponible (HTTP ${reply.code})."
                )
            }
            val compObj = json.safeObj("comparison")
                ?: return@withContext TeamIntelApiResult(
                    success = false,
                    errorMessage = "Structure de comparaison absente dans la réponse Render."
                )
            val warnings = parseStringList(json.safeArr("warnings"))
            val parsed = parseComparison(compObj, warnings, usedFallback = false)
            TeamIntelApiResult(success = true, data = parsed)
        } catch (e: Exception) {
            TeamIntelApiResult(success = false, errorMessage = formatNetworkError(e))
        }
    }

    private fun fallbackCompareViaAnalyses(
        homeId: Long?,
        homeName: String,
        awayId: Long?,
        awayName: String,
        competitionCode: String?,
        matchId: String?
    ): TeamIntelApiResult<TeamIntelComparison> {
        return try {
            val reply = if (!matchId.isNullOrBlank()) {
                executeRequest("${baseUrl()}/api/analyses/$matchId")
            } else {
                val payload = JsonObject().apply {
                    if (homeName.isNotBlank()) addProperty("homeName", homeName)
                    if (awayName.isNotBlank()) addProperty("awayName", awayName)
                    if (homeId != null && homeId > 0L) addProperty("homeTeamId", homeId)
                    if (awayId != null && awayId > 0L) addProperty("awayTeamId", awayId)
                    if (!competitionCode.isNullOrBlank()) addProperty("competitionCode", competitionCode)
                }
                executeRequest("${baseUrl()}/api/analyses/custom", method = "POST", jsonBody = payload.toString())
            }
            if (reply.code !in 200..299) {
                return TeamIntelApiResult(
                    success = false,
                    errorMessage = "Module Renseignements indisponible (HTTP ${reply.code})."
                )
            }
            val json = SafeJson.parseObject(reply.body)
                ?: return TeamIntelApiResult(success = false, errorMessage = "Réponse fallback invalide.")
            val an = json.safeObj("analysis")
                ?: return TeamIntelApiResult(success = false, errorMessage = "Analyse fallback introuvable.")

            val hTeamObj = json.safeObj("homeTeam")
            val aTeamObj = json.safeObj("awayTeam")
            val hForm = an.safeObj("homeForm")
            val aForm = an.safeObj("awayForm")

            val compCode = competitionCode ?: an.safeStr("competitionCode") ?: hTeamObj?.safeStr("competitionCode")
            var homeStanding: IntelStanding? = null
            var awayStanding: IntelStanding? = null
            if (!compCode.isNullOrBlank()) {
                val stReply = executeRequest("${baseUrl()}/api/standings?competition=${enc(compCode)}")
                if (stReply.code in 200..299) {
                    val stJson = SafeJson.parseObject(stReply.body)
                    val stCompName = stJson?.safeObj("competition")?.safeStr("name")
                    stJson?.safeArr("table")?.forEach { rowEl ->
                        val r = rowEl.safeAsObj() ?: return@forEach
                        val tid = r.safeLong("teamId")
                        val tName = r.safeStr("teamName").orEmpty()
                        val sName = r.safeStr("shortName").orEmpty()
                        val standing = IntelStanding(
                            position = r.safeInt("position"),
                            points = r.safeInt("points"),
                            playedGames = r.safeInt("playedGames"),
                            won = r.safeInt("won"),
                            draw = r.safeInt("draw"),
                            lost = r.safeInt("lost"),
                            goalsFor = r.safeInt("goalsFor"),
                            goalsAgainst = r.safeInt("goalsAgainst"),
                            goalDifference = r.safeInt("goalDifference"),
                            form = r.safeStr("form"),
                            competitionCode = compCode,
                            competitionName = stCompName,
                            sourceKind = "AUTO",
                            sourceLabel = "football-data.org v4 (/standings)",
                            updatedAtUtc = stJson.safeStr("updatedAtUtc")
                        )
                        val matchHome = (homeId != null && homeId > 0L && tid == homeId) ||
                            (homeName.isNotBlank() && (tName.contains(homeName, true) || sName.contains(homeName, true)))
                        val matchAway = (awayId != null && awayId > 0L && tid == awayId) ||
                            (awayName.isNotBlank() && (tName.contains(awayName, true) || sName.contains(awayName, true)))
                        if (matchHome && homeStanding == null) homeStanding = standing
                        if (matchAway && awayStanding == null) awayStanding = standing
                    }
                }
            }

            val homeProfile = buildFallbackProfile(
                name = hTeamObj?.safeStr("name") ?: homeName.ifBlank { "Équipe domicile" },
                teamId = hTeamObj?.safeLong("id") ?: homeId,
                crest = hTeamObj?.safeStr("crest"),
                compCode = compCode,
                standing = homeStanding,
                formObj = hForm
            )
            val awayProfile = buildFallbackProfile(
                name = aTeamObj?.safeStr("name") ?: awayName.ifBlank { "Équipe extérieur" },
                teamId = aTeamObj?.safeLong("id") ?: awayId,
                crest = aTeamObj?.safeStr("crest"),
                compCode = compCode,
                standing = awayStanding,
                formObj = aForm
            )

            val parsed = TeamIntelComparison(
                available = true,
                insufficientData = an.safeBool("insufficientData") == true,
                reason = null,
                generatedAtUtc = an.safeStr("updatedAtUtc"),
                competitionCode = compCode,
                competitionName = homeStanding?.competitionName ?: an.safeStr("competition"),
                homeTeam = homeProfile,
                awayTeam = awayProfile,
                h2h = IntelH2HSummary(
                    totalMatches = 0,
                    homeWins = 0,
                    draws = 0,
                    awayWins = 0,
                    avgTotalGoals = null,
                    bttsPct = null,
                    over25Pct = null,
                    sourceKind = "UNAVAILABLE",
                    matches = emptyList()
                ),
                comparison = null,
                predictions = null,
                engineIntegration = IntelEngineIntegration(
                    connected = true,
                    dataMix = "FALLBACK_AUTO",
                    autoFieldsCount = 1,
                    manualFieldsCount = 0,
                    adjustedLambdaHome = null,
                    adjustedLambdaAway = null,
                    note = "Chargé via /api/analyses + /api/standings (endpoint /api/team-intel/compare absent sur cette instance)."
                ),
                disclaimer = json.safeStr("disclaimer")
                    ?: "Estimations statistiques DRABO73 calculées sur données réelles. Aucune garantie.",
                warnings = listOf("Mode compatibilité activé : splits domicile/extérieur et H2H détaillés indisponibles via ce fallback."),
                usedFallbackEndpoint = true
            )
            TeamIntelApiResult(success = true, data = parsed)
        } catch (e: Exception) {
            TeamIntelApiResult(success = false, errorMessage = formatNetworkError(e))
        }
    }

    private fun buildFallbackProfile(
        name: String,
        teamId: Long?,
        crest: String?,
        compCode: String?,
        standing: IntelStanding?,
        formObj: JsonObject?
    ): TeamIntelProfile {
        val played = formObj?.safeInt("count")
        val gf = formObj?.safeInt("goalsFor")
        val ga = formObj?.safeInt("goalsAgainst")
        val avgFor = formObj?.safeDouble("avgGoalsFor")
        val avgAg = formObj?.safeDouble("avgGoalsAgainst")
        val hasAny = standing != null || (played != null && played > 0)
        val overall = if (played != null && played > 0) {
            IntelSplitStats(
                played = played,
                wins = formObj.safeInt("wins"),
                draws = formObj.safeInt("draws"),
                losses = formObj.safeInt("losses"),
                goalsFor = gf,
                goalsAgainst = ga,
                avgGoalsFor = avgFor,
                avgGoalsAgainst = avgAg,
                cleanSheets = null,
                failedToScore = null,
                bttsPct = null,
                over25Pct = null,
                winRatePct = null,
                pointsPerGame = null
            )
        } else null
        return TeamIntelProfile(
            key = teamId?.let { "id_$it" } ?: "name_$name",
            teamId = teamId,
            teamName = name,
            shortName = null,
            crestUrl = crest,
            competitionCode = compCode,
            competitionName = standing?.competitionName,
            dataAvailability = if (standing != null && overall != null) "PARTIEL" else if (hasAny) "PARTIEL" else "INDISPONIBLE",
            hasAutoData = hasAny,
            hasManualData = false,
            sourcesSummary = listOf(
                IntelSourceSummary(
                    section = "Classement",
                    sourceKind = if (standing != null) "AUTO" else "UNAVAILABLE",
                    sourceLabel = standing?.sourceLabel ?: "INDISPONIBLE",
                    updatedAtUtc = standing?.updatedAtUtc
                )
            ),
            standing = standing,
            recentMatches = emptyList(),
            overallStats = overall,
            homeStats = null,
            awayStats = null,
            offensiveMetrics = null,
            defensiveMetrics = null,
            formTrend = null,
            regularityScorePct = null,
            manualOverride = null,
            updatedAtUtc = standing?.updatedAtUtc
        )
    }

    private fun parseComparison(
        obj: JsonObject,
        warnings: List<String>,
        usedFallback: Boolean
    ): TeamIntelComparison {
        val homeObj = obj.safeObj("homeTeam") ?: JsonObject()
        val awayObj = obj.safeObj("awayTeam") ?: JsonObject()
        val h2hObj = obj.safeObj("h2h")
        val cmpObj = obj.safeObj("comparison")
        val predObj = obj.safeObj("predictions")
        val engObj = obj.safeObj("engineIntegration")

        return TeamIntelComparison(
            available = obj.safeBool("available") == true,
            insufficientData = obj.safeBool("insufficientData") == true,
            reason = obj.safeStr("reason"),
            generatedAtUtc = obj.safeStr("generatedAtUtc"),
            competitionCode = obj.safeStr("competitionCode"),
            competitionName = obj.safeStr("competitionName"),
            homeTeam = parseProfile(homeObj),
            awayTeam = parseProfile(awayObj),
            h2h = parseH2H(h2hObj),
            comparison = cmpObj?.let {
                IntelComparisonMetrics(
                    homeAttackRating = it.safeDouble("homeAttackRating"),
                    awayAttackRating = it.safeDouble("awayAttackRating"),
                    homeDefenseRating = it.safeDouble("homeDefenseRating"),
                    awayDefenseRating = it.safeDouble("awayDefenseRating"),
                    homeFormPct = it.safeDouble("homeFormPct"),
                    awayFormPct = it.safeDouble("awayFormPct"),
                    homeRegularityPct = it.safeDouble("homeRegularityPct"),
                    awayRegularityPct = it.safeDouble("awayRegularityPct"),
                    homeAdvantageFactor = it.safeDouble("homeAdvantageFactor"),
                    homeAdvantageNote = it.safeStr("homeAdvantageNote")
                )
            },
            predictions = predObj?.let { parsePredictions(it) },
            engineIntegration = engObj?.let {
                IntelEngineIntegration(
                    connected = it.safeBool("connected") == true,
                    dataMix = it.safeStr("dataMix") ?: "INSUFFICIENT",
                    autoFieldsCount = it.safeInt("autoFieldsCount") ?: 0,
                    manualFieldsCount = it.safeInt("manualFieldsCount") ?: 0,
                    adjustedLambdaHome = it.safeDouble("adjustedLambdaHome"),
                    adjustedLambdaAway = it.safeDouble("adjustedLambdaAway"),
                    note = it.safeStr("note")
                )
            },
            disclaimer = obj.safeStr("disclaimer")
                ?: "Estimations statistiques DRABO73 calculées sur données réelles vérifiées et/ou compléments manuels explicitement signalés. Aucune probabilité ne garantit un résultat sportif.",
            warnings = warnings,
            usedFallbackEndpoint = usedFallback
        )
    }

    private fun parseProfile(obj: JsonObject): TeamIntelProfile {
        val sources = obj.safeArr("sourcesSummary")?.mapNotNull { el ->
            val s = el.safeAsObj() ?: return@mapNotNull null
            IntelSourceSummary(
                section = s.safeStr("section") ?: return@mapNotNull null,
                sourceKind = s.safeStr("sourceKind") ?: "UNAVAILABLE",
                sourceLabel = s.safeStr("sourceLabel") ?: "INDISPONIBLE",
                updatedAtUtc = s.safeStr("updatedAtUtc")
            )
        } ?: emptyList()

        val stObj = obj.safeObj("standing")
        val standing = stObj?.let {
            if (it.safeInt("position") == null && it.safeInt("points") == null && it.safeInt("playedGames") == null) {
                null
            } else {
                IntelStanding(
                    position = it.safeInt("position"),
                    points = it.safeInt("points"),
                    playedGames = it.safeInt("playedGames"),
                    won = it.safeInt("won"),
                    draw = it.safeInt("draw"),
                    lost = it.safeInt("lost"),
                    goalsFor = it.safeInt("goalsFor"),
                    goalsAgainst = it.safeInt("goalsAgainst"),
                    goalDifference = it.safeInt("goalDifference"),
                    form = it.safeStr("form"),
                    competitionCode = it.safeStr("competitionCode"),
                    competitionName = it.safeStr("competitionName"),
                    sourceKind = it.safeStr("sourceKind") ?: "UNAVAILABLE",
                    sourceLabel = it.safeStr("sourceLabel") ?: "INDISPONIBLE",
                    updatedAtUtc = it.safeStr("updatedAtUtc")
                )
            }
        }

        val matches = obj.safeArr("recentMatches")?.mapNotNull { el ->
            val m = el.safeAsObj() ?: return@mapNotNull null
            IntelMatchItem(
                id = m.safeStr("id") ?: "",
                dateUtc = m.safeStr("dateUtc"),
                competition = m.safeStr("competition"),
                opponentName = m.safeStr("opponentName") ?: "Adversaire",
                venue = m.safeStr("venue") ?: "NEUTRAL",
                teamGoals = m.safeInt("teamGoals"),
                opponentGoals = m.safeInt("opponentGoals"),
                result = m.safeStr("result"),
                sourceKind = m.safeStr("sourceKind") ?: "AUTO",
                sourceLabel = m.safeStr("sourceLabel") ?: "AUTO"
            )
        } ?: emptyList()

        val offObj = obj.safeObj("offensiveMetrics")
        val defObj = obj.safeObj("defensiveMetrics")
        val formObj = obj.safeObj("formTrend")
        val manObj = obj.safeObj("manualOverride")

        return TeamIntelProfile(
            key = obj.safeStr("key") ?: "",
            teamId = obj.safeLong("teamId"),
            teamName = obj.safeStr("teamName") ?: "Équipe",
            shortName = obj.safeStr("shortName"),
            crestUrl = obj.safeStr("crestUrl"),
            competitionCode = obj.safeStr("competitionCode"),
            competitionName = obj.safeStr("competitionName"),
            dataAvailability = obj.safeStr("dataAvailability") ?: "INDISPONIBLE",
            hasAutoData = obj.safeBool("hasAutoData") == true,
            hasManualData = obj.safeBool("hasManualData") == true,
            sourcesSummary = sources,
            standing = standing,
            recentMatches = matches,
            overallStats = parseSplit(obj.safeObj("overallStats")),
            homeStats = parseSplit(obj.safeObj("homeStats")),
            awayStats = parseSplit(obj.safeObj("awayStats")),
            offensiveMetrics = offObj?.let {
                IntelOffensiveMetrics(
                    avgGoalsFor = it.safeDouble("avgGoalsFor"),
                    scoringFrequencyPct = it.safeDouble("scoringFrequencyPct"),
                    over15ForPct = it.safeDouble("over15ForPct"),
                    goalsStdDev = it.safeDouble("goalsStdDev"),
                    strengthIndex = it.safeDouble("strengthIndex"),
                    sourceKind = it.safeStr("sourceKind") ?: "UNAVAILABLE"
                )
            },
            defensiveMetrics = defObj?.let {
                IntelDefensiveMetrics(
                    avgGoalsAgainst = it.safeDouble("avgGoalsAgainst"),
                    cleanSheetPct = it.safeDouble("cleanSheetPct"),
                    conceding2PlusPct = it.safeDouble("conceding2PlusPct"),
                    goalsAgainstStdDev = it.safeDouble("goalsAgainstStdDev"),
                    strengthIndex = it.safeDouble("strengthIndex"),
                    sourceKind = it.safeStr("sourceKind") ?: "UNAVAILABLE"
                )
            },
            formTrend = formObj?.let {
                IntelFormTrend(
                    letters = parseStringList(it.safeArr("letters")),
                    weightedScorePct = it.safeDouble("weightedScorePct"),
                    sampleSize = it.safeInt("sampleSize") ?: 0,
                    sourceKind = it.safeStr("sourceKind") ?: "UNAVAILABLE"
                )
            },
            regularityScorePct = obj.safeDouble("regularityScorePct"),
            manualOverride = manObj?.let {
                val notes = it.safeStr("notes")
                val injuries = it.safeStr("injuries")
                val coach = it.safeStr("coachContext") ?: it.safeStr("context")
                if (notes.isNullOrBlank() && injuries.isNullOrBlank() && coach.isNullOrBlank()) null
                else IntelManualOverride(notes = notes, injuries = injuries, coachContext = coach, updatedAtUtc = it.safeStr("updatedAtUtc"))
            },
            updatedAtUtc = obj.safeStr("updatedAtUtc")
        )
    }

    private fun parseSplit(obj: JsonObject?): IntelSplitStats? {
        val o = obj ?: return null
        val played = o.safeInt("played") ?: return null
        if (played <= 0) return null
        return IntelSplitStats(
            played = played,
            wins = o.safeInt("wins"),
            draws = o.safeInt("draws"),
            losses = o.safeInt("losses"),
            goalsFor = o.safeInt("goalsFor"),
            goalsAgainst = o.safeInt("goalsAgainst"),
            avgGoalsFor = o.safeDouble("avgGoalsFor"),
            avgGoalsAgainst = o.safeDouble("avgGoalsAgainst"),
            cleanSheets = o.safeInt("cleanSheets"),
            failedToScore = o.safeInt("failedToScore"),
            bttsPct = o.safeDouble("bttsPct"),
            over25Pct = o.safeDouble("over25Pct"),
            winRatePct = o.safeDouble("winRatePct"),
            pointsPerGame = o.safeDouble("pointsPerGame")
        )
    }

    private fun parseH2H(obj: JsonObject?): IntelH2HSummary {
        val o = obj ?: return IntelH2HSummary(0, 0, 0, 0, null, null, null, "UNAVAILABLE", emptyList())
        val items = o.safeArr("matches")?.mapNotNull { el ->
            val m = el.safeAsObj() ?: return@mapNotNull null
            IntelH2HItem(
                id = m.safeStr("id") ?: "",
                dateUtc = m.safeStr("dateUtc"),
                competition = m.safeStr("competition"),
                homeTeam = m.safeStr("homeTeam") ?: m.safeStr("homeTeamName") ?: "Dom.",
                awayTeam = m.safeStr("awayTeam") ?: m.safeStr("awayTeamName") ?: "Ext.",
                homeGoals = m.safeInt("homeGoals"),
                awayGoals = m.safeInt("awayGoals"),
                sourceKind = m.safeStr("sourceKind") ?: "AUTO",
                sourceLabel = m.safeStr("sourceLabel") ?: "AUTO"
            )
        } ?: emptyList()
        return IntelH2HSummary(
            totalMatches = o.safeInt("totalMatches") ?: items.size,
            homeWins = o.safeInt("homeWins") ?: 0,
            draws = o.safeInt("draws") ?: 0,
            awayWins = o.safeInt("awayWins") ?: 0,
            avgTotalGoals = o.safeDouble("avgTotalGoals"),
            bttsPct = o.safeDouble("bttsPct"),
            over25Pct = o.safeDouble("over25Pct"),
            sourceKind = o.safeStr("sourceKind") ?: if (items.isNotEmpty()) "AUTO" else "UNAVAILABLE",
            matches = items
        )
    }

    private fun parsePredictions(obj: JsonObject): IntelPredictions {
        val xg = obj.safeObj("expectedGoals")
        val p1n2 = obj.safeObj("probabilities1N2")
        val dc = obj.safeObj("doubleChance")
        val btts = obj.safeObj("btts")
        val ou = obj.safeArr("overUnderLines")?.mapNotNull { el ->
            val l = el.safeAsObj() ?: return@mapNotNull null
            val line = l.safeDouble("line") ?: return@mapNotNull null
            IntelOverUnderLine(
                line = line,
                overPct = l.safeDouble("overPct"),
                underPct = l.safeDouble("underPct")
            )
        } ?: emptyList()
        val scores = obj.safeArr("exactScores")?.mapNotNull { el ->
            val s = el.safeAsObj() ?: return@mapNotNull null
            val sc = s.safeStr("score") ?: return@mapNotNull null
            IntelExactScore(score = sc, probabilityPct = s.safeDouble("probabilityPct"))
        } ?: emptyList()
        return IntelPredictions(
            available = obj.safeBool("available") == true,
            modelMethod = obj.safeStr("modelMethod"),
            expectedHomeGoals = xg?.safeDouble("home"),
            expectedAwayGoals = xg?.safeDouble("away"),
            expectedTotalGoals = xg?.safeDouble("total"),
            homeWinPct = p1n2?.safeDouble("homeWinPct"),
            drawPct = p1n2?.safeDouble("drawPct"),
            awayWinPct = p1n2?.safeDouble("awayWinPct"),
            dc1XPct = dc?.safeDouble("dc1XPct"),
            dcX2Pct = dc?.safeDouble("dcX2Pct"),
            dc12Pct = dc?.safeDouble("dc12Pct"),
            dcBestChoice = dc?.safeStr("bestChoice"),
            dcBestPct = dc?.safeDouble("bestPct"),
            overUnderLines = ou,
            bttsYesPct = btts?.safeDouble("yesPct"),
            bttsNoPct = btts?.safeDouble("noPct"),
            exactScores = scores,
            recommendedPick = obj.safeStr("recommendedPick"),
            recommendedPickPct = obj.safeDouble("recommendedPickPct"),
            riskLevel = obj.safeStr("riskLevel"),
            verdict = obj.safeStr("verdict"),
            riskFlags = parseStringList(obj.safeArr("riskFlags")),
            justifications = parseStringList(obj.safeArr("justifications"))
        )
    }

    private fun parseStringList(arr: JsonArray?): List<String> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { it.safeAsStr()?.trim()?.takeIf { s -> s.isNotEmpty() } }
    }

    suspend fun extractTeamsFromScreenshot(
        imageBase64: String,
        mimeType: String = "image/jpeg",
        forceRefresh: Boolean = false
    ): TeamIntelApiResult<TeamIntelOcrExtraction> = withContext(Dispatchers.IO) {
        if (imageBase64.isBlank()) {
            return@withContext TeamIntelApiResult(success = false, errorMessage = "Image vide ou illisible.")
        }
        if (imageBase64.length > 6_000_000) {
            return@withContext TeamIntelApiResult(success = false, errorMessage = "Image trop volumineuse. Choisissez une capture plus légère.")
        }
        try {
            val payload = JsonObject().apply {
                addProperty("imageBase64", imageBase64)
                addProperty("mimeType", mimeType)
                addProperty("autoAnalyze", false)
                addProperty("forceRefresh", forceRefresh)
            }
            val reply = executeRequest(
                urlStr = "${baseUrl()}/api/analyses/screenshot",
                method = "POST",
                jsonBody = payload.toString()
            )
            if (reply.code == 429) {
                val waitSec = if (reply.retryAfterSeconds > 0) reply.retryAfterSeconds else 30
                return@withContext TeamIntelApiResult(
                    success = false,
                    retryAfterSeconds = waitSec,
                    errorMessage = "Quota OCR temporairement atteint. Réessayez dans ${waitSec}s ou saisissez les équipes manuellement."
                )
            }
            val json = SafeJson.parseObject(reply.body)
                ?: return@withContext TeamIntelApiResult(
                    success = false,
                    errorMessage = "Réponse OCR invalide depuis Render (HTTP ${reply.code})."
                )
            if (reply.code !in 200..299 || json.safeBool("success") == false) {
                return@withContext TeamIntelApiResult(
                    success = false,
                    errorMessage = json.safeStr("message") ?: "Lecture OCR impossible (HTTP ${reply.code})."
                )
            }
            val ext = json.safeObj("extracted")
                ?: return@withContext TeamIntelApiResult(
                    success = false,
                    errorMessage = "Aucune équipe détectée sur cette capture."
                )
            val result = TeamIntelOcrExtraction(
                isFootballMatch = ext.safeBool("isFootballMatch") == true,
                homeTeam = ext.safeStr("homeTeam")?.trim()?.takeIf { it.isNotEmpty() },
                awayTeam = ext.safeStr("awayTeam")?.trim()?.takeIf { it.isNotEmpty() },
                competition = ext.safeStr("competition")?.trim()?.takeIf { it.isNotEmpty() },
                competitionCodeHint = ext.safeStr("competitionCodeHint")?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
                visibleScore = ext.safeStr("visibleScore")?.trim()?.takeIf { it.isNotEmpty() },
                certainty = ext.safeStr("homeAwayCertainty")?.trim()?.uppercase() ?: "LOW",
                confidencePct = ext.safeInt("extractionConfidencePct") ?: 0,
                warnings = parseStringList(ext.safeArr("warnings")),
                model = json.safeStr("model"),
                fromCache = json.safeBool("fromCache") == true
            )
            TeamIntelApiResult(success = true, data = result)
        } catch (e: Exception) {
            TeamIntelApiResult(success = false, errorMessage = formatNetworkError(e))
        }
    }
}
