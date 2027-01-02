package com.drabo73.vip.pronos.data.model

data class ExactScorePair(
    val home: Int?,
    val away: Int?
) {
    fun label(): String = if (home != null && away != null) "$home - $away" else "INDISPONIBLE"
}

data class ExactScoreCandidate(
    val score: String,
    val homeGoals: Int,
    val awayGoals: Int,
    val probabilityPct: Double,
    val label: String
)

data class ExactScoreEvaluation(
    val evaluated: Boolean,
    val actualScoreLabel: String,
    val actualHalfTimeLabel: String,
    val actualOutcome1N2: String,
    val predictedOutcome1N2: String?,
    val outcome1N2Hit: Boolean?,
    val top1PredictedScore: String?,
    val exactTop1Hit: Boolean,
    val exactTop3Hit: Boolean,
    val exactTop5Hit: Boolean,
    val exactTop10Hit: Boolean,
    val exactRank: Int?,
    val verdictBadge: String
)

data class ExactScoreMatchItem(
    val matchId: String,
    val utcDate: String?,
    val status: String,
    val isLive: Boolean,
    val isFinished: Boolean,
    val competitionName: String?,
    val homeTeamName: String,
    val homeCrestUrl: String?,
    val awayTeamName: String,
    val awayCrestUrl: String?,
    val fullTime: ExactScorePair,
    val halfTime: ExactScorePair,
    val predictedTop1Score: String?,
    val predictedTop1Pct: Double?,
    val evaluation: ExactScoreEvaluation?
)

data class ExactScoreComparisonMetrics(
    val totalTracked: Int,
    val totalEvaluated: Int,
    val pendingCount: Int,
    val top1Hits: Int,
    val top1RatePct: Double?,
    val top3Hits: Int,
    val top3RatePct: Double?,
    val top5Hits: Int,
    val top5RatePct: Double?,
    val top10Hits: Int,
    val top10RatePct: Double?,
    val outcome1N2Hits: Int,
    val outcome1N2RatePct: Double?,
    val bttsRatePct: Double?,
    val over25RatePct: Double?,
    val halfTimeTop1Hits: Int,
    val halfTimeTop1Evaluated: Int,
    val halfTimeTop1RatePct: Double?
)

data class ExactScoreBoard(
    val liveMatches: List<ExactScoreMatchItem>,
    val todayMatches: List<ExactScoreMatchItem>,
    val recentFinished: List<ExactScoreMatchItem>,
    val metrics: ExactScoreComparisonMetrics?,
    val warnings: List<String>,
    val usedFallback: Boolean
)

data class ExactScoreTrackedRecord(
    val matchId: String,
    val matchName: String,
    val competitionName: String?,
    val predictedTop1Score: String?,
    val predictedTop1Pct: Double?,
    val officialFullTimeLabel: String,
    val officialHalfTimeLabel: String,
    val evaluation: ExactScoreEvaluation?
)

data class ExactScoreComparisonsPayload(
    val records: List<ExactScoreTrackedRecord>,
    val metrics: ExactScoreComparisonMetrics?
)

data class ExactScoreProbs1N2(
    val homeWinPct: Double,
    val drawPct: Double,
    val awayWinPct: Double
)

data class ExactScoreDetail(
    val matchId: String,
    val matchName: String,
    val competitionName: String?,
    val status: String,
    val isLive: Boolean,
    val isFinished: Boolean,
    val fullTime: ExactScorePair,
    val halfTime: ExactScorePair,
    val predictionAvailable: Boolean,
    val method: String,
    val lambdaHome: Double?,
    val lambdaAway: Double?,
    val expectedTotalGoals: Double?,
    val topScores: List<ExactScoreCandidate>,
    val probabilities1N2: ExactScoreProbs1N2?,
    val bttsYesPct: Double?,
    val bttsNoPct: Double?,
    val halfTimeAvailable: Boolean,
    val halfTimeTopScores: List<ExactScoreCandidate>,
    val halfTimeNote: String,
    val evaluation: ExactScoreEvaluation?,
    val disclaimer: String
)

data class ExactScoreApiResult<T>(
    val success: Boolean,
    val data: T? = null,
    val errorMessage: String? = null
)
