package com.drabo73.vip.pronos.data.model

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class MatchResultType(val code: String, val circleEmoji: String, val points: Int) {
    WIN("V", "🟢", 3),
    DRAW("N", "⚪", 1),
    LOSS("D", "🔴", 0);

    companion object {
        fun fromToken(token: String?): MatchResultType? {
            return when (token?.trim()?.uppercase()) {
                "V", "W", "WIN" -> WIN
                "N", "DRAW" -> DRAW
                "D", "L", "LOSS" -> LOSS
                else -> null
            }
        }
    }
}

enum class AdviceLevel(val label: String, val colorHex: String) {
    MATCH_SUR("MATCH SÛR 🔥", "#22C55E"),
    MATCH_A_BUTS("MATCH À BUTS ⚽", "#F59E0B"),
    A_EVITER("À ÉVITER ❌", "#EF4444"),
    DONNEES_INSUFFISANTES("DONNÉES INSUFFISANTES ⚠️", "#9CA3AF")
}

data class TeamFormSummary(
    val teamName: String,
    val results: List<MatchResultType>,
    val avgGoalsScored: Double,
    val avgGoalsConceded: Double,
    val over15MatchesCount: Int = 0,
    val over15RatePct: Int? = null,
    val venueMatchesCount: Int = 0,
    val venueWinsCount: Int = 0,
    val venueWinRatePct: Double? = null,
    val venueAvgGoalsScored: Double? = null,
    val venueAvgGoalsConceded: Double? = null
) {
    val matchesCount: Int
        get() = results.size

    val isComplete5: Boolean
        get() = results.size >= 5

    val formPoints: Int
        get() = results.take(5).sumOf { it.points }

    val maxPossiblePoints: Int
        get() = results.take(5).size * 3

    fun toCircles(): String {
        if (results.isEmpty()) return "Aucun match terminé"
        return results.take(5).joinToString("") { it.circleEmoji }
    }
}

data class MatchAnalysis(
    val matchId: String,
    val homeTeamName: String,
    val awayTeamName: String,
    val homeForm: TeamFormSummary,
    val awayForm: TeamFormSummary,
    val formPointsDiff: Int,
    val confidenceScore: Int,
    val advice: AdviceLevel,
    val hasSufficientData: Boolean,
    val isComplete5History: Boolean,
    val hasMissingVenueStats: Boolean,
    val homeWinRateAtHomePct: Double?,
    val awayWinRateAwayPct: Double?,
    val awayStrongSignal: Boolean,
    val over15Signal: Boolean,
    val over15RealRatePct: Int?,
    val isDangerousMatch: Boolean,
    val isHeuristicScoreOnly: Boolean = true,
    val source: String = "football-data.org V4",
    val computedAtUtc: String = "",
    val scoreBreakdown: List<String>,
    val disclaimer: String = "Indice analytique heuristique (0–100) basé sur les matchs FINISHED football-data.org v4, jamais une probabilité réelle ni une garantie."
) {
    val adviceText: String
        get() = advice.label

    val adviceColorHex: String
        get() = advice.colorHex
}

object MatchAnalysisCalculator {

    private val trailingResultRegex = Regex("\\(([VNDWL])\\)\\s*$")

    fun parseResults(
        formResults: List<String> = emptyList(),
        formString: String? = null,
        recentResults: List<String> = emptyList()
    ): List<MatchResultType> {
        if (formResults.isNotEmpty()) {
            val mapped = formResults.mapNotNull { MatchResultType.fromToken(it) }
            if (mapped.isNotEmpty()) return mapped.take(5)
        }

        if (!formString.isNullOrBlank() && !formString.contains("Indisponible", ignoreCase = true)) {
            val tokens = formString.split("-", " ", ",").filter { it.isNotBlank() }
            val mapped = tokens.mapNotNull { MatchResultType.fromToken(it) }
            if (mapped.isNotEmpty()) return mapped.take(5)
        }

        if (recentResults.isNotEmpty()) {
            val parsed = recentResults.mapNotNull { line ->
                val match = trailingResultRegex.find(line.trim())
                MatchResultType.fromToken(match?.groupValues?.getOrNull(1))
            }
            if (parsed.isNotEmpty()) return parsed.take(5)
        }

        return emptyList()
    }

