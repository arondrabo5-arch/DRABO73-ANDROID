package com.drabo73.vip.pronos.data.model

data class IntelSourceSummary(
    val section: String,
    val sourceKind: String,
    val sourceLabel: String,
    val updatedAtUtc: String?
)

data class IntelStanding(
    val position: Int?,
    val points: Int?,
    val playedGames: Int?,
    val won: Int?,
    val draw: Int?,
    val lost: Int?,
    val goalsFor: Int?,
    val goalsAgainst: Int?,
    val goalDifference: Int?,
    val form: String?,
    val competitionCode: String?,
    val competitionName: String?,
    val sourceKind: String,
    val sourceLabel: String,
    val updatedAtUtc: String?
)

data class IntelMatchItem(
    val id: String,
    val dateUtc: String?,
    val competition: String?,
    val opponentName: String,
    val venue: String,
    val teamGoals: Int?,
    val opponentGoals: Int?,
    val result: String?,
    val sourceKind: String,
    val sourceLabel: String
)

data class IntelSplitStats(
    val played: Int?,
    val wins: Int?,
    val draws: Int?,
    val losses: Int?,
    val goalsFor: Int?,
    val goalsAgainst: Int?,
    val avgGoalsFor: Double?,
    val avgGoalsAgainst: Double?,
    val cleanSheets: Int?,
    val failedToScore: Int?,
    val bttsPct: Double?,
    val over25Pct: Double?,
    val winRatePct: Double?,
    val pointsPerGame: Double?
)

data class IntelOffensiveMetrics(
    val avgGoalsFor: Double?,
    val scoringFrequencyPct: Double?,
    val over15ForPct: Double?,
    val goalsStdDev: Double?,
    val strengthIndex: Double?,
    val sourceKind: String
)

data class IntelDefensiveMetrics(
    val avgGoalsAgainst: Double?,
    val cleanSheetPct: Double?,
    val conceding2PlusPct: Double?,
    val goalsAgainstStdDev: Double?,
    val strengthIndex: Double?,
    val sourceKind: String
)

data class IntelFormTrend(
    val letters: List<String>,
    val weightedScorePct: Double?,
    val sampleSize: Int,
    val sourceKind: String
)

data class IntelManualOverride(
    val notes: String?,
    val injuries: String?,
    val coachContext: String?,
    val updatedAtUtc: String?
)

data class TeamIntelProfile(
    val key: String,
    val teamId: Long?,
    val teamName: String,
    val shortName: String?,
    val crestUrl: String?,
    val competitionCode: String?,
    val competitionName: String?,
    val dataAvailability: String,
    val hasAutoData: Boolean,
    val hasManualData: Boolean,
    val sourcesSummary: List<IntelSourceSummary>,
    val standing: IntelStanding?,
    val recentMatches: List<IntelMatchItem>,
    val overallStats: IntelSplitStats?,
    val homeStats: IntelSplitStats?,
    val awayStats: IntelSplitStats?,
    val offensiveMetrics: IntelOffensiveMetrics?,
    val defensiveMetrics: IntelDefensiveMetrics?,
    val formTrend: IntelFormTrend?,
    val regularityScorePct: Double?,
    val manualOverride: IntelManualOverride?,
    val updatedAtUtc: String?
)

data class IntelH2HItem(
    val id: String,
    val dateUtc: String?,
    val competition: String?,
    val homeTeam: String,
    val awayTeam: String,
    val homeGoals: Int?,
    val awayGoals: Int?,
    val sourceKind: String,
    val sourceLabel: String
)

data class IntelH2HSummary(
    val totalMatches: Int,
    val homeWins: Int,
    val draws: Int,
    val awayWins: Int,
    val avgTotalGoals: Double?,
    val bttsPct: Double?,
    val over25Pct: Double?,
    val sourceKind: String,
    val matches: List<IntelH2HItem>
)

data class IntelComparisonMetrics(
    val homeAttackRating: Double?,
    val awayAttackRating: Double?,
    val homeDefenseRating: Double?,
    val awayDefenseRating: Double?,
    val homeFormPct: Double?,
    val awayFormPct: Double?,
    val homeRegularityPct: Double?,
    val awayRegularityPct: Double?,
    val homeAdvantageFactor: Double?,
    val homeAdvantageNote: String?
)

data class IntelOverUnderLine(
    val line: Double,
    val overPct: Double?,
    val underPct: Double?
)

data class IntelExactScore(
    val score: String,
    val probabilityPct: Double?
)

