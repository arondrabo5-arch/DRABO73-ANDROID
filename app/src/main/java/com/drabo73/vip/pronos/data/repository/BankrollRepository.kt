package com.drabo73.vip.pronos.data.repository

import com.drabo73.vip.pronos.data.local.BankrollDao
import com.drabo73.vip.pronos.data.model.BankrollBet
import kotlinx.coroutines.flow.Flow

class BankrollRepository(private val bankrollDao: BankrollDao) {

    val allBets: Flow<List<BankrollBet>> = bankrollDao.getAllBets()
    val totalProfit: Flow<Double?> = bankrollDao.getTotalProfit()

    suspend fun insert(bet: BankrollBet): Long = bankrollDao.insertBet(bet)
    suspend fun update(bet: BankrollBet) = bankrollDao.updateBet(bet)
    suspend fun delete(bet: BankrollBet) = bankrollDao.deleteBet(bet)
}
