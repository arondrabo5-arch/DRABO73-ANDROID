package com.drabo73.vip.pronos.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.drabo73.vip.pronos.data.model.MatchAnalysisEntity
import com.drabo73.vip.pronos.data.model.MatchEntity
import com.drabo73.vip.pronos.data.model.StandingEntity
import com.drabo73.vip.pronos.data.model.SyncMetadataEntity
import com.drabo73.vip.pronos.data.model.TeamEntity

@Dao
interface MatchArchiveDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMatches(items: List<MatchEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMatch(item: MatchEntity)

    @Query("SELECT * FROM cached_matches WHERE isHistory = 0 ORDER BY dateKey ASC, kickoffTime ASC, matchId ASC")
    suspend fun getAllUpcomingMatches(): List<MatchEntity>

    @Query("SELECT * FROM cached_matches WHERE isHistory = 1 ORDER BY dateKey DESC, kickoffTime DESC, matchId DESC")
    suspend fun getAllHistoryMatches(): List<MatchEntity>

    @Query("SELECT * FROM cached_matches WHERE matchId = :matchId LIMIT 1")
    suspend fun getMatchById(matchId: String): MatchEntity?

    @Query("SELECT COUNT(*) FROM cached_matches WHERE isHistory = :isHistory")
    suspend fun countMatches(isHistory: Boolean): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTeams(items: List<TeamEntity>)

    @Query("SELECT * FROM cached_teams ORDER BY name ASC")
    suspend fun getAllTeams(): List<TeamEntity>

    @Query("SELECT COUNT(*) FROM cached_teams")
    suspend fun countTeams(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStandings(items: List<StandingEntity>)

    @Query("SELECT * FROM cached_standings WHERE competitionCode = :code ORDER BY position ASC")
    suspend fun getStandingsByCompetition(code: String): List<StandingEntity>

    @Query("SELECT COUNT(*) FROM cached_standings")
    suspend fun countStandings(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnalysis(item: MatchAnalysisEntity)

    @Query("SELECT * FROM cached_analyses WHERE matchId = :matchId LIMIT 1")
    suspend fun getAnalysisByMatchId(matchId: String): MatchAnalysisEntity?

    @Query("SELECT * FROM cached_analyses ORDER BY updatedAtMs DESC")
    suspend fun getAllAnalyses(): List<MatchAnalysisEntity>

    @Query("SELECT COUNT(*) FROM cached_analyses")
    suspend fun countAnalyses(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncMetadata(meta: SyncMetadataEntity)

    @Query("SELECT * FROM sync_metadata WHERE syncKey = :key LIMIT 1")
    suspend fun getSyncMetadata(key: String = "global"): SyncMetadataEntity?
}
