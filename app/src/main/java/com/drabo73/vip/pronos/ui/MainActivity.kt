package com.drabo73.vip.pronos.ui

import androidx.appcompat.app.AlertDialog
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.drabo73.vip.pronos.Drabo73Application
import com.drabo73.vip.pronos.R
import com.drabo73.vip.pronos.data.repository.BankrollRepository
import com.drabo73.vip.pronos.data.repository.PronoRepository
import com.drabo73.vip.pronos.databinding.ActivityMainBinding
import com.drabo73.vip.pronos.ui.bankroll.BankrollFragment
import com.drabo73.vip.pronos.ui.history.HistoryFragment
import com.drabo73.vip.pronos.ui.pronos.PronosFragment
import com.drabo73.vip.pronos.ui.support.SupportFragment
import androidx.fragment.app.FragmentManager
import com.drabo73.vip.pronos.ui.exactscores.ExactScoresFragment
import com.drabo73.vip.pronos.ui.teamintel.TeamIntelligenceFragment
import com.drabo73.vip.pronos.ui.vip.VipFragment
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastAutoSyncTriggerMs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        updateVipBadge()
        observeSoldeHeader()

        binding.tvHeaderVipBadge.setOnClickListener {
            navigateToVip()
        }

        binding.tvHeaderSolde.setOnClickListener {
            loadFragment(BankrollFragment())
        }

        binding.btnHeaderMenu.setOnClickListener {
            openDraboMenuDialog()
        }

        val prefs = Drabo73Application.instance.preferencesManager
        val storedOwnerToken = prefs.ownerSessionToken
        if (!storedOwnerToken.isNullOrBlank()) {
            lifecycleScope.launch {
                val check = PronoRepository().verifyStoredOwnerSession(storedOwnerToken)
                if (check.valid) {
                    prefs.activateVerifiedOwnerSession(
                        token = storedOwnerToken,
                        email = check.ownerEmail ?: com.drabo73.vip.pronos.util.Constants.OWNER_EMAIL
                    )
                    updateVipBadge()
                    val current = supportFragmentManager.findFragmentById(R.id.nav_host_fragment)
                    if (current is PronosFragment) {
                        current.refreshAccessUi()
                    } else if (current is VipFragment) {
                        current.refreshAccessUi()
                    }
                } else if (check.explicitRejected) {
                    prefs.revokeVip()
                    updateVipBadge()
                    val current = supportFragmentManager.findFragmentById(R.id.nav_host_fragment)
                    if (current is PronosFragment) {
                        current.refreshAccessUi()
                    } else if (current is VipFragment) {
                        current.refreshAccessUi()
                    }
                }
            }
        }

        if (savedInstanceState == null) {
            loadFragment(PronosFragment.newInstance(PronosFragment.MODE_HOME))
        }

        triggerBackgroundArchiveSync(force = false)

        binding.bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.navigation_home -> {
                    loadFragment(PronosFragment.newInstance(PronosFragment.MODE_HOME))
                    true
                }
                R.id.navigation_football -> {
                    loadFragment(PronosFragment.newInstance(PronosFragment.MODE_FOOTBALL))
                    true
                }
                R.id.navigation_analyses -> {
                    loadFragment(PronosFragment.newInstance(PronosFragment.MODE_ANALYSES))
                    true
                }
                R.id.navigation_vip -> {
                    loadFragment(VipFragment())
                    true
                }
                R.id.navigation_combines -> {
                    loadFragment(PronosFragment.newInstance(PronosFragment.MODE_COMBINES))
                    true
                }
                else -> false
            }
        }
    }

    private fun observeSoldeHeader() {
        val bankrollRepo = BankrollRepository(Drabo73Application.instance.database.bankrollDao())
        lifecycleScope.launch {
            bankrollRepo.allBets.collectLatest { bets ->
                val prefs = Drabo73Application.instance.preferencesManager
                val netProfit = bets.sumOf { b ->
                    when (b.status) {
                        "WON", "LOST" -> b.netProfit
                        else -> 0.0
                    }
                }
                val totalCapital = prefs.initialBankroll.toDouble() + netProfit
                val formatted = NumberFormat.getNumberInstance(Locale.FRANCE).format(totalCapital.toLong())
                val unitLabel = if (prefs.currencyUnit == "€") "€" else "F"
                binding.tvHeaderSolde.text = "$formatted $unitLabel"
            }
        }
    }

    private fun openDraboMenuDialog() {
        val items = arrayOf(
            "1. Accueil (Grandes rencontres & ligues)",
            "2. Football (Matchs par date & championnat)",
            "3. Analyses Poisson (5 derniers matchs)",
            "4. Espace VIP & Admin (ARON73 / FCFA)",
            "5. Combinés VIP (Sécurité / Duo / Trio)",
            "6. Historique Officiel (14 derniers jours)",
            "7. Bankroll Tracker (Solde & ROI)",
            "8. Paramètres & Diagnostic Render",
            "9. Support WhatsApp & Telegram",
            "10. Classements officiels (football-data.org V4)",
            "11. Base hors ligne Room/SQLite (Sync Render)",
            "12. Renseignements Équipes (5M, Splits & H2H)",
            "13. Scores Exacts Réels (Direct, MT & Comparaison)"
        )
        AlertDialog.Builder(this, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("DRABO73 VIP — Menu (11 Écrans)")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> binding.bottomNavigation.selectedItemId = R.id.navigation_home
                    1 -> binding.bottomNavigation.selectedItemId = R.id.navigation_football
                    2 -> binding.bottomNavigation.selectedItemId = R.id.navigation_analyses
                    3 -> binding.bottomNavigation.selectedItemId = R.id.navigation_vip
                    4 -> binding.bottomNavigation.selectedItemId = R.id.navigation_combines
                    5 -> loadFragment(HistoryFragment())
                    6 -> loadFragment(BankrollFragment())
                    7 -> loadFragment(SupportFragment())
                    8 -> loadFragment(SupportFragment())
                    9 -> showStandingsLeaguePicker()
                    10 -> showRoomArchiveStatusDialog()
                    11 -> openTeamIntelligence()
                    12 -> openExactScores()
                }
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    fun updateVipBadge() {
        val prefs = Drabo73Application.instance.preferencesManager
        when {
            prefs.isOwnerAdmin -> {
                binding.tvHeaderVipBadge.text = "ADMIN"
                binding.tvHeaderVipBadge.textSize = 10f
                binding.tvHeaderVipBadge.setBackgroundResource(R.drawable.bg_gold_gradient)
                binding.tvHeaderVipBadge.setTextColor(getColor(android.R.color.black))
            }
            prefs.isVip -> {
                binding.tvHeaderVipBadge.text = "VIP ⭐"
                binding.tvHeaderVipBadge.textSize = 10f
                binding.tvHeaderVipBadge.setBackgroundResource(R.drawable.bg_gold_gradient)
                binding.tvHeaderVipBadge.setTextColor(getColor(android.R.color.black))
            }
            else -> {
                binding.tvHeaderVipBadge.text = "FREE"
                binding.tvHeaderVipBadge.textSize = 10f
                binding.tvHeaderVipBadge.setBackgroundResource(R.drawable.bg_vip_badge)
                binding.tvHeaderVipBadge.setTextColor(getColor(R.color.gold_bright))
            }
        }
    }

    private fun loadFragment(fragment: Fragment) {
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.nav_host_fragment, fragment)
            .commit()
    }

    fun openExactScores(matchId: String? = null) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.nav_host_fragment, ExactScoresFragment.newInstance(matchId))
            .addToBackStack("exact_scores")
            .commit()
    }

    fun openTeamIntelligence(
        matchId: String? = null,
        homeId: Long = 0L,
        homeName: String? = null,
        awayId: Long = 0L,
        awayName: String? = null,
        competitionCode: String? = null
    ) {
        val frag = TeamIntelligenceFragment.newInstance(
            matchId = matchId,
            homeId = homeId,
            homeName = homeName,
            awayId = awayId,
            awayName = awayName,
            competitionCode = competitionCode
        )
        supportFragmentManager.beginTransaction()
            .replace(R.id.nav_host_fragment, frag)
            .addToBackStack("team_intel")
            .commit()
    }

    private fun showStandingsLeaguePicker() {
        val leagues = arrayOf(
            "PL" to "Premier League (ENG)",
            "FL1" to "Ligue 1 (FRA)",
            "PD" to "LaLiga (ESP)",
            "SA" to "Serie A (ITA)",
            "BL1" to "Bundesliga (GER)",
            "PPL" to "Primeira Liga (POR)",
            "DED" to "Eredivisie (NED)",
            "ELC" to "Championship (ENG)",
            "CL" to "UEFA Champions League"
        )
        AlertDialog.Builder(this, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("🏆 Classements officiels (V4)")
            .setItems(leagues.map { it.second }.toTypedArray()) { _, which ->
                val (code, label) = leagues[which]
                lifecycleScope.launch {
                    val st = PronoRepository().fetchCompetitionStandingsDetailed(code)
                    val text = if (st.rows.isEmpty()) {
                        st.errorMessage ?: "Classement officiel indisponible pour $label."
                    } else {
                        buildString {
                            appendLine("COMPÉTITION : ${st.competitionName} (${st.competitionCode})")
                            appendLine("SAISON : ${st.seasonRange}${st.currentMatchday?.let { " • Journée $it" } ?: ""}")
                            appendLine("SOURCE : football-data.org API V4")
                            appendLine("Pos | Équipe | Pts | J | V-N-D | BP:BC | Diff | Forme (5M)")
                            appendLine("----------------------------------------------------------")
                            st.rows.forEach { r ->
                                val pos = r.get("position")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                val name = r.get("shortName")?.takeIf { !it.isJsonNull }?.asString
                                    ?: r.get("teamName")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                                val pg = r.get("playedGames")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                val w = r.get("won")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                val d = r.get("draw")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                val l = r.get("lost")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                val gf = r.get("goalsFor")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                val ga = r.get("goalsAgainst")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                val pts = r.get("points")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                val gd = r.get("goalDifference")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                val gdStr = if (gd >= 0) "+$gd" else "$gd"
                                val formRaw = r.get("form")?.takeIf { !it.isJsonNull }?.asString?.replace(",", "-")?.trim()
                                val formStr = if (!formRaw.isNullOrBlank()) formRaw else "N/D"
                                appendLine("$pos. $name — $pts pts | ${pg}J ($w-$d-$l) | $gf:$ga ($gdStr) | $formStr")
                            }
                        }.trim()
                    }
                    AlertDialog.Builder(this@MainActivity, R.style.Theme_Drabo73VipPronos_Dialog)
                        .setTitle("🏆 $label")
                        .setMessage(text)
                        .setPositiveButton("Autre ligue") { _, _ -> showStandingsLeaguePicker() }
                        .setNegativeButton("Fermer", null)
                        .show()
                }
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    override fun onStart() {
        super.onStart()
        registerAutoSyncNetworkCallback()
    }

    override fun onResume() {
        super.onResume()
        triggerBackgroundArchiveSync(force = false)
    }

    override fun onStop() {
        unregisterAutoSyncNetworkCallback()
        super.onStop()
    }

    private fun triggerBackgroundArchiveSync(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastAutoSyncTriggerMs) < 120_000L) return
        lastAutoSyncTriggerMs = now
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                PronoRepository().syncAllMatchesToRoom(forceRefresh = force)
            } catch (_: Exception) {
            }
        }
    }

    private fun registerAutoSyncNetworkCallback() {
        if (networkCallback != null) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    triggerBackgroundArchiveSync(force = false)
                }
            }
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, cb)
            networkCallback = cb
        } catch (_: Exception) {
        }
    }

    private fun unregisterAutoSyncNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            cm.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
    }

    private fun showRoomArchiveStatusDialog() {
        lifecycleScope.launch {
            val repo = PronoRepository()
            val s = repo.getLocalArchiveSummary()
            val lastSyncText = if (s.lastSyncGmt.isNotBlank()) s.lastSyncGmt else "Jamais synchronisé"
            val errLine = if (!s.lastError.isNullOrBlank()) "\nDernière alerte : ${s.lastError}" else ""
            val msg = buildString {
                appendLine("Base locale : Room / SQLite (drabo73_database v2)")
                appendLine("• Matchs à venir/en cours : ${s.upcomingCount}")
                appendLine("• Historique terminé : ${s.historyCount}")
                appendLine("• Équipes & logos : ${s.teamsCount}")
                appendLine("• Lignes de classement : ${s.standingsCount}")
                appendLine("• Analyses / Handicaps / Scores : ${s.analysesCount}")
                appendLine("• Dernière sync : $lastSyncText")
                appendLine("• Mode hors ligne : ACTIF (conservation après fermeture)")
                if (errLine.isNotBlank()) append(errLine)
            }.trim()
            AlertDialog.Builder(this@MainActivity, R.style.Theme_Drabo73VipPronos_Dialog)
                .setTitle("💾 Base hors ligne DRABO73 (Room)")
                .setMessage(msg)
                .setPositiveButton("Synchroniser Render") { _, _ ->
                    lifecycleScope.launch {
                        repo.syncAllMatchesToRoom(forceRefresh = true)
                        showRoomArchiveStatusDialog()
                    }
                }
                .setNegativeButton("Fermer", null)
                .show()
        }
    }

    fun navigateToVip() {
        binding.bottomNavigation.selectedItemId = R.id.navigation_vip
    }
}
