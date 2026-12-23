package com.drabo73.vip.pronos.data.model

data class SubMatch(
    val id: String,
    val league: String,
    val homeTeam: String,
    val awayTeam: String,
    val prediction: String,
    val odds: Double
) {
    val matchName: String
        get() = "$homeTeam vs $awayTeam"
}
