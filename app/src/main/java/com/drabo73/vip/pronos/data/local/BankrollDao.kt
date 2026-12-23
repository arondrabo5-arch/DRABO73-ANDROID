package com.drabo73.vip.pronos.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.drabo73.vip.pronos.data.model.BankrollBet
import kotlinx.coroutines.flow.Flow

@Dao
interface BankrollDao {
    @Query("SELECT * FROM bankroll_bets ORDER BY dateTimestamp DESC")
    fun getAllBets(): Flow<List<BankrollBet>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBet(bet: BankrollBet): Long

    @Update
    suspend fun updateBet(bet: BankrollBet)

    @Delete
    suspend fun deleteBet(bet: BankrollBet)

    @Query("SELECT SUM(CASE WHEN status = 'WON' THEN (stake * odds - stake) WHEN status = 'LOST' THEN -stake ELSE 0 END) FROM bankroll_bets")
    fun getTotalProfit(): Flow<Double?>
}
