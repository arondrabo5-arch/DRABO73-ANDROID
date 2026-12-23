package com.drabo73.vip.pronos.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "bankroll_bets")
data class BankrollBet(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val selection: String,
    val odds: Double,
    val stake: Double,
    val status: String, // PENDING, WON, LOST
    val dateTimestamp: Long = System.currentTimeMillis()
) {
    val potentialReturn: Double
        get() = stake * odds

    val netProfit: Double
        get() = when (status) {
            "WON" -> (stake * odds) - stake
            "LOST" -> -stake
            else -> 0.0
        }
}