    fun analyze(
        matchId: String,
        homeForm: TeamFormSummary,
        awayForm: TeamFormSummary
    ): MatchAnalysis {
        val diff = homeForm.formPoints - awayForm.formPoints
        val absDiff = abs(diff)
        val hasEnough = homeForm.matchesCount >= 2 && awayForm.matchesCount >= 2
        val isComplete5 = homeForm.matchesCount >= 5 && awayForm.matchesCount >= 5
        val missingVenue = homeForm.venueWinRatePct == null || awayForm.venueWinRatePct == null

        val over15Rates = listOfNotNull(homeForm.over15RatePct, awayForm.over15RatePct)
        val realOver15RateAvg = if (over15Rates.isNotEmpty()) {
            over15Rates.average().roundToInt()
        } else null

        if (!hasEnough) {
            return MatchAnalysis(
                matchId = matchId,
                homeTeamName = homeForm.teamName,
                awayTeamName = awayForm.teamName,
                homeForm = homeForm,
                awayForm = awayForm,
                formPointsDiff = diff,
                confidenceScore = 0,
                advice = AdviceLevel.DONNEES_INSUFFISANTES,
                hasSufficientData = false,
                isComplete5History = false,
                hasMissingVenueStats = true,
                homeWinRateAtHomePct = homeForm.venueWinRatePct,
                awayWinRateAwayPct = awayForm.venueWinRatePct,
                awayStrongSignal = false,
                over15Signal = false,
                over15RealRatePct = realOver15RateAvg,
                isDangerousMatch = false,
                scoreBreakdown = listOf(
                    "Données insuffisantes (${homeForm.matchesCount}/5M Dom • ${awayForm.matchesCount}/5M Ext terminés réels) : aucune statistique ni score inventé."
                )
            )
        }

        var score = 50
        val breakdown = mutableListOf<String>()

        if (diff >= 6) {
            score += 30
            breakdown.add("+30 pts : Domicile +${diff} pts de forme (${homeForm.formPoints} vs ${awayForm.formPoints})")
        }

        if (homeForm.venueWinRatePct != null) {
            if (homeForm.venueWinRatePct > 60.0) {
                score += 20
                breakdown.add("+20 pts : Domicile gagne ${homeForm.venueWinRatePct.roundToInt()}% chez lui (> 60%)")
            } else {
                breakdown.add("ℹ️ Domicile : ${homeForm.venueWinRatePct.roundToInt()}% de victoires chez lui (${homeForm.venueWinsCount}/${homeForm.venueMatchesCount})")
            }
        } else {
            breakdown.add("ℹ️ % victoire domicile indisponible (0 match terminé à domicile)")
        }

        var awayStrongSignal = false
        val awayWinPct = awayForm.venueWinRatePct
        if (awayWinPct != null && awayForm.venueMatchesCount >= 1) {
            val awayPctInt = awayWinPct.roundToInt()
            if (awayWinPct > 60.0) {
                awayStrongSignal = true
                if (-diff >= 6) {
                    score += 20
                    breakdown.add("+20 pts : Extérieur dominant (+${-diff} pts forme) et gagne ${awayPctInt}% dehors (> 60%)")
                } else {
                    score -= 15
                    breakdown.add("-15 pts : Visiteur dangereux à l'extérieur (${awayPctInt}% victoires dehors sur ${awayForm.venueMatchesCount}M)")
                }
            } else if (awayWinPct <= 25.0 && awayForm.venueMatchesCount >= 2) {
                score += 10
                breakdown.add("+10 pts : Extérieur fragile hors de ses bases (${awayPctInt}% victoires sur ${awayForm.venueMatchesCount}M)")
            } else {
                breakdown.add("ℹ️ Extérieur : ${awayPctInt}% de victoires dehors (${awayForm.venueWinsCount}/${awayForm.venueMatchesCount})")
            }
        } else {
            breakdown.add("ℹ️ % victoire extérieur indisponible (0 match terminé à l'extérieur)")
        }

        val bothAvgScoredOver15 = homeForm.avgGoalsScored > 1.5 && awayForm.avgGoalsScored > 1.5
        val homeTotalAvg = homeForm.avgGoalsScored + homeForm.avgGoalsConceded
        val awayTotalAvg = awayForm.avgGoalsScored + awayForm.avgGoalsConceded
        val combinedTotalAvg = (homeTotalAvg + awayTotalAvg) / 2.0
        val realRateSupportsOver15 = realOver15RateAvg == null || realOver15RateAvg >= 50

        val over15 = when {
            bothAvgScoredOver15 && realRateSupportsOver15 -> {
                score += 20
                val rateLabel = realOver15RateAvg?.let { " (${it}% des 5M à +1.5)" } ?: ""
                breakdown.add("+20 pts : + de 1.5 buts/m marqués des 2 côtés${rateLabel} → Signal Plus de 1.5 buts")
                true
            }
            bothAvgScoredOver15 && !realRateSupportsOver15 -> {
                breakdown.add("⚠️ Signal Plus de 1.5 buts écarté : moyenne faussée par un écart isolé (${realOver15RateAvg}% matchs à +1.5)")
                false
            }
            combinedTotalAvg >= 2.2 && (realOver15RateAvg == null || realOver15RateAvg >= 60) -> {
                score += 15
                val rateLabel = realOver15RateAvg?.let { " • ${it}% réels à +1.5" } ?: ""
                breakdown.add("+15 pts : Moy. cumulée ${String.format(Locale.US, "%.2f", combinedTotalAvg)} buts/m${rateLabel} → Signal Plus de 1.5 buts")
                true
            }
            else -> false
        }

        val dangerous = absDiff in 0..2
        if (dangerous) {
            score -= 30
            breakdown.add("-30 pts : Écart de forme faible (${absDiff} pt) → Match DANGEREUX")
        }

        if (!isComplete5) {
            breakdown.add("⚠️ Échantillon partiel : Dom ${homeForm.matchesCount}/5M • Ext ${awayForm.matchesCount}/5M réels")
        }

        val finalScore = score.coerceIn(0, 100)
        val advice = when {
            finalScore > 75 -> AdviceLevel.MATCH_SUR
            finalScore >= 50 -> AdviceLevel.MATCH_A_BUTS
            else -> AdviceLevel.A_EVITER
        }

        return MatchAnalysis(
            matchId = matchId,
            homeTeamName = homeForm.teamName,
            awayTeamName = awayForm.teamName,
            homeForm = homeForm,
            awayForm = awayForm,
            formPointsDiff = diff,
            confidenceScore = finalScore,
            advice = advice,
            hasSufficientData = true,
            isComplete5History = isComplete5,
            hasMissingVenueStats = missingVenue,
            homeWinRateAtHomePct = homeForm.venueWinRatePct,
            awayWinRateAwayPct = awayForm.venueWinRatePct,
            awayStrongSignal = awayStrongSignal,
            over15Signal = over15,
            over15RealRatePct = realOver15RateAvg,
            isDangerousMatch = dangerous,
            isHeuristicScoreOnly = true,
            scoreBreakdown = breakdown
        )
    }
}
