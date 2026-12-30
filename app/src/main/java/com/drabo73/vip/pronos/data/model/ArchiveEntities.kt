package com.drabo73.vip.pronos.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "cached_matches")
data class MatchEntity(
    @PrimaryKey
    val matchId: String,
    val isHistory: Boolean,
    val competitionCode: String,
    val competitionName: String,
    val competitionEmblemUrl: String?,
    val dateKey: String,
    val dateDisplay: String,
    val kickoffTime: String,
    val statusLabel: String,
    val homeTeamId: Long,
    val homeTeamName: String,
    val homeLogoUrl: String?,
    val awayTeamId: Long,
    val awayTeamName: String,
    val awayLogoUrl: String?,
    val homeScoreFt: Int?,
    val awayScoreFt: Int?,
    val scoreText: String,
    val halfTimeScoreText: String,
    val pronosticSummary: String,
    val prono1N2: String,
    val pronoDoubleChance: String,
    val pronoOverUnder: String,
    val pronoBtts: String,
    val pronoCorners: String,
    val cornersAvailable: Boolean,
    val confidencePercent: Int,
    val ticketJson: String,
    val statsJson: String?,
    val lineupsAbsencesJson: String?,
    val h2hJson: String?,
    val updatedAtMs: Long,
    val lastSyncedGmt: String
)

@Entity(tableName = "cached_teams")
data class TeamEntity(
    @PrimaryKey
    val teamKey: String,
    val teamId: Long,
    val name: String,
    val logoUrl: String?,
    val competitionName: String,
    val country: String,
    val updatedAtMs: Long
)

@Entity(tableName = "cached_standings")
data class StandingEntity(
    @PrimaryKey
    val standingKey: String,
    val competitionCode: String,
    val competitionName: String,
    val seasonRange: String,
    val currentMatchday: Int?,
    val position: Int,
    val teamId: Long,
    val teamName: String,
    val shortName: String,
    val logoUrl: String?,
    val playedGames: Int,
    val won: Int,
    val draw: Int,
    val lost: Int,
    val goalsFor: Int,
    val goalsAgainst: Int,
    val goalDifference: Int,
    val points: Int,
    val form: String,
    val rowJson: String,
    val updatedAtMs: Long
)

@Entity(tableName = "cached_analyses")
data class MatchAnalysisEntity(
    @PrimaryKey
    val matchId: String,
    val homeTeamName: String,
    val awayTeamName: String,
    val competitionName: String,
    val decision: String,
    val confidencePercent: Int,
    val probHome: String,
    val probDraw: String,
    val probAway: String,
    val expectedGoals: String,
    val bttsYes: String,
    val over25: String,
    val topExactScore: String,
    val exactScoresJson: String,
    val handicapSummaryText: String,
    val halfTimeSummaryText: String,
    val halfTimeHandicapText: String,
    val indicatorsSummaryText: String,
    val statsJson: String?,
    val lineupsAbsencesJson: String?,
    val h2hJson: String?,
    val detailJson: String,
    val updatedAtMs: Long
)

@Entity(tableName = "sync_metadata")
data class SyncMetadataEntity(
    @PrimaryKey
    val syncKey: String,
    val lastSyncMs: Long,
    val lastSyncGmt: String,
    val upcomingCount: Int,
    val historyCount: Int,
    val teamsCount: Int,
    val standingsCount: Int,
    val analysesCount: Int,
    val serverTodayOuagaKey: String,
    val source: String,
    val lastError: String?
)