data class IntelPredictions(
    val available: Boolean,
    val modelMethod: String?,
    val expectedHomeGoals: Double?,
    val expectedAwayGoals: Double?,
    val expectedTotalGoals: Double?,
    val homeWinPct: Double?,
    val drawPct: Double?,
    val awayWinPct: Double?,
    val dc1XPct: Double?,
    val dcX2Pct: Double?,
    val dc12Pct: Double?,
    val dcBestChoice: String?,
    val dcBestPct: Double?,
    val overUnderLines: List<IntelOverUnderLine>,
    val bttsYesPct: Double?,
    val bttsNoPct: Double?,
    val exactScores: List<IntelExactScore>,
    val recommendedPick: String?,
    val recommendedPickPct: Double?,
    val riskLevel: String?,
    val verdict: String?,
    val riskFlags: List<String>,
    val justifications: List<String>
)

data class IntelEngineIntegration(
    val connected: Boolean,
    val dataMix: String,
    val autoFieldsCount: Int,
    val manualFieldsCount: Int,
    val adjustedLambdaHome: Double?,
    val adjustedLambdaAway: Double?,
    val note: String?
)

data class TeamIntelComparison(
    val available: Boolean,
    val insufficientData: Boolean,
    val reason: String?,
    val generatedAtUtc: String?,
    val competitionCode: String?,
    val competitionName: String?,
    val homeTeam: TeamIntelProfile,
    val awayTeam: TeamIntelProfile,
    val h2h: IntelH2HSummary,
    val comparison: IntelComparisonMetrics?,
    val predictions: IntelPredictions?,
    val engineIntegration: IntelEngineIntegration?,
    val disclaimer: String,
    val warnings: List<String>,
    val usedFallbackEndpoint: Boolean = false
)

data class TeamIntelSearchOption(
    val id: Long?,
    val key: String,
    val name: String,
    val shortName: String?,
    val crestUrl: String?,
    val competitionCode: String?,
    val competitionName: String?,
    val sourceKind: String
)

data class TeamIntelApiResult<T>(
    val success: Boolean,
    val data: T? = null,
    val errorMessage: String? = null,
    val retryAfterSeconds: Int = 0
)

object TeamIntelCompetitionHelper {
    val supportedCompetitions: List<Pair<String, String>> = listOf(
        "" to "Auto (détection)",
        "PL" to "Premier League (ENG)",
        "FL1" to "Ligue 1 (FRA)",
        "PD" to "LaLiga (ESP)",
        "SA" to "Serie A (ITA)",
        "BL1" to "Bundesliga (GER)",
        "PPL" to "Primeira Liga (POR)",
        "DED" to "Eredivisie (NED)",
        "ELC" to "Championship (ENG)",
        "CL" to "UEFA Champions League",
        "BSA" to "Brasileirão (BRA)",
        "CLI" to "Copa Libertadores"
    )

    fun fromName(name: String?): String? {
        val raw = name?.trim()?.lowercase().orEmpty()
        if (raw.isBlank()) return null
        return when {
            raw.contains("premier league") -> "PL"
            raw.contains("ligue 1") -> "FL1"
            raw.contains("laliga") || raw.contains("la liga") || raw.contains("primera division") -> "PD"
            raw.contains("serie a") -> "SA"
            raw.contains("bundesliga") -> "BL1"
            raw.contains("primeira liga") -> "PPL"
            raw.contains("eredivisie") -> "DED"
            raw.contains("championship") -> "ELC"
            raw.contains("champions league") || raw == "ucl" -> "CL"
            raw.contains("libertadores") -> "CLI"
            raw.contains("brasileir") -> "BSA"
            else -> null
        }
    }

    fun sourceBadgeText(sourceKind: String?): String {
        return when (sourceKind?.trim()?.uppercase()) {
            "AUTO" -> "AUTO"
            "MANUAL", "MANUEL" -> "MANUEL"
            "HYBRID", "AUTO+MANUAL", "MIXTE" -> "AUTO+MANUEL"
            else -> "INDISPONIBLE"
        }
    }

    fun formatDateShort(dateUtc: String?): String {
        if (dateUtc.isNullOrBlank()) return "Date inconnue"
        return if (dateUtc.length >= 10) dateUtc.substring(0, 10) else dateUtc
    }
}

data class TeamIntelOcrExtraction(
    val isFootballMatch: Boolean,
    val homeTeam: String?,
    val awayTeam: String?,
    val competition: String?,
    val competitionCodeHint: String?,
    val visibleScore: String?,
    val certainty: String,
    val confidencePct: Int,
    val warnings: List<String>,
    val model: String?,
    val fromCache: Boolean
)
