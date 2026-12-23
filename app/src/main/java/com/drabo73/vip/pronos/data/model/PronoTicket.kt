package com.drabo73.vip.pronos.data.model

data class PronoTicket(
    val id: String,
    val title: String,
    val category: TicketCategory,
    val dateDisplay: String,
    val totalOdds: Double,
    val confidencePercent: Int,
    val isVipOnly: Boolean,
    val matches: List<SubMatch>,
    val status: BetStatus = BetStatus.PENDING,
    val hasAnalysis5m: Boolean = false,
    val dateKey: String = "",
    val kickoffTime: String = "",
    val competitionName: String = "",
    val competitionEmblemUrl: String? = null,
    val homeTeamName: String = "",
    val awayTeamName: String = "",
    val homeCrestUrl: String? = null,
    val awayCrestUrl: String? = null,
    val scoreText: String = "VS",
    val statusLabel: String = "",
    val pronosticSummary: String = "",
    val matchAnalysis: MatchAnalysis? = null,
    val cornersAvailable: Boolean = false
)
