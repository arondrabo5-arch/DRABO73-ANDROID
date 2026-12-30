package com.drabo73.vip.pronos.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.drabo73.vip.pronos.data.model.BankrollBet
import com.drabo73.vip.pronos.data.model.MatchAnalysisEntity
import com.drabo73.vip.pronos.data.model.MatchEntity
import com.drabo73.vip.pronos.data.model.StandingEntity
import com.drabo73.vip.pronos.data.model.SyncMetadataEntity
import com.drabo73.vip.pronos.data.model.TeamEntity

@Database(
    entities = [
        BankrollBet::class,
        MatchEntity::class,
        TeamEntity::class,
        StandingEntity::class,
        MatchAnalysisEntity::class,
        SyncMetadataEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class DraboDatabase : RoomDatabase() {
    abstract fun bankrollDao(): BankrollDao
    abstract fun matchArchiveDao(): MatchArchiveDao

    companion object {
        @Volatile
        private var INSTANCE: DraboDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `cached_matches` (" +
                        "`matchId` TEXT NOT NULL, " +
                        "`isHistory` INTEGER NOT NULL, " +
                        "`competitionCode` TEXT NOT NULL, " +
                        "`competitionName` TEXT NOT NULL, " +
                        "`competitionEmblemUrl` TEXT, " +
                        "`dateKey` TEXT NOT NULL, " +
                        "`dateDisplay` TEXT NOT NULL, " +
                        "`kickoffTime` TEXT NOT NULL, " +
                        "`statusLabel` TEXT NOT NULL, " +
                        "`homeTeamId` INTEGER NOT NULL, " +
                        "`homeTeamName` TEXT NOT NULL, " +
                        "`homeLogoUrl` TEXT, " +
                        "`awayTeamId` INTEGER NOT NULL, " +
                        "`awayTeamName` TEXT NOT NULL, " +
                        "`awayLogoUrl` TEXT, " +
                        "`homeScoreFt` INTEGER, " +
                        "`awayScoreFt` INTEGER, " +
                        "`scoreText` TEXT NOT NULL, " +
                        "`halfTimeScoreText` TEXT NOT NULL, " +
                        "`pronosticSummary` TEXT NOT NULL, " +
                        "`prono1N2` TEXT NOT NULL, " +
                        "`pronoDoubleChance` TEXT NOT NULL, " +
                        "`pronoOverUnder` TEXT NOT NULL, " +
                        "`pronoBtts` TEXT NOT NULL, " +
                        "`pronoCorners` TEXT NOT NULL, " +
                        "`cornersAvailable` INTEGER NOT NULL, " +
                        "`confidencePercent` INTEGER NOT NULL, " +
                        "`ticketJson` TEXT NOT NULL, " +
                        "`statsJson` TEXT, " +
                        "`lineupsAbsencesJson` TEXT, " +
                        "`h2hJson` TEXT, " +
                        "`updatedAtMs` INTEGER NOT NULL, " +
                        "`lastSyncedGmt` TEXT NOT NULL, " +
                        "PRIMARY KEY(`matchId`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `cached_teams` (" +
                        "`teamKey` TEXT NOT NULL, " +
                        "`teamId` INTEGER NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`logoUrl` TEXT, " +
                        "`competitionName` TEXT NOT NULL, " +
                        "`country` TEXT NOT NULL, " +
                        "`updatedAtMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`teamKey`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `cached_standings` (" +
                        "`standingKey` TEXT NOT NULL, " +
                        "`competitionCode` TEXT NOT NULL, " +
                        "`competitionName` TEXT NOT NULL, " +
                        "`seasonRange` TEXT NOT NULL, " +
                        "`currentMatchday` INTEGER, " +
                        "`position` INTEGER NOT NULL, " +
                        "`teamId` INTEGER NOT NULL, " +
                        "`teamName` TEXT NOT NULL, " +
                        "`shortName` TEXT NOT NULL, " +
                        "`logoUrl` TEXT, " +
                        "`playedGames` INTEGER NOT NULL, " +
                        "`won` INTEGER NOT NULL, " +
                        "`draw` INTEGER NOT NULL, " +
                        "`lost` INTEGER NOT NULL, " +
                        "`goalsFor` INTEGER NOT NULL, " +
                        "`goalsAgainst` INTEGER NOT NULL, " +
                        "`goalDifference` INTEGER NOT NULL, " +
                        "`points` INTEGER NOT NULL, " +
                        "`form` TEXT NOT NULL, " +
                        "`rowJson` TEXT NOT NULL, " +
                        "`updatedAtMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`standingKey`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `cached_analyses` (" +
                        "`matchId` TEXT NOT NULL, " +
                        "`homeTeamName` TEXT NOT NULL, " +
                        "`awayTeamName` TEXT NOT NULL, " +
                        "`competitionName` TEXT NOT NULL, " +
                        "`decision` TEXT NOT NULL, " +
                        "`confidencePercent` INTEGER NOT NULL, " +
                        "`probHome` TEXT NOT NULL, " +
                        "`probDraw` TEXT NOT NULL, " +
                        "`probAway` TEXT NOT NULL, " +
                        "`expectedGoals` TEXT NOT NULL, " +
                        "`bttsYes` TEXT NOT NULL, " +
                        "`over25` TEXT NOT NULL, " +
                        "`topExactScore` TEXT NOT NULL, " +
                        "`exactScoresJson` TEXT NOT NULL, " +
                        "`handicapSummaryText` TEXT NOT NULL, " +
                        "`halfTimeSummaryText` TEXT NOT NULL, " +
                        "`halfTimeHandicapText` TEXT NOT NULL, " +
                        "`indicatorsSummaryText` TEXT NOT NULL, " +
                        "`statsJson` TEXT, " +
                        "`lineupsAbsencesJson` TEXT, " +
                        "`h2hJson` TEXT, " +
                        "`detailJson` TEXT NOT NULL, " +
                        "`updatedAtMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`matchId`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sync_metadata` (" +
                        "`syncKey` TEXT NOT NULL, " +
                        "`lastSyncMs` INTEGER NOT NULL, " +
                        "`lastSyncGmt` TEXT NOT NULL, " +
                        "`upcomingCount` INTEGER NOT NULL, " +
                        "`historyCount` INTEGER NOT NULL, " +
                        "`teamsCount` INTEGER NOT NULL, " +
                        "`standingsCount` INTEGER NOT NULL, " +
                        "`analysesCount` INTEGER NOT NULL, " +
                        "`serverTodayOuagaKey` TEXT NOT NULL, " +
                        "`source` TEXT NOT NULL, " +
                        "`lastError` TEXT, " +
                        "PRIMARY KEY(`syncKey`))"
                )
            }
        }

        fun getDatabase(context: Context): DraboDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    DraboDatabase::class.java,
                    "drabo73_database"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
