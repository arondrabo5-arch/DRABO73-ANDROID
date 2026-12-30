package com.drabo73.vip.pronos.data.local

import com.drabo73.vip.pronos.Drabo73Application
import com.drabo73.vip.pronos.data.model.MatchAnalysisEntity
import com.drabo73.vip.pronos.data.model.MatchEntity
import com.drabo73.vip.pronos.data.model.PronoTicket
import com.drabo73.vip.pronos.data.model.StandingEntity
import com.drabo73.vip.pronos.data.model.SyncMetadataEntity
import com.drabo73.vip.pronos.data.model.TeamEntity
import com.drabo73.vip.pronos.data.repository.PronoRepository
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Locale

class LocalArchiveStore(
    private val dao: MatchArchiveDao = Drabo73Application.instance.database.matchArchiveDao()
) {
    private val gson = Gson()

    data class ArchiveSummary(
        val upcomingCount: Int,
        val historyCount: Int,
        val teamsCount: Int,
        val standingsCount: Int,
        val analysesCount: Int,
        val lastSyncMs: Long,
        val lastSyncGmt: String,
        val source: String,
        val lastError: String?
    )

    private fun teamKeyFor(id: Long, name: String): String {
        return if (id > 0L) "id:$id" else "nm:${name.trim().lowercase(Locale.US)}"
    }

    private fun extractOptionalJsonString(obj: JsonObject?, keys: List<String>): String? {
        if (obj == null) return null
        val found = JsonObject()
        for (k in keys) {
            val el = obj.get(k) ?: continue
            if (!el.isJsonNull) {
                found.add(k, el)
            }
        }
        return if (found.size() > 0) gson.toJson(found) else null
    }

    suspend fun saveTickets(
        tickets: List<PronoTicket>,
        isHistory: Boolean,
        lastSyncedGmt: String,
        serverTodayOuagaKey: String,
        source: String
    ) {
        if (tickets.isEmpty()) return
        try {
            val now = System.currentTimeMillis()
            val deduped = tickets.distinctBy { it.matches.firstOrNull()?.id?.takeIf { id -> id.isNotBlank() } ?: it.id }
            val matchRows = ArrayList<MatchEntity>(deduped.size)
            val teamMap = LinkedHashMap<String, TeamEntity>()

            for (t in deduped) {
                val rawMatchId = t.matches.firstOrNull()?.id?.takeIf { it.isNotBlank() } ?: t.id
                val existing = dao.getMatchById(rawMatchId)
                matchRows.add(
                    MatchEntity(
                        matchId = rawMatchId,
                        isHistory = isHistory,
                        competitionCode = t.matches.firstOrNull()?.league?.take(16) ?: t.competitionName.take(16),
                        competitionName = t.competitionName,
                        competitionEmblemUrl = t.competitionEmblemUrl,
                        dateKey = t.dateKey,
                        dateDisplay = t.dateDisplay,
                        kickoffTime = t.kickoffTime,
                        statusLabel = t.statusLabel,
                        homeTeamId = t.homeTeamId,
                        homeTeamName = t.homeTeamName,
                        homeLogoUrl = t.homeCrestUrl,
                        awayTeamId = t.awayTeamId,
                        awayTeamName = t.awayTeamName,
                        awayLogoUrl = t.awayCrestUrl,
                        homeScoreFt = t.homeScore,
                        awayScoreFt = t.awayScore,
                        scoreText = t.scoreText,
                        halfTimeScoreText = t.halfTimeScoreText,
                        pronosticSummary = t.pronosticSummary,
                        prono1N2 = t.prono1N2,
                        pronoDoubleChance = t.pronoDoubleChance,
                        pronoOverUnder = t.pronoOverUnder,
                        pronoBtts = t.pronoBtts,
                        pronoCorners = t.pronoCorners,
                        cornersAvailable = t.cornersAvailable,
                        confidencePercent = t.confidencePercent,
                        ticketJson = gson.toJson(t),
                        statsJson = existing?.statsJson,
                        lineupsAbsencesJson = existing?.lineupsAbsencesJson,
                        h2hJson = existing?.h2hJson,
                        updatedAtMs = now,
                        lastSyncedGmt = lastSyncedGmt.ifBlank { existing?.lastSyncedGmt ?: "" }
                    )
                )

                if (t.homeTeamName.isNotBlank()) {
                    val hKey = teamKeyFor(t.homeTeamId, t.homeTeamName)
                    teamMap[hKey] = TeamEntity(
                        teamKey = hKey,
                        teamId = t.homeTeamId,
                        name = t.homeTeamName,
                        logoUrl = t.homeCrestUrl,
                        competitionName = t.competitionName,
                        country = t.country,
                        updatedAtMs = now
                    )
                }
                if (t.awayTeamName.isNotBlank()) {
                    val aKey = teamKeyFor(t.awayTeamId, t.awayTeamName)
                    teamMap[aKey] = TeamEntity(
                        teamKey = aKey,
                        teamId = t.awayTeamId,
                        name = t.awayTeamName,
                        logoUrl = t.awayCrestUrl,
                        competitionName = t.competitionName,
                        country = t.country,
                        updatedAtMs = now
                    )
                }
            }

            dao.upsertMatches(matchRows)
            if (teamMap.isNotEmpty()) {
                dao.upsertTeams(teamMap.values.toList())
            }
            refreshSyncMetadata(
                lastSyncedGmt = lastSyncedGmt,
                serverTodayOuagaKey = serverTodayOuagaKey,
                source = source,
                lastError = null
            )
        } catch (_: Exception) {
        }
    }

    suspend fun loadTickets(isHistory: Boolean): PronoRepository.RepositoryLoadResult? {
        return try {
            val rows = if (isHistory) dao.getAllHistoryMatches() else dao.getAllUpcomingMatches()
            if (rows.isEmpty()) return null
            val restored = ArrayList<PronoTicket>(rows.size)
            for (r in rows) {
                val t = try {
                    gson.fromJson(r.ticketJson, PronoTicket::class.java)
                } catch (_: Exception) {
                    null
                }
                if (t != null) restored.add(t)
            }
            if (restored.isEmpty()) return null
            val meta = dao.getSyncMetadata()
            val refMs = meta?.lastSyncMs ?: rows.maxOfOrNull { it.updatedAtMs } ?: System.currentTimeMillis()
            val ageMin = ((System.currentTimeMillis() - refMs) / 60_000L).toInt().coerceAtLeast(0)
            PronoRepository.RepositoryLoadResult(
                tickets = restored.distinctBy { it.id },
                errorMessage = null,
                sourceInfo = "Hors ligne (Room/SQLite • ${restored.size} matchs)",
                lastSyncedGmt = meta?.lastSyncGmt ?: rows.firstOrNull()?.lastSyncedGmt.orEmpty(),
                serverTodayOuagaKey = meta?.serverTodayOuagaKey.orEmpty(),
                fromCache = true,
                cacheAgeMinutes = ageMin
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveAnalysisDetail(
        matchId: String,
        detail: PronoRepository.MatchAnalysisDetail,
        rawAnalysisJson: JsonObject? = null
    ) {
        if (matchId.isBlank()) return
        try {
            val now = System.currentTimeMillis()
            val statsJson = extractOptionalJsonString(
                rawAnalysisJson,
                listOf("statisticalIndicators", "cornersData", "shots", "possession", "cards", "statistics")
            )
            val lineupsAbsencesJson = extractOptionalJsonString(
                rawAnalysisJson,
                listOf("lineups", "absences", "injuries", "suspensions", "lineupInfo")
            )
            val h2hJson = extractOptionalJsonString(
                rawAnalysisJson,
                listOf("headToHead", "h2h", "directConfrontations")
            )

            val entity = MatchAnalysisEntity(
                matchId = matchId,
                homeTeamName = detail.matchName.substringBefore(" vs ").trim(),
                awayTeamName = detail.matchName.substringAfter(" vs ").trim(),
                competitionName = detail.competition,
                decision = detail.decision,
                confidencePercent = detail.confidencePercent,
                probHome = String.format(Locale.US, "%.1f%%", detail.prob1),
                probDraw = String.format(Locale.US, "%.1f%%", detail.probX),
                probAway = String.format(Locale.US, "%.1f%%", detail.prob2),
                expectedGoals = String.format(Locale.US, "%.2f", detail.expectedTotalGoals),
                bttsYes = String.format(Locale.US, "%.1f%%", detail.bttsPct),
                over25 = String.format(Locale.US, "%.1f%%", detail.over25Pct),
                topExactScore = detail.exactScores.firstOrNull()?.score.orEmpty(),
                exactScoresJson = gson.toJson(detail.exactScores),
                handicapSummaryText = detail.handicapSummaryText,
                halfTimeSummaryText = detail.halfTimeSummaryText,
                halfTimeHandicapText = detail.halfTimeHandicapText,
                indicatorsSummaryText = detail.indicatorsSummaryText,
                statsJson = statsJson,
                lineupsAbsencesJson = lineupsAbsencesJson,
                h2hJson = h2hJson,
                detailJson = gson.toJson(detail),
                updatedAtMs = now
            )
            dao.upsertAnalysis(entity)

            val existingMatch = dao.getMatchById(matchId)
            if (existingMatch != null) {
                dao.upsertMatch(
                    existingMatch.copy(
                        statsJson = statsJson ?: existingMatch.statsJson,
                        lineupsAbsencesJson = lineupsAbsencesJson ?: existingMatch.lineupsAbsencesJson,
                        h2hJson = h2hJson ?: existingMatch.h2hJson,
                        updatedAtMs = now
                    )
                )
            }
            refreshSyncMetadata(
                lastSyncedGmt = detail.updatedAtUtc,
                serverTodayOuagaKey = "",
                source = detail.source.ifBlank { "Render" },
                lastError = null
            )
        } catch (_: Exception) {
        }
    }

    suspend fun loadAnalysisDetail(matchId: String): PronoRepository.MatchAnalysisDetail? {
        if (matchId.isBlank()) return null
        return try {
            val row = dao.getAnalysisByMatchId(matchId) ?: return null
            gson.fromJson(row.detailJson, PronoRepository.MatchAnalysisDetail::class.java)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveStandings(resp: PronoRepository.StandingsResponse) {
        if (resp.rows.isEmpty()) return
        try {
            val now = System.currentTimeMillis()
            val entities = ArrayList<StandingEntity>(resp.rows.size)
            val teamEntities = ArrayList<TeamEntity>(resp.rows.size)
            for (r in resp.rows) {
                val pos = r.get("position")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: continue
                val tId = r.get("teamId")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong ?: 0L
                val tName = r.get("teamName")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
                val sName = r.get("shortName")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: tName
                val logo = r.get("crest")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                val pg = r.get("playedGames")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
                val won = r.get("won")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
                val draw = r.get("draw")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
                val lost = r.get("lost")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
                val gf = r.get("goalsFor")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
                val ga = r.get("goalsAgainst")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
                val gd = r.get("goalDifference")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
                val pts = r.get("points")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
                val form = r.get("form")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: ""
                val stKey = "${resp.competitionCode}:${if (tId > 0L) tId.toString() else tName.trim().lowercase(Locale.US)}"

                entities.add(
                    StandingEntity(
                        standingKey = stKey,
                        competitionCode = resp.competitionCode,
                        competitionName = resp.competitionName,
                        seasonRange = resp.seasonRange,
                        currentMatchday = resp.currentMatchday,
                        position = pos,
                        teamId = tId,
                        teamName = tName,
                        shortName = sName,
                        logoUrl = logo,
                        playedGames = pg,
                        won = won,
                        draw = draw,
                        lost = lost,
                        goalsFor = gf,
                        goalsAgainst = ga,
                        goalDifference = gd,
                        points = pts,
                        form = form,
                        rowJson = r.toString(),
                        updatedAtMs = now
                    )
                )
                if (tName.isNotBlank()) {
                    teamEntities.add(
                        TeamEntity(
                            teamKey = teamKeyFor(tId, tName),
                            teamId = tId,
                            name = tName,
                            logoUrl = logo,
                            competitionName = resp.competitionName,
                            country = "",
                            updatedAtMs = now
                        )
                    )
                }
            }
            if (entities.isNotEmpty()) {
                dao.upsertStandings(entities)
            }
            if (teamEntities.isNotEmpty()) {
                dao.upsertTeams(teamEntities)
            }
            refreshSyncMetadata(
                lastSyncedGmt = "",
                serverTodayOuagaKey = "",
                source = "Render /api/standings",
                lastError = null
            )
        } catch (_: Exception) {
        }
    }

    suspend fun loadStandings(competitionCode: String): PronoRepository.StandingsResponse? {
        return try {
            val clean = competitionCode.trim().uppercase(Locale.US)
            val rows = dao.getStandingsByCompetition(clean)
            if (rows.isEmpty()) return null
            val parsedRows = rows.mapNotNull { r ->
                try {
                    val el = JsonParser.parseString(r.rowJson)
                    if (el.isJsonObject) el.asJsonObject else null
                } catch (_: Exception) {
                    null
                }
            }
            if (parsedRows.isEmpty()) return null
            val first = rows.first()
            PronoRepository.StandingsResponse(
                competitionCode = first.competitionCode,
                competitionName = first.competitionName,
                seasonRange = first.seasonRange,
                currentMatchday = first.currentMatchday,
                rows = parsedRows,
                errorMessage = "Données hors ligne (Room/SQLite)"
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun refreshSyncMetadata(
        lastSyncedGmt: String,
        serverTodayOuagaKey: String,
        source: String,
        lastError: String?
    ) {
        try {
            val prev = dao.getSyncMetadata()
            val upCount = dao.countMatches(false)
            val histCount = dao.countMatches(true)
            val teamsCount = dao.countTeams()
            val standingsCount = dao.countStandings()
            val analysesCount = dao.countAnalyses()
            dao.upsertSyncMetadata(
                SyncMetadataEntity(
                    syncKey = "global",
                    lastSyncMs = System.currentTimeMillis(),
                    lastSyncGmt = lastSyncedGmt.ifBlank { prev?.lastSyncGmt ?: "" },
                    upcomingCount = upCount,
                    historyCount = histCount,
                    teamsCount = teamsCount,
                    standingsCount = standingsCount,
                    analysesCount = analysesCount,
                    serverTodayOuagaKey = serverTodayOuagaKey.ifBlank { prev?.serverTodayOuagaKey ?: "" },
                    source = source.ifBlank { prev?.source ?: "Render" },
                    lastError = lastError
                )
            )
        } catch (_: Exception) {
        }
    }

    suspend fun getSummary(): ArchiveSummary {
        return try {
            val meta = dao.getSyncMetadata()
            ArchiveSummary(
                upcomingCount = dao.countMatches(false),
                historyCount = dao.countMatches(true),
                teamsCount = dao.countTeams(),
                standingsCount = dao.countStandings(),
                analysesCount = dao.countAnalyses(),
                lastSyncMs = meta?.lastSyncMs ?: 0L,
                lastSyncGmt = meta?.lastSyncGmt.orEmpty(),
                source = meta?.source ?: "Room/SQLite",
                lastError = meta?.lastError
            )
        } catch (e: Exception) {
            ArchiveSummary(0, 0, 0, 0, 0, 0L, "", "Room/SQLite", e.message)
        }
    }
}
