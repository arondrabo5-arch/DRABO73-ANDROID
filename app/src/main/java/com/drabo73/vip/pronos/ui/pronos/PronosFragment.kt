package com.drabo73.vip.pronos.ui.pronos

import androidx.appcompat.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import coil.load
import coil.request.CachePolicy
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.drabo73.vip.pronos.Drabo73Application
import com.drabo73.vip.pronos.R
import com.drabo73.vip.pronos.data.model.MatchAnalysisCalculator
import com.drabo73.vip.pronos.data.model.PronoTicket
import com.drabo73.vip.pronos.data.model.TeamFormSummary
import com.drabo73.vip.pronos.data.model.SubMatch
import com.drabo73.vip.pronos.data.model.TeamIntelCompetitionHelper
import com.drabo73.vip.pronos.data.model.TicketCategory
import com.drabo73.vip.pronos.data.repository.PronoRepository
import com.drabo73.vip.pronos.util.Constants
import com.drabo73.vip.pronos.databinding.FragmentPronosBinding
import com.drabo73.vip.pronos.ui.MainActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class PronosFragment : Fragment() {

    companion object {
        const val ARG_MODE = "mode"
        const val MODE_HOME = "HOME"
        const val MODE_FOOTBALL = "FOOTBALL"
        const val MODE_ANALYSES = "ANALYSES"
        const val MODE_COMBINES = "COMBINES"

        fun newInstance(mode: String = MODE_HOME): PronosFragment {
            return PronosFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_MODE, mode)
                }
            }
        }
    }

    private var _binding: FragmentPronosBinding? = null
    private val binding get() = _binding!!

    private val repository = PronoRepository()
    private lateinit var adapter: PronoTicketAdapter
    private lateinit var todayAdapter: PronoTicketAdapter
    private lateinit var upcomingAdapter: PronoTicketAdapter
    private var allTickets: List<PronoTicket> = emptyList()
    private var selectedCategory: TicketCategory? = null
    private var selectedDateKey: String? = null
    private var selectedContinentFilter: String? = null
    private var selectedCountryFilter: String? = null
    private var selectedLeagueFilter: String? = null
    private var worldFilterStrip: android.widget.HorizontalScrollView? = null
    private var worldFilterContainer: LinearLayout? = null
    private var serverTodayOuagaKey: String? = null
    private var hasUserSelectedDate: Boolean = false
    private var screenCooldownJob: Job? = null
    private var autoRefreshJob: Job? = null
    private var lastErrorMessage: String? = null
    private var lastAnalysesNotice: String? = null
    private var lastSyncLabel: String = ""
    private var lastLoadedAtMs: Long = 0L
    private var isLoadingNow: Boolean = false
    private var currentMode: String = MODE_HOME

    private fun getTodayOuagaDateKey(): String {
        val srv = serverTodayOuagaKey
        if (!srv.isNullOrBlank()) return srv
        val tz = TimeZone.getTimeZone("Africa/Ouagadougou")
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = tz
        return sdf.format(Calendar.getInstance(tz).time)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPronosBinding.inflate(inflater, container, false)
        currentMode = arguments?.getString(ARG_MODE) ?: MODE_HOME
        if (!hasUserSelectedDate) {
            // Afficher par défaut TOUS les vrais matchs disponibles (aujourd'hui + 10 prochains jours)
            selectedDateKey = null
        }
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        setupFilters()
        setupCustomAnalysisCard()
        applyModeHeader()

        when (currentMode) {
            MODE_ANALYSES -> {
                selectedCategory = TicketCategory.VIP_GOLD
                highlightChip(binding.chipVipGold)
            }
            MODE_COMBINES -> {
                selectedCategory = TicketCategory.FUN
                highlightChip(binding.chipFun)
            }
            MODE_FOOTBALL -> {
                selectedCategory = TicketCategory.SAFE
                highlightChip(binding.chipSafe)
            }
            else -> {
                when (Drabo73Application.instance.preferencesManager.defaultFilter) {
                    "SAFE" -> { selectedCategory = TicketCategory.SAFE; highlightChip(binding.chipSafe) }
                    "VIP_GOLD" -> { selectedCategory = TicketCategory.VIP_GOLD; highlightChip(binding.chipVipGold) }
                    "FUN" -> { selectedCategory = TicketCategory.FUN; highlightChip(binding.chipFun) }
                    else -> { selectedCategory = null; highlightChip(binding.chipAll) }
                }
            }
        }

        updateRefreshButtonState()
        loadData(forceRefresh = false)

        binding.btnOpenTeamIntel.visibility =
            if (currentMode == MODE_HOME || currentMode == MODE_ANALYSES) View.VISIBLE else View.GONE
        binding.btnOpenTeamIntel.setOnClickListener {
            val h = binding.etCustomHomeTeam.text?.toString()?.trim().orEmpty().takeIf { it.isNotBlank() }
            val a = binding.etCustomAwayTeam.text?.toString()?.trim().orEmpty().takeIf { it.isNotBlank() }
            (activity as? MainActivity)?.openTeamIntelligence(
                homeName = h,
                awayName = a
            )
        }

        binding.btnOpenExactScores.visibility =
            if (currentMode == MODE_HOME || currentMode == MODE_ANALYSES) View.VISIBLE else View.GONE
        binding.btnOpenExactScores.setOnClickListener {
            (activity as? MainActivity)?.openExactScores()
        }

        binding.btnHomeJoinWhatsAppGroup.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Constants.WHATSAPP_GROUP_URL)))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(requireContext(), "WhatsApp ou navigateur introuvable sur cet appareil.", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnRefreshMatches.setOnClickListener {
            if (!isLoadingNow && repository.getRemainingCooldownSeconds() == 0) {
                loadData(forceRefresh = true)
            } else {
                startScreenCooldownCountdown()
            }
        }

        binding.swipeRefresh.setOnRefreshListener {
            if (!isLoadingNow && repository.getRemainingCooldownSeconds() == 0) {
                loadData(forceRefresh = true)
            } else {
                binding.swipeRefresh.isRefreshing = false
                startScreenCooldownCountdown()
            }
        }

        binding.tvMatchesNotice.setOnClickListener {
            if (lastErrorMessage == null && selectedDateKey != null && allTickets.isNotEmpty()) {
                selectedDateKey = null
                hasUserSelectedDate = true
                applyModeHeader()
                buildFeaturedCarousel(allTickets)
                buildDateStrip(allTickets)
                filterTickets()
            } else if ((lastErrorMessage != null || allTickets.isEmpty()) && !isLoadingNow && repository.getRemainingCooldownSeconds() == 0) {
                loadData(forceRefresh = true)
            } else if (repository.getRemainingCooldownSeconds() > 0) {
                startScreenCooldownCountdown()
            }
        }
    }

    private fun applyModeHeader() {
        val syncSuffix = if (lastSyncLabel.isNotBlank()) " • Sync $lastSyncLabel • Auto 3m" else " • Auto 3m"
        when (currentMode) {
            MODE_FOOTBALL -> {
                binding.tvBannerTitle.text = if (selectedDateKey == getTodayOuagaDateKey()) {
                    "MATCHS DU JOUR • FOOTBALL API V4"
                } else {
                    "FOOTBALL OFFICIEL • API V4"
                }
                binding.tvBannerSub.text = "Matchs regroupés par championnat • GMT Ouagadougou$syncSuffix"
            }
            MODE_ANALYSES -> {
                binding.tvBannerTitle.text = "ANALYSES POISSON (5 DERNIERS MATCHS)"
                binding.tvBannerSub.text = "Loi de Poisson sur 5 matchs terminés réels • Zéro donnée inventée"
            }
            MODE_COMBINES -> {
                binding.tvBannerTitle.text = "COMBINÉS VIP • SÉCURITÉ / DUO / TRIO"
                binding.tvBannerSub.text = "Sélections combinées basées exclusivement sur l'analyse Poisson réelle"
            }
            else -> {
                binding.tvBannerTitle.text = if (selectedDateKey == getTodayOuagaDateKey()) {
                    "MATCHS DU JOUR & GRANDES RENCONTRES"
                } else {
                    "GRANDES RENCONTRES & PRONOS"
                }
                binding.tvBannerSub.text = "football-data.org v4 • GMT Ouagadougou$syncSuffix"
            }
        }
    }

    private fun startAutoRefreshLoop() {
        autoRefreshJob?.cancel()
        autoRefreshJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isAdded && _binding != null) {
                delay(300_000L)
                if (isAdded && isResumed && _binding != null && !isLoadingNow && repository.getRemainingCooldownSeconds() == 0) {
                    loadData(forceRefresh = true)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshAccessUi()
        val stale = lastLoadedAtMs > 0L && (System.currentTimeMillis() - lastLoadedAtMs) >= 300_000L
        if (stale && !isLoadingNow && repository.getRemainingCooldownSeconds() == 0) {
            loadData(forceRefresh = true)
        }
        startAutoRefreshLoop()
    }

    override fun onPause() {
        super.onPause()
        autoRefreshJob?.cancel()
    }

    fun refreshAccessUi() {
        if (_binding == null || !isAdded) return
        (activity as? MainActivity)?.updateVipBadge()
        filterTickets()
    }

    private fun updateRefreshButtonState() {
        val b = _binding ?: return
        val rem = repository.getRemainingCooldownSeconds()
        when {
            isLoadingNow -> {
                b.btnRefreshMatches.isEnabled = false
                b.btnRefreshMatches.alpha = 0.65f
                b.btnRefreshMatches.text = "↻ Actualisation..."
            }
            rem > 0 -> {
                b.btnRefreshMatches.isEnabled = false
                b.btnRefreshMatches.alpha = 0.55f
                b.btnRefreshMatches.text = "⏳ Réessayer (${rem}s)"
            }
            else -> {
                b.btnRefreshMatches.isEnabled = true
                b.btnRefreshMatches.alpha = 1.0f
                b.btnRefreshMatches.text = "↻ Actualiser matchs & analyses"
            }
        }
    }

    private fun startScreenCooldownCountdown() {
        screenCooldownJob?.cancel()
        screenCooldownJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isAdded && _binding != null) {
                val rem = repository.getRemainingCooldownSeconds()
                updateRefreshButtonState()
                if (rem <= 0) break
                delay(1000L)
            }
        }
    }

    private fun setupRecyclerView() {
        adapter = PronoTicketAdapter(
            isUserVip = Drabo73Application.instance.preferencesManager.isVip,
            onUnlockClicked = {
                (activity as? MainActivity)?.navigateToVip()
            },
            onAnalyzeClicked = { ticket ->
                openPoissonAnalysisDialog(ticket)
            }
        )
        binding.rvPronoTickets.layoutManager = LinearLayoutManager(requireContext())
        binding.rvPronoTickets.adapter = adapter

        todayAdapter = PronoTicketAdapter(
            isUserVip = Drabo73Application.instance.preferencesManager.isVip,
            onUnlockClicked = { (activity as? MainActivity)?.navigateToVip() },
            onAnalyzeClicked = { ticket -> openPoissonAnalysisDialog(ticket) }
        )
        binding.rvTodayMatches.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTodayMatches.adapter = todayAdapter

        upcomingAdapter = PronoTicketAdapter(
            isUserVip = Drabo73Application.instance.preferencesManager.isVip,
            onUnlockClicked = { (activity as? MainActivity)?.navigateToVip() },
            onAnalyzeClicked = { ticket -> openPoissonAnalysisDialog(ticket) },
            showDateHeaders = true,
            dateHeaderFormatter = { dk, count ->
                val dayLbl = formatDateChipLabel(dk).uppercase(Locale.FRANCE)
                val datePart = if (dk.length == 10) " • ${dk.substring(8, 10)}/${dk.substring(5, 7)}" else ""
                val plural = if (count > 1) "matchs" else "match"
                "📅 $dayLbl$datePart ($count $plural)"
            }
        )
        binding.rvUpcomingMatches.layoutManager = LinearLayoutManager(requireContext())
        binding.rvUpcomingMatches.adapter = upcomingAdapter
    }

    private fun getCompetitionPriority(compName: String): Int {
        val n = compName.lowercase(Locale.FRANCE)
        return when {
            n.contains("champions league") || n.contains("uefa champions") -> 1
            n.contains("premier league") -> 2
            n.contains("laliga") || n.contains("primera division") || n.contains("la liga") -> 3
            n.contains("serie a") -> 4
            n.contains("bundesliga") -> 5
            n.contains("ligue 1") -> 6
            n.contains("europa") -> 7
            else -> 10
        }
    }

    private fun formatDateChipLabel(dateKey: String): String {
        val tz = TimeZone.getTimeZone("Africa/Ouagadougou")
        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val cal = Calendar.getInstance(tz)
        val todayKey = keyFmt.format(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, 1)
        val tomorrowKey = keyFmt.format(cal.time)

        if (dateKey == todayKey) return "Aujourd'hui"
        if (dateKey == tomorrowKey) return "Demain"

        return try {
            val parsed = keyFmt.parse(dateKey)
            if (parsed != null) {
                SimpleDateFormat("EEE dd/MM", Locale.FRANCE).apply { timeZone = tz }.format(parsed)
                    .replace(".", "")
                    .replaceFirstChar { it.uppercase(Locale.FRANCE) }
            } else {
                dateKey
            }
        } catch (_: Exception) {
            dateKey
        }
    }

    private fun buildFeaturedCarousel(tickets: List<PronoTicket>) {
        val b = _binding ?: return
        b.llFeaturedContainer.removeAllViews()
        val scopedTickets = if (selectedDateKey == null) {
            tickets
        } else {
            tickets.filter { it.dateKey == selectedDateKey }
        }
        val todayKey = getTodayOuagaDateKey()
        val carouselPool = if (scopedTickets.isNotEmpty()) {
            scopedTickets
        } else {
            tickets.filter { it.dateKey >= todayKey }.ifEmpty { tickets }
        }
        val showCarousel = currentMode != MODE_COMBINES && carouselPool.isNotEmpty()
        if (!showCarousel) {
            b.tvFeaturedTitle.visibility = View.GONE
            b.hsvFeaturedMatches.visibility = View.GONE
            return
        }

        val featured = carouselPool.sortedWith(
            compareByDescending<PronoTicket> { it.dateKey == todayKey }
                .thenBy { it.dateKey }
                .thenBy { getCompetitionPriority(it.competitionName) }
                .thenByDescending { it.confidencePercent }
                .thenBy { it.kickoffTime }
        )

        b.tvFeaturedTitle.text = if (scopedTickets.isNotEmpty()) {
            "✨ Grandes Rencontres"
        } else {
            val nextKey = carouselPool.minOfOrNull { it.dateKey }
            if (!nextKey.isNullOrBlank()) "✨ Prochaines Affiches (" + formatDateChipLabel(nextKey) + ")" else "✨ Prochaines Grandes Rencontres"
        }
        b.tvFeaturedTitle.visibility = View.VISIBLE
        b.hsvFeaturedMatches.visibility = View.VISIBLE

        val ctx = requireContext()
        val density = resources.displayMetrics.density
        val cardWidthPx = (240 * density).toInt()
        val marginEndPx = (10 * density).toInt()
        val padPx = (12 * density).toInt()
        val isUserVip = Drabo73Application.instance.preferencesManager.isVip

        for (ticket in featured) {
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card_luxury)
                setPadding(padPx, padPx, padPx, padPx)
                layoutParams = LinearLayout.LayoutParams(cardWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = marginEndPx
                }
            }

            val tvComp = TextView(ctx).apply {
                text = "${ticket.competitionName.ifBlank { "Officiel" }} • ${ticket.kickoffTime.ifBlank { "--:--" }} GMT"
                textSize = 10f
                setTextColor(resources.getColor(R.color.gold_bright, null))
                setTypeface(null, android.graphics.Typeface.BOLD)
                maxLines = 1
            }
            val logoSizePx = (30 * density).toInt()
            val crestRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (8 * density).toInt(), 0, (6 * density).toInt())
            }
            val ivHome = ImageView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(logoSizePx, logoSizePx)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val u = ticket.homeCrestUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
                if (u != null) {
                    load(u) {
                        crossfade(160)
                        memoryCachePolicy(CachePolicy.ENABLED)
                        diskCachePolicy(CachePolicy.ENABLED)
                        placeholder(R.drawable.ic_crest_placeholder)
                        error(R.drawable.ic_crest_placeholder)
                    }
                } else {
                    setImageResource(R.drawable.ic_crest_placeholder)
                }
            }
            val tvScoreBadge = TextView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                gravity = Gravity.CENTER
                text = ticket.scoreText.ifBlank { "VS" }
                textSize = 12f
                setTextColor(resources.getColor(R.color.gold_bright, null))
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
            val ivAway = ImageView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(logoSizePx, logoSizePx)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val u = ticket.awayCrestUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
                if (u != null) {
                    load(u) {
                        crossfade(160)
                        memoryCachePolicy(CachePolicy.ENABLED)
                        diskCachePolicy(CachePolicy.ENABLED)
                        placeholder(R.drawable.ic_crest_placeholder)
                        error(R.drawable.ic_crest_placeholder)
                    }
                } else {
                    setImageResource(R.drawable.ic_crest_placeholder)
                }
            }
            crestRow.addView(ivHome)
            crestRow.addView(tvScoreBadge)
            crestRow.addView(ivAway)

            val tvTeams = TextView(ctx).apply {
                text = if (ticket.homeTeamName.isNotBlank() && ticket.awayTeamName.isNotBlank()) {
                    "${ticket.homeTeamName} vs ${ticket.awayTeamName}"
                } else {
                    ticket.title
                }
                textSize = 11.5f
                setTextColor(resources.getColor(R.color.text_white, null))
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, 0, 0, (4 * density).toInt())
                maxLines = 2
            }
            val tvPick = TextView(ctx).apply {
                text = ticket.pronosticSummary.ifBlank { "Appuyer pour analyse Poisson 5M" }
                textSize = 10.5f
                setTextColor(resources.getColor(R.color.gold_light, null))
                maxLines = 2
            }

            card.addView(tvComp)
            card.addView(crestRow)
            card.addView(tvTeams)
            card.addView(tvPick)

            card.setOnClickListener {
                if (ticket.isVipOnly && !isUserVip) {
                    (activity as? MainActivity)?.navigateToVip()
                } else {
                    openPoissonAnalysisDialog(ticket)
                }
            }
            b.llFeaturedContainer.addView(card)
        }
    }

    private val worldContinents = listOf(
        "Europe", "Afrique", "Asie", "Amérique du Nord", "Amérique du Sud", "Océanie", "International"
    )

    private fun ticketMatchesGeoFilter(t: PronoTicket): Boolean {
        val cont = selectedContinentFilter
        if (!cont.isNullOrBlank() && t.continent.ifBlank { "International" } != cont) return false
        val ctry = selectedCountryFilter
        if (!ctry.isNullOrBlank() && t.country.ifBlank { t.areaName.ifBlank { "International" } } != ctry) return false
        val lg = selectedLeagueFilter
        if (!lg.isNullOrBlank() && t.competitionName != lg) return false
        return true
    }

    private fun ensureWorldFilterStrip(): LinearLayout? {
        val b = _binding ?: return null
        if (worldFilterContainer != null && worldFilterStrip?.parent != null) {
            return worldFilterContainer
        }
        val parent = b.hsvDateStrip.parent as? LinearLayout ?: return null
        val ctx = requireContext()
        val density = resources.displayMetrics.density
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
        }
        val hsv = android.widget.HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (4 * density).toInt()
            }
            addView(container)
        }
        val insertIdx = parent.indexOfChild(b.hsvDateStrip) + 1
        if (insertIdx > 0 && insertIdx <= parent.childCount) {
            parent.addView(hsv, insertIdx)
        } else {
            parent.addView(hsv)
        }
        worldFilterStrip = hsv
        worldFilterContainer = container
        return container
    }

    private fun buildWorldFilterStrip(tickets: List<PronoTicket>) {
        val container = ensureWorldFilterStrip() ?: return
        container.removeAllViews()
        worldFilterStrip?.visibility = if (currentMode == MODE_COMBINES || tickets.isEmpty()) View.GONE else View.VISIBLE
        if (currentMode == MODE_COMBINES || tickets.isEmpty()) return

        val ctx = requireContext()
        val density = resources.displayMetrics.density
        val padH = (10 * density).toInt()
        val padV = (5 * density).toInt()
        val marginEndPx = (6 * density).toInt()

        fun addGeoChip(label: String, isSelected: Boolean, muted: Boolean = false, onClick: () -> Unit) {
            val chip = TextView(ctx).apply {
                text = label
                textSize = 10f
                setPadding(padH, padV, padH, padV)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = marginEndPx }
                if (isSelected) {
                    setBackgroundResource(R.drawable.bg_chip_selected)
                    setTextColor(resources.getColor(android.R.color.black, null))
                    setTypeface(null, android.graphics.Typeface.BOLD)
                } else {
                    setBackgroundResource(R.drawable.bg_chip_unselected)
                    setTextColor(if (muted) 0xFF777777.toInt() else resources.getColor(R.color.text_secondary, null))
                }
                setOnClickListener { onClick() }
            }
            container.addView(chip)
        }

        addGeoChip("Monde (${tickets.size})", selectedContinentFilter == null && selectedCountryFilter == null && selectedLeagueFilter == null) {
            selectedContinentFilter = null
            selectedCountryFilter = null
            selectedLeagueFilter = null
            buildDateStrip(allTickets)
            filterTickets()
        }

        for (cont in worldContinents) {
            val cnt = tickets.count { it.continent.ifBlank { "International" } == cont }
            val shortLbl = when (cont) {
                "Amérique du Nord" -> "Amér. Nord"
                "Amérique du Sud" -> "Amér. Sud"
                "International" -> "Inter."
                else -> cont
            }
            addGeoChip("$shortLbl ($cnt)", selectedContinentFilter == cont, muted = cnt == 0 && selectedContinentFilter != cont) {
                selectedContinentFilter = if (selectedContinentFilter == cont) null else cont
                selectedCountryFilter = null
                selectedLeagueFilter = null
                buildDateStrip(allTickets)
                filterTickets()
            }
        }

        val scopedForPickers = tickets.filter { selectedContinentFilter == null || it.continent.ifBlank { "International" } == selectedContinentFilter }
        val countries = scopedForPickers.map { it.country.ifBlank { it.areaName.ifBlank { "International" } } }.distinct().sorted()
        addGeoChip("Pays: ${selectedCountryFilter ?: "Tous (${countries.size})"}", selectedCountryFilter != null) {
            val options = (listOf("Tous les pays") + countries).toTypedArray()
            AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                .setTitle("Filtrer par pays")
                .setItems(options) { _, idx ->
                    selectedCountryFilter = if (idx == 0) null else countries[idx - 1]
                    selectedLeagueFilter = null
                    buildDateStrip(allTickets)
                    filterTickets()
                }
                .show()
        }

        val leagues = scopedForPickers
            .filter { selectedCountryFilter == null || it.country.ifBlank { it.areaName.ifBlank { "International" } } == selectedCountryFilter }
            .map { it.competitionName.ifBlank { "Autre" } }
            .distinct()
            .sorted()
        addGeoChip("Ligue: ${selectedLeagueFilter ?: "Toutes (${leagues.size})"}", selectedLeagueFilter != null) {
            val options = (listOf("Tous les championnats") + leagues).toTypedArray()
            AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                .setTitle("Filtrer par championnat")
                .setItems(options) { _, idx ->
                    selectedLeagueFilter = if (idx == 0) null else leagues[idx - 1]
                    buildDateStrip(allTickets)
                    filterTickets()
                }
                .show()
        }
    }

    private fun buildDateStrip(tickets: List<PronoTicket>) {
        val b = _binding ?: return
        b.llDateContainer.removeAllViews()
        val todayKey = getTodayOuagaDateKey()
        val rawDates = tickets.mapNotNull { it.dateKey.takeIf { dk -> dk.isNotBlank() } }.distinct()
        val futureOrToday = (listOf(todayKey) + rawDates.filter { it >= todayKey }).distinct().sorted()
        val pastDates = rawDates.filter { it < todayKey }.distinct().sortedDescending()
        val orderedDates = (futureOrToday + pastDates).distinct()

        b.tvDateStripTitle.visibility = View.VISIBLE
        b.hsvDateStrip.visibility = View.VISIBLE

        if (selectedDateKey != null && selectedDateKey != todayKey && !orderedDates.contains(selectedDateKey)) {
            selectedDateKey = null
        }

        val ctx = requireContext()
        val density = resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padV = (7 * density).toInt()
        val marginEndPx = (8 * density).toInt()

        fun addDateChip(dateKey: String?, label: String) {
            val isSelected = selectedDateKey == dateKey
            val chip = TextView(ctx).apply {
                text = label
                textSize = 11f
                setPadding(padH, padV, padH, padV)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = marginEndPx
                }
                if (isSelected) {
                    setBackgroundResource(R.drawable.bg_chip_selected)
                    setTextColor(resources.getColor(android.R.color.black, null))
                    setTypeface(null, android.graphics.Typeface.BOLD)
                } else {
                    setBackgroundResource(R.drawable.bg_chip_unselected)
                    setTextColor(resources.getColor(R.color.text_secondary, null))
                }
                setOnClickListener {
                    hasUserSelectedDate = true
                    selectedDateKey = dateKey
                    applyModeHeader()
                    buildFeaturedCarousel(allTickets)
                    buildDateStrip(allTickets)
                    filterTickets()
                }
            }
            b.llDateContainer.addView(chip)
        }

        // Afficher "Toutes (N)" en premier (sélectionné par défaut) pour voir aujourd'hui + 10 prochains jours
        addDateChip(null, "Toutes (${tickets.size})")
        val todayCount = tickets.count { it.dateKey == todayKey }
        addDateChip(todayKey, "Aujourd'hui ($todayCount)")
        for (dk in orderedDates) {
            if (dk == todayKey) continue
            val count = tickets.count { it.dateKey == dk && ticketMatchesGeoFilter(it) }
            addDateChip(dk, "${formatDateChipLabel(dk)} ($count)")
        }
        buildWorldFilterStrip(tickets)
    }

    private fun buildCombinedTicketsFromReal(source: List<PronoTicket>): List<PronoTicket> {
        val dateAnalyzed = source.filter { it.hasAnalysis5m && it.confidencePercent >= 50 }
            .sortedByDescending { it.confidencePercent }
        val pool = if (dateAnalyzed.size >= 2) {
            dateAnalyzed
        } else {
            allTickets.filter { it.hasAnalysis5m && it.confidencePercent >= 45 }
                .sortedByDescending { it.confidencePercent }
        }
        if (pool.size < 2) return emptyList()

        val list = mutableListOf<PronoTicket>()
        val secMatches = pool.take(2)
        val avgConfSec = (secMatches.sumOf { it.confidencePercent } / secMatches.size).coerceIn(50, 94)
        list.add(
            PronoTicket(
                id = "combine_securite_${secMatches.joinToString("_") { it.id }}",
                title = "Coupon SÉCURITÉ (Poisson 5M)",
                category = TicketCategory.SAFE,
                dateDisplay = "${secMatches.first().competitionName} • 2 choix haute fiabilité",
                totalOdds = 0.0,
                confidencePercent = avgConfSec,
                isVipOnly = false,
                hasAnalysis5m = true,
                competitionName = "🛡️ COUPON SÉCURITÉ OFFICIEL",
                pronosticSummary = "2 sélections les plus sûres (Poisson 5M) • Qualité $avgConfSec/100",
                matches = secMatches.flatMap { it.matches }.take(3)
            )
        )

        val duoMatches = if (pool.size >= 4) pool.subList(2, 4) else if (pool.size >= 3) listOf(pool[1], pool[2]) else pool.take(2)
        val avgConfDuo = (duoMatches.sumOf { it.confidencePercent } / duoMatches.size).coerceIn(45, 92)
        list.add(
            PronoTicket(
                id = "combine_duo_${duoMatches.joinToString("_") { it.id }}",
                title = "Coupon DUO VIP (Poisson 5M)",
                category = TicketCategory.FUN,
                dateDisplay = "${duoMatches.first().competitionName} • Combiné 2 matchs officiels",
                totalOdds = 0.0,
                confidencePercent = avgConfDuo,
                isVipOnly = true,
                hasAnalysis5m = true,
                competitionName = "⚡ COMBINÉ DUO VIP",
                pronosticSummary = "2 sélections Poisson validées • Qualité moy. $avgConfDuo/100",
                matches = duoMatches.flatMap { it.matches }.take(3)
            )
        )

        if (pool.size >= 3) {
            val trioMatches = pool.take(3)
            val avgConfTrio = (trioMatches.sumOf { it.confidencePercent } / trioMatches.size).coerceIn(40, 90)
            list.add(
                PronoTicket(
                    id = "combine_trio_${trioMatches.joinToString("_") { it.id }}",
                    title = "Coupon TRIO GOLD VIP (Poisson 5M)",
                    category = TicketCategory.VIP_GOLD,
                    dateDisplay = "Combiné 3 matchs officiels • football-data.org v4",
                    totalOdds = 0.0,
                    confidencePercent = avgConfTrio,
                    isVipOnly = true,
                    hasAnalysis5m = true,
                    competitionName = "🔥 COMBINÉ TRIO VIP GOLD",
                    pronosticSummary = "3 sélections Poisson • Qualité moy. $avgConfTrio/100",
                    matches = trioMatches.flatMap { it.matches }.take(3)
                )
            )
        }
        val cornersReady = source.filter { it.cornersAvailable }
            .sortedByDescending { it.confidencePercent }
        if (cornersReady.isNotEmpty()) {
            val topCorners = cornersReady.take(2)
            list.add(
                PronoTicket(
                    id = "combine_corners_vip_${topCorners.joinToString("_") { it.id }}",
                    title = "CORNERS VIP (6.5 → 11.5)",
                    category = TicketCategory.VIP_GOLD,
                    dateDisplay = "API-Football v3 • ${topCorners.size} match(s) avec corners réels",
                    totalOdds = 0.0,
                    confidencePercent = (topCorners.sumOf { it.confidencePercent } / topCorners.size).coerceIn(45, 92),
                    isVipOnly = true,
                    hasAnalysis5m = true,
                    competitionName = "🚩 CORNERS VIP OFFICIEL",
                    pronosticSummary = "Corners réels vérifiés (seuils 6.5 à 11.5 • Poisson indépendant)",
                    matches = topCorners.flatMap { it.matches }.take(3)
                )
            )
        }
        return list
    }

    private fun formatAnalysisText(a: PronoRepository.MatchAnalysisDetail): String {
        if (a.insufficientData) {
            return buildString {
                appendLine("COMPÉTITION : ${a.competition}")
                appendLine("DATE : ${a.utcDate}")
                appendLine()
                appendLine("⚠️ DONNÉES INSUFFISANTES POUR CETTE ANALYSE")
                appendLine(a.reason ?: "Données manquantes : historique insuffisant.")
                appendLine()
                appendLine("• Matchs terminés trouvés domicile : ${a.homeForm.count}/5")
                appendLine("• Matchs terminés trouvés extérieur : ${a.awayForm.count}/5")
                appendLine("• Aucun résultat ni statistique inventé.")
                appendLine()
                appendLine("ℹ️ ${a.cornersNote}")
            }
        }
        val auto = a.matchAnalysis ?: MatchAnalysisCalculator.analyze(
            matchId = a.matchId,
            homeForm = TeamFormSummary(
                teamName = a.matchName.substringBefore(" vs "),
                results = MatchAnalysisCalculator.parseResults(a.homeForm.formResults, a.homeForm.formString, a.homeForm.recentResults),
                avgGoalsScored = a.homeForm.avgGoalsFor,
                avgGoalsConceded = a.homeForm.avgGoalsAgainst,
                over15MatchesCount = a.homeForm.over15MatchesCount,
                over15RatePct = a.homeForm.over15RatePct,
                venueMatchesCount = a.homeForm.homeMatchesCount,
                venueWinsCount = a.homeForm.homeWinsCount,
                venueWinRatePct = a.homeForm.homeWinRatePct,
                venueAvgGoalsScored = a.homeForm.homeAvgGoalsFor,
                venueAvgGoalsConceded = a.homeForm.homeAvgGoalsAgainst
            ),
            awayForm = TeamFormSummary(
                teamName = a.matchName.substringAfter(" vs ", "Extérieur"),
                results = MatchAnalysisCalculator.parseResults(a.awayForm.formResults, a.awayForm.formString, a.awayForm.recentResults),
                avgGoalsScored = a.awayForm.avgGoalsFor,
                avgGoalsConceded = a.awayForm.avgGoalsAgainst,
                over15MatchesCount = a.awayForm.over15MatchesCount,
                over15RatePct = a.awayForm.over15RatePct,
                venueMatchesCount = a.awayForm.awayMatchesCount,
                venueWinsCount = a.awayForm.awayWinsCount,
                venueWinRatePct = a.awayForm.awayWinRatePct,
                venueAvgGoalsScored = a.awayForm.awayAvgGoalsFor,
                venueAvgGoalsConceded = a.awayForm.awayAvgGoalsAgainst
            )
        )
        return buildString {
            appendLine("COMPÉTITION : ${a.competition}")
            appendLine("━━━ ANALYSE AUTOMATIQUE (5 DERNIERS MATCHS) ━━━")
            appendLine("• Conseil : ${auto.advice.label} (Indice heuristique : ${auto.confidenceScore}/100 — pas une probabilité)")
            appendLine("• Forme Domicile : ${auto.homeForm.toCircles()} (${auto.homeForm.formPoints} pts)")
            appendLine("• Forme Extérieur : ${auto.awayForm.toCircles()} (${auto.awayForm.formPoints} pts)")
            val hDomPct = auto.homeForm.venueWinRatePct?.let { "${Math.round(it)}% (${auto.homeForm.venueWinsCount}/${auto.homeForm.venueMatchesCount})" } ?: "N/D"
            val aExtPct = auto.awayForm.venueWinRatePct?.let { "${Math.round(it)}% (${auto.awayForm.venueWinsCount}/${auto.awayForm.venueMatchesCount})" } ?: "N/D"
            val sum1N2 = String.format(Locale.US, "%.1f", a.prob1 + a.probX + a.prob2)
            val lHStr = String.format(Locale.US, "%.4f", a.lambdaHome)
            val lAStr = String.format(Locale.US, "%.4f", a.lambdaAway)
            appendLine("SOURCE : ${a.source} • MAJ : ${a.updatedAtUtc.ifBlank { "GMT Ouagadougou" }}")
            appendLine()
            appendLine("══════ 1. MATCH COMPLET ══════")
            appendLine("━━━ PARAMÈTRES POISSON (PRÉCISION EXACTE) ━━━")
            appendLine("• λ Domicile = $lHStr  |  λ Extérieur = $lAStr")
            appendLine("• Grille : ${a.maxGoalsGrid}×${a.maxGoalsGrid} • Masse capturée : ${String.format(Locale.US, "%.3f", a.probabilityMassCapturedPct)}%")
            appendLine("• Formule : P(X=k) = (e^-λ × λ^k) / k! (λ non arrondi)")
            appendLine()
            appendLine("━━━ PROBABILITÉS 1 / N / 2 & DOUBLE CHANCE ━━━")
            appendLine("• 1 (Domicile) : ${String.format(Locale.US, "%.1f", a.prob1)}%")
            appendLine("• N (Match nul) : ${String.format(Locale.US, "%.1f", a.probX)}%")
            appendLine("• 2 (Extérieur) : ${String.format(Locale.US, "%.1f", a.prob2)}%")
            appendLine("• Somme 1+N+2 = $sum1N2% (tolérance ±${a.numericalTolerancePct}%)")
            appendLine("• 1X : ${String.format(Locale.US, "%.1f", a.prob1X)}%  |  X2 : ${String.format(Locale.US, "%.1f", a.probX2)}%  |  12 : ${String.format(Locale.US, "%.1f", a.prob12)}%")
            appendLine()
            appendLine("━━━ TOTAL DES BUTS (PLUS DE / MOINS DE) ━━━")
            val totalExp = if (a.expectedTotalGoals > 0.0) a.expectedTotalGoals else (a.lambdaHome + a.lambdaAway)
            val poissonCdfTotal: (Int, Double) -> Double = { k, lam ->
                var sum = 0.0
                var term = Math.exp(-lam)
                sum += term
                for (i in 1..k) { term *= lam / i.toDouble(); sum += term }
                sum.coerceIn(0.0, 1.0)
            }
            val o05 = if (a.over05Pct > 0.0 || a.under05Pct > 0.0) a.over05Pct else ((1.0 - poissonCdfTotal(0, totalExp)) * 100.0).coerceIn(0.0, 100.0)
            val u05 = if (a.under05Pct > 0.0) a.under05Pct else (100.0 - o05).coerceIn(0.0, 100.0)
            val o15 = if (a.over15Pct > 0.0 || a.under15Pct > 0.0) a.over15Pct else ((1.0 - poissonCdfTotal(1, totalExp)) * 100.0).coerceIn(0.0, 100.0)
            val u15 = if (a.under15Pct > 0.0) a.under15Pct else (100.0 - o15).coerceIn(0.0, 100.0)
            val o25 = if (a.over25Pct > 0.0 || a.under25Pct > 0.0) a.over25Pct else ((1.0 - poissonCdfTotal(2, totalExp)) * 100.0).coerceIn(0.0, 100.0)
            val u25 = if (a.under25Pct > 0.0) a.under25Pct else (100.0 - o25).coerceIn(0.0, 100.0)
            val o35 = if (a.over35Pct > 0.0 || a.under35Pct > 0.0) a.over35Pct else ((1.0 - poissonCdfTotal(3, totalExp)) * 100.0).coerceIn(0.0, 100.0)
            val u35 = if (a.under35Pct > 0.0) a.under35Pct else (100.0 - o35).coerceIn(0.0, 100.0)
            val o45 = if (a.over45Pct > 0.0 || a.under45Pct > 0.0) a.over45Pct else ((1.0 - poissonCdfTotal(4, totalExp)) * 100.0).coerceIn(0.0, 100.0)
            val u45 = if (a.under45Pct > 0.0) a.under45Pct else (100.0 - o45).coerceIn(0.0, 100.0)
            appendLine("• Total de buts attendu : ${String.format(Locale.US, "%.2f", totalExp)}")
            if (a.mostLikelyGoalsRange.isNotBlank()) {
                appendLine("• Fourchette la plus probable : ${a.mostLikelyGoalsRange} (${String.format(Locale.US, "%.1f", a.mostLikelyGoalsRangePct)}%)")
            }
            appendLine("  Ligne | Plus de  | Moins de")
            appendLine("  0.5   | ${String.format(Locale.US, "%5.1f%%", o05)}  | ${String.format(Locale.US, "%5.1f%%", u05)}")
            appendLine("  1.5   | ${String.format(Locale.US, "%5.1f%%", o15)}  | ${String.format(Locale.US, "%5.1f%%", u15)}")
            appendLine("  2.5   | ${String.format(Locale.US, "%5.1f%%", o25)}  | ${String.format(Locale.US, "%5.1f%%", u25)}")
            appendLine("  3.5   | ${String.format(Locale.US, "%5.1f%%", o35)}  | ${String.format(Locale.US, "%5.1f%%", u35)}")
            appendLine("  4.5   | ${String.format(Locale.US, "%5.1f%%", o45)}  | ${String.format(Locale.US, "%5.1f%%", u45)}")
            appendLine("• Plus de 0.5 but : ${String.format(Locale.US, "%.1f", o05)}%  |  Plus de 1.5 buts : ${String.format(Locale.US, "%.1f", o15)}%")
            appendLine("• Plus de 2.5 buts : ${String.format(Locale.US, "%.1f", o25)}% |  Plus de 3.5 buts : ${String.format(Locale.US, "%.1f", o35)}%")
            appendLine("• Moins de 1.5 buts : ${String.format(Locale.US, "%.1f", u15)}% | Moins de 2.5 buts : ${String.format(Locale.US, "%.1f", u25)}%")
            appendLine("• Moins de 3.5 buts : ${String.format(Locale.US, "%.1f", u35)}% | Moins de 4.5 buts : ${String.format(Locale.US, "%.1f", u45)}%")
            appendLine("  (Plus de + Moins de = 100% — modèle Poisson exact, sans garantie)")
            appendLine()
            val bttsYesVal = a.bttsPct.coerceIn(0.0, 100.0)
            val bttsNoVal = if (a.bttsNoPct > 0.0 || bttsYesVal == 100.0) a.bttsNoPct.coerceIn(0.0, 100.0) else (100.0 - bttsYesVal).coerceIn(0.0, 100.0)
            val bttsCheckSum = Math.round((bttsYesVal + bttsNoVal) * 10.0) / 10.0
            appendLine("━━━ BTTS – LES DEUX ÉQUIPES MARQUENT (POISSON 5M) ━━━")
            appendLine("• BTTS OUI : ${String.format(Locale.US, "%.1f", bttsYesVal)}%")
            appendLine("• BTTS NON : ${String.format(Locale.US, "%.1f", bttsNoVal)}%")
            appendLine("• Vérification : OUI + NON = ${String.format(Locale.US, "%.1f", bttsCheckSum)}%")
            appendLine()
            appendLine("══════ 2. CORNERS ══════")
            appendLine("━━━ CORNERS (OVER / UNDER 6.5 → 11.5) ━━━")
            appendLine("• Source : ${a.cornersSource}${if (a.cornersUpdatedAtUtc.isNotBlank()) " • MAJ : ${a.cornersUpdatedAtUtc.take(16).replace("T", " ")} UTC" else ""}")
            if (a.cornersAvailable && a.cornersSummaryText.isNotBlank()) {
                appendLine("• Qualité : ${a.cornersReliability} (modèle indépendant des buts)")
                if (a.cornersTeamAveragesText.isNotBlank()) appendLine("• Moyennes : ${a.cornersTeamAveragesText}")
                appendLine(a.cornersSummaryText)
            } else {
                appendLine("• DONNÉES INDISPONIBLES")
                if (a.cornersNote.isNotBlank()) appendLine("  Motif : ${a.cornersNote}")
                appendLine("  Source : ${a.cornersSource.ifBlank { "football-data.org API V4 (corners non fournis)" }}.")
                appendLine("  Qualité : Indisponible • Intégration prête : API-Football v3 (API_FOOTBALL_KEY).")
                appendLine("  • Plus de 6.5 corners : N/D  |  Moins de 6.5 corners : N/D")
                appendLine("  • Plus de 7.5 corners : N/D  |  Moins de 7.5 corners : N/D")
                appendLine("  • Plus de 8.5 corners : N/D  |  Moins de 8.5 corners : N/D")
                appendLine("  • Plus de 9.5 corners : N/D  |  Moins de 9.5 corners : N/D")
                appendLine("  • Plus de 10.5 corners : N/D |  Moins de 10.5 corners : N/D")
                appendLine("  • Plus de 11.5 corners : N/D |  Moins de 11.5 corners : N/D")
                appendLine("  • Corners 1ère MT : Données insuffisantes")
            }
            appendLine()
            val gridLbl = if (a.gridDimensions.isNotBlank()) " ${a.gridDimensions}" else ""
            appendLine(when { a.exactScores.size >= 10 -> "━━━ TOP 10 SCORES EXACTS (DIXON-COLES$gridLbl) ━━━"; a.exactScores.size >= 5 -> "━━━ TOP 5 SCORES EXACTS (DIXON-COLES$gridLbl) ━━━"; else -> "━━━ 3 SCORES EXACTS ESTIMÉS (DÉCROISSANTS) ━━━" })
            a.exactScores.forEachIndexed { idx, s ->
                appendLine("  #${idx + 1}  ${s.score}   (${s.probability})")
            }
            appendLine()
            appendLine("━━━ INDICE QUALITÉ DONNÉES (PAS UNE PROBA) ━━━")
            appendLine("• Qualité données : ${a.confidencePercent}/100 (${a.confidenceLabel})")
            if (a.forecastConfidencePercent >= 0) {
                val decLbl = if (a.decision.isNotBlank()) " [${a.decision}]" else ""
                appendLine("• Confiance pronostic : ${a.forecastConfidencePercent}/100$decLbl")
                if (a.forecastConfidenceLabel.isNotBlank()) appendLine("• Verdict : ${a.forecastConfidenceLabel}")
            } else if (a.decision.isNotBlank()) {
                appendLine("• Verdict : ${a.decision}")
            }
            if (a.confidenceBreakdownText.isNotBlank()) {
                appendLine("• Détail : ${a.confidenceBreakdownText}")
            }
            appendLine("• Ce n'est jamais une probabilité de victoire.")
            appendLine()
            appendLine("━━━ ANALYSE AUTOMATIQUE (5 DERNIERS MATCHS) ━━━")
            appendLine("• Conseil : ${auto.advice.label} (Indice heuristique : ${auto.confidenceScore}/100)")
            appendLine("• Forme Domicile : ${auto.homeForm.toCircles()} (${auto.homeForm.formPoints} pts)")
            appendLine("• Forme Extérieur : ${auto.awayForm.toCircles()} (${auto.awayForm.formPoints} pts)")
            appendLine("• Victoires Dom chez soi : $hDomPct | Ext dehors : $aExtPct")
            auto.scoreBreakdown.forEach { appendLine("  → $it") }
            appendLine()
            if (a.isBlockedInconsistent) {
                appendLine("⛔ PRONOSTIC BLOQUÉ — DONNÉES INCOHÉRENTES")
                if (a.blockedReasonText.isNotBlank()) appendLine("  ${a.blockedReasonText}")
                appendLine()
            }
            if (a.teamTotalsSummaryText.isNotBlank()) {
                appendLine("━━━ TOTAUX DE BUTS PAR ÉQUIPE ━━━")
                appendLine(a.teamTotalsSummaryText)
                appendLine()
            }
            if (a.handicapAvailable && a.handicapSummaryText.isNotBlank()) {
                appendLine("══════ HANDICAP ASIATIQUE & EUROPÉEN ══════")
                appendLine(a.handicapSummaryText)
                if (a.handicapVipText.isNotBlank()) {
                    appendLine("— Sélections Handicap VIP (équilibrées) —")
                    appendLine(a.handicapVipText)
                }
                appendLine()
            }
            appendLine("══════ 3. PREMIÈRE MI-TEMPS ══════")
            appendLine("━━━ PRONOSTIC PREMIÈRE MI-TEMPS (1ÈRE MT) ━━━")
            if (a.halfTimeAvailable && a.halfTimeSummaryText.isNotBlank()) {
                appendLine("• Sélection : ${a.halfTimePrediction}")
                appendLine(a.halfTimeSummaryText)
                if (a.halfTimeHandicapText.isNotBlank()) {
                    appendLine("— Handicap 1ère MT (score.halfTime officiel) —")
                    appendLine(a.halfTimeHandicapText)
                }
                appendLine("  (${a.halfTimeSourceNote})")
            } else {
                appendLine("• Données insuffisantes")
                appendLine("  (${a.halfTimeSourceNote.ifBlank { "Scores officiels score.halfTime indisponibles — aucun score final utilisé." }})")
            }
            appendLine()
            if (a.indicatorsSummaryText.isNotBlank()) {
                appendLine("━━━ INDICATEURS STATISTIQUES & SOURCES ━━━")
                appendLine(a.indicatorsSummaryText)
                appendLine()
            }
            appendLine("━━━ ATTAQUE, MILIEU & DÉFENSE (/100) ━━━")
            val hMidStr = a.homeTactical.midfield?.let { "$it/100" } ?: "Données indisponibles"
            val aMidStr = a.awayTactical.midfield?.let { "$it/100" } ?: "Données indisponibles"
            appendLine("• Domicile : Attaque ${a.homeTactical.attack}/100 | Défense ${a.homeTactical.defense}/100 | Milieu : $hMidStr")
            appendLine("• Extérieur : Attaque ${a.awayTactical.attack}/100 | Défense ${a.awayTactical.defense}/100 | Milieu : $aMidStr")
            appendLine("• Formules : Att = 44 + 18×Moy.BP | Déf = 92 − 17×Moy.BC (bornes 35–96)")
            appendLine()
            appendLine("━━━ HISTORIQUE DES 5 DERNIERS MATCHS FINISHED ━━━")
            if (a.homeForm.count == 5 && a.awayForm.count == 5) {
                appendLine("✓ Historique complet : 5/5 matchs officiels par équipe.")
            } else {
                appendLine("⚠️ Historique partiel : ${a.homeForm.count}/5 Dom • ${a.awayForm.count}/5 Ext (aucun match inventé).")
            }
            appendLine("• Domicile (${a.homeForm.count}/5M) : ${a.homeForm.formString} • BP ${a.homeForm.goalsFor} (${a.homeForm.avgGoalsFor}/m) / BC ${a.homeForm.goalsAgainst} (${a.homeForm.avgGoalsAgainst}/m)")
            a.homeForm.recentResults.forEach { appendLine("   - $it") }
            appendLine("• Extérieur (${a.awayForm.count}/5M) : ${a.awayForm.formString} • BP ${a.awayForm.goalsFor} (${a.awayForm.avgGoalsFor}/m) / BC ${a.awayForm.goalsAgainst} (${a.awayForm.avgGoalsAgainst}/m)")
            a.awayForm.recentResults.forEach { appendLine("   - $it") }
            appendLine()
            appendLine("ℹ️ ${a.cornersNote}")
            appendLine("⚖️ DRABO73 VIP PRONOS V4.0.7 — LA CONFIANCE RESTE.")
        }
    }

    private fun openPoissonAnalysisDialog(ticket: PronoTicket) {
        val ctx = requireContext()
        val density = resources.displayMetrics.density
        val padH = (16 * density).toInt()
        val padV = (12 * density).toInt()
        val maxScrollH = (resources.displayMetrics.heightPixels * 0.62f).toInt()

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.parseColor("#0D0D12"))
        }
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.parseColor("#15141B"))
            setPadding(padH, padV, padH, padV)
        }
        val tvTitle = TextView(ctx).apply {
            text = "📊 Analyse Poisson — ${ticket.title}"
            textSize = 15f
            setTextColor(resources.getColor(R.color.gold_bright, null))
            setTypeface(null, android.graphics.Typeface.BOLD)
            ellipsize = null
        }
        val tvSubtitle = TextView(ctx).apply {
            text = "Source officielle : football-data.org V4 • LA CONFIANCE RESTE"
            textSize = 11f
            setTextColor(android.graphics.Color.parseColor("#D4AF37"))
            setPadding(0, (4 * density).toInt(), 0, 0)
        }
        val firstLeg = ticket.matches.firstOrNull()
        val intelHomeName = ticket.homeTeamName.ifBlank { firstLeg?.homeTeam.orEmpty() }
        val intelAwayName = ticket.awayTeamName.ifBlank { firstLeg?.awayTeam.orEmpty() }
        val intelMatchId = (firstLeg?.id ?: ticket.id).replace("real_", "").takeIf { it.isNotBlank() && it.all { ch -> ch.isDigit() } }
        val intelCompCode = TeamIntelCompetitionHelper.fromName(ticket.competitionName.ifBlank { firstLeg?.league })
        val btnDialogTeamIntel = TextView(ctx).apply {
            text = "🔎 Renseignements Équipes (5M • Dom/Ext • H2H)"
            textSize = 11.5f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.BLACK)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_gold_gradient)
            setPadding((12 * density).toInt(), (7 * density).toInt(), (12 * density).toInt(), (7 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (8 * density).toInt()
            }
        }
        header.addView(tvTitle)
        header.addView(tvSubtitle)
        if (intelHomeName.isNotBlank() && intelAwayName.isNotBlank()) {
            header.addView(btnDialogTeamIntel)
        }

        val progress = ProgressBar(ctx).apply {
            isIndeterminate = true
            setPadding(0, (8 * density).toInt(), 0, (4 * density).toInt())
        }
        val tvBody = TextView(ctx).apply {
            text = "Chargement de l'analyse Poisson (5 derniers matchs réels)..."
            textSize = 12.5f
            setLineSpacing(4f, 1.18f)
            setTextColor(resources.getColor(R.color.text_white, null))
            setTextIsSelectable(true)
            ellipsize = null
            setPadding(padH, padV, padH, padV)
        }
        val scrollInner = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(progress)
            addView(tvBody)
        }
        val scroll = ScrollView(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#0D0D12"))
            isVerticalScrollBarEnabled = true
            isFillViewport = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                maxScrollH
            )
            addView(scrollInner)
        }
        root.addView(header)
        root.addView(scroll)

        val dialog = AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setView(root)
            .setCancelable(true)
            .setNeutralButton("Réessayer", null)
            .setNegativeButton("💬 WhatsApp") { _, _ ->
                val shareBody = "👑 DRABO73 VIP PRONOS V4.0.7 — « LA CONFIANCE RESTE »\n${ticket.title}\n\n${tvBody.text}"
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=${Uri.encode(shareBody)}")))
                } catch (_: Exception) {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, shareBody)
                    }
                    startActivity(Intent.createChooser(send, "Partager l'analyse"))
                }
            }
            .setPositiveButton("Fermer") { d, _ -> d.dismiss() }
            .create()

        var cooldownWatchJob: Job? = null
        var isRequestRunning = false

        fun refreshDialogRetryButton() {
            val btn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL) ?: return
            val rem = repository.getRemainingCooldownSeconds()
            when {
                isRequestRunning -> {
                    btn.isEnabled = false
                    btn.text = "Chargement..."
                }
                rem > 0 -> {
                    btn.isEnabled = false
                    btn.text = "Réessayer (${rem}s)"
                }
                else -> {
                    btn.isEnabled = true
                    btn.text = "Réessayer"
                }
            }
        }

        fun ensureDialogCooldownWatcher() {
            cooldownWatchJob?.cancel()
            cooldownWatchJob = viewLifecycleOwner.lifecycleScope.launch {
                while (dialog.isShowing && isAdded) {
                    refreshDialogRetryButton()
                    val rem = repository.getRemainingCooldownSeconds()
                    if (rem <= 0 && !isRequestRunning) break
                    delay(1000L)
                }
                if (dialog.isShowing && isAdded) {
                    refreshDialogRetryButton()
                }
            }
        }

        fun loadAnalysis(forceRefresh: Boolean = false) {
            val rem = repository.getRemainingCooldownSeconds()
            if (rem > 0) {
                progress.visibility = View.GONE
                tvBody.text = "⏳ Limitation API HTTP 429 active : veuillez patienter ${rem}s avant de réessayer."
                ensureDialogCooldownWatcher()
                startScreenCooldownCountdown()
                return
            }
            isRequestRunning = true
            refreshDialogRetryButton()
            progress.visibility = View.VISIBLE
            tvBody.text = "Chargement de l'analyse Poisson sur football-data.org v4..."
            viewLifecycleOwner.lifecycleScope.launch {
                val legs = if (ticket.matches.isNotEmpty()) ticket.matches.take(3) else emptyList()
                val textResult: String
                var anyCooldown = false
                if (legs.size <= 1) {
                    val res = repository.fetchMatchAnalysisWithMeta(ticket, forceRefresh = forceRefresh)
                    anyCooldown = res.retryAfterSeconds > 0 || repository.getRemainingCooldownSeconds() > 0
                    textResult = when {
                        res.detail != null -> formatAnalysisText(res.detail)
                        else -> "❌ ${res.errorMessage ?: "Erreur de chargement de l'analyse."}\n\nUtilisez « Réessayer » une fois le délai écoulé."
                    }
                } else {
                    val sb = StringBuilder()
                    sb.appendLine("${ticket.competitionName} • ${legs.size} SÉLECTIONS OFFICIELLES")
                    sb.appendLine(ticket.pronosticSummary)
                    sb.appendLine()
                    legs.forEachIndexed { idx, leg ->
                        val legTicket = ticket.copy(id = "real_${leg.id}", title = "${leg.homeTeam} vs ${leg.awayTeam}", matches = listOf(leg))
                        val res = repository.fetchMatchAnalysisWithMeta(legTicket, forceRefresh = forceRefresh)
                        if (res.retryAfterSeconds > 0 || repository.getRemainingCooldownSeconds() > 0) {
                            anyCooldown = true
                        }
                        sb.appendLine("══════ SÉLECTION #${idx + 1} : ${leg.homeTeam} vs ${leg.awayTeam} ══════")
                        sb.appendLine("• Choix : ${leg.prediction}")
                        if (res.detail != null) {
                            sb.appendLine(formatAnalysisText(res.detail))
                        } else {
                            sb.appendLine("ℹ️ ${res.errorMessage ?: "Analyse 5M indisponible"}")
                        }
                        sb.appendLine()
                    }
                    textResult = sb.toString().trim()
                }
                isRequestRunning = false
                if (!dialog.isShowing || !isAdded) return@launch
                progress.visibility = View.GONE
                tvBody.text = textResult
                refreshDialogRetryButton()
                if (anyCooldown) {
                    ensureDialogCooldownWatcher()
                    startScreenCooldownCountdown()
                }
            }
        }

        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.parseColor("#0D0D12")))
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(resources.getColor(R.color.gold_bright, null))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(resources.getColor(R.color.status_won, null))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(resources.getColor(R.color.gold_bright, null))
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                if (!isRequestRunning && repository.getRemainingCooldownSeconds() == 0) {
                    loadAnalysis(forceRefresh = true)
                } else {
                    refreshDialogRetryButton()
                }
            }
            loadAnalysis(forceRefresh = false)
        }
        dialog.setOnDismissListener {
            cooldownWatchJob?.cancel()
        }
        btnDialogTeamIntel.setOnClickListener {
            dialog.dismiss()
            (activity as? MainActivity)?.openTeamIntelligence(
                matchId = intelMatchId,
                homeId = ticket.homeTeamId,
                homeName = intelHomeName,
                awayId = ticket.awayTeamId,
                awayName = intelAwayName,
                competitionCode = intelCompCode
            )
        }
        dialog.show()
    }

    private fun setupFilters() {
        binding.chipAll.setOnClickListener {
            selectedCategory = null
            highlightChip(binding.chipAll)
            filterTickets()
        }
        binding.chipSafe.setOnClickListener {
            selectedCategory = TicketCategory.SAFE
            highlightChip(binding.chipSafe)
            filterTickets()
        }
        binding.chipVipGold.setOnClickListener {
            selectedCategory = TicketCategory.VIP_GOLD
            highlightChip(binding.chipVipGold)
            filterTickets()
        }
        binding.chipFun.setOnClickListener {
            selectedCategory = TicketCategory.FUN
            highlightChip(binding.chipFun)
            filterTickets()
        }
    }

    private fun highlightChip(selectedView: View) {
        val chips = listOf(binding.chipAll, binding.chipSafe, binding.chipVipGold, binding.chipFun)
        for (chip in chips) {
            if (chip == selectedView) {
                chip.setBackgroundResource(R.drawable.bg_chip_selected)
                (chip as? TextView)?.setTextColor(resources.getColor(android.R.color.black, null))
            } else {
                chip.setBackgroundResource(R.drawable.bg_chip_unselected)
                (chip as? TextView)?.setTextColor(resources.getColor(R.color.text_secondary, null))
            }
        }
    }

    private fun loadData(forceRefresh: Boolean = false) {
        val b = _binding ?: return
        val rem = repository.getRemainingCooldownSeconds()
        if (rem > 0) {
            b.swipeRefresh.isRefreshing = false
            b.progressMatches.visibility = View.GONE
            lastErrorMessage = "⏳ Limitation API HTTP 429 active : réessayez dans ${rem}s."
            b.tvMatchesNotice.text = lastErrorMessage
            b.tvMatchesNotice.visibility = View.VISIBLE
            startScreenCooldownCountdown()
            return
        }
        // Affichage instantané du cache local réel (zéro écran bloqué sur Infinix Android 12)
        if (!forceRefresh && allTickets.isEmpty()) {
            val cachedSnap = repository.loadDiskCachedMatches()
            if (cachedSnap != null && cachedSnap.tickets.isNotEmpty()) {
                if (cachedSnap.serverTodayOuagaKey.isNotBlank()) {
                    serverTodayOuagaKey = cachedSnap.serverTodayOuagaKey
                }
                allTickets = cachedSnap.tickets.distinctBy { it.id }
                lastSyncLabel = if (cachedSnap.lastSyncedGmt.isNotBlank()) "${cachedSnap.lastSyncedGmt} (cache)" else "cache"
                lastErrorMessage = null
                lastAnalysesNotice = cachedSnap.analysesNotice
                applyModeHeader()
                buildFeaturedCarousel(allTickets)
                buildDateStrip(allTickets)
                filterTickets()
            }
        }
        isLoadingNow = true
        updateRefreshButtonState()
        b.progressMatches.visibility = if (allTickets.isEmpty()) View.VISIBLE else View.GONE
        if (allTickets.isEmpty()) {
            b.tvMatchesNotice.visibility = View.GONE
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = repository.loadUpcomingAndAnalyses(forceRefresh = forceRefresh)
                if (!isAdded) return@launch
                if (result.serverTodayOuagaKey.isNotBlank()) {
                    serverTodayOuagaKey = result.serverTodayOuagaKey
                }
                allTickets = result.tickets.distinctBy { it.id }
                lastErrorMessage = result.errorMessage
                lastAnalysesNotice = result.analysesNotice
                lastSyncLabel = result.lastSyncedGmt
                lastLoadedAtMs = System.currentTimeMillis()
                if (result.retryAfterSeconds > 0 || repository.getRemainingCooldownSeconds() > 0) {
                    startScreenCooldownCountdown()
                }
                applyModeHeader()
                buildFeaturedCarousel(allTickets)
                buildDateStrip(allTickets)
                filterTickets()
            } finally {
                isLoadingNow = false
                val currentBinding = _binding
                if (currentBinding != null) {
                    currentBinding.progressMatches.visibility = View.GONE
                    currentBinding.swipeRefresh.isRefreshing = false
                    updateRefreshButtonState()
                }
            }
        }
    }

    private fun filterTickets() {
        val b = _binding ?: return

        val geoFilteredAll = allTickets.filter { ticketMatchesGeoFilter(it) }
        val dateFiltered = if (selectedDateKey == null) {
            geoFilteredAll
        } else {
            geoFilteredAll.filter { it.dateKey == selectedDateKey }
        }

        val combinedList = if (currentMode == MODE_COMBINES || selectedCategory == TicketCategory.FUN) {
            buildCombinedTicketsFromReal(dateFiltered)
        } else {
            emptyList()
        }

        val filtered: List<PronoTicket> = when {
            currentMode == MODE_COMBINES -> combinedList
            selectedCategory == TicketCategory.VIP_GOLD -> dateFiltered.sortedWith(
                compareByDescending<PronoTicket> { it.hasAnalysis5m }
                    .thenByDescending { it.confidencePercent }
                    .thenBy { getCompetitionPriority(it.competitionName) }
            )
            selectedCategory == TicketCategory.FUN -> {
                if (combinedList.isNotEmpty()) combinedList
                else dateFiltered.filter { it.isVipOnly || it.confidencePercent >= 65 }
            }
            else -> dateFiltered.sortedWith(
                compareBy<PronoTicket> { getCompetitionPriority(it.competitionName) }
                    .thenBy { it.competitionName }
                    .thenBy { it.dateKey }
                    .thenBy { it.kickoffTime }
            )
        }

        val todayKeyNow = getTodayOuagaDateKey()
        val nextMatchDayKey = allTickets
            .mapNotNull { it.dateKey.takeIf { dk -> dk.isNotBlank() && dk > todayKeyNow } }
            .distinct()
            .sorted()
            .firstOrNull()
        val nextMatchDayCount = if (nextMatchDayKey != null) allTickets.count { it.dateKey == nextMatchDayKey } else 0
        val nextMatchInfo = if (nextMatchDayKey != null) {
            " Reprise dès ${formatDateChipLabel(nextMatchDayKey)} ($nextMatchDayCount matchs) • ${allTickets.size} au total."
        } else {
            ""
        }
        val fallbackNextDayMatches: List<PronoTicket> =
            if (currentMode != MODE_COMBINES && selectedDateKey == todayKeyNow && filtered.isEmpty() && nextMatchDayKey != null) {
                allTickets
                    .filter { it.dateKey == nextMatchDayKey }
                    .sortedWith(
                        compareBy<PronoTicket> { getCompetitionPriority(it.competitionName) }
                            .thenBy { it.competitionName }
                            .thenBy { it.kickoffTime }
                    )
            } else {
                emptyList()
            }
        val noticeText: String? = when {
            lastErrorMessage != null -> "⚠️ Erreur serveur / API : $lastErrorMessage"
            allTickets.isEmpty() ->
                "Aucun match officiel disponible sur football-data.org v4 (compétitions autorisées) pour le moment. Aucun match fictif généré. Appuyez sur « ↻ Actualiser matchs & analyses »."
            currentMode != MODE_COMBINES && selectedDateKey == todayKeyNow && filtered.isEmpty() ->
                "0 match officiel aujourd'hui (${todayKeyNow.substring(8, 10)}/${todayKeyNow.substring(5, 7)} — GMT Africa/Ouagadougou) sur football-data.org v4 (aucun match fictif généré).$nextMatchInfo\nCi-dessous : prochaine journée disponible • Appuyez ici pour tout afficher (${allTickets.size})."
            currentMode != MODE_COMBINES && selectedDateKey != null && selectedDateKey != todayKeyNow && filtered.isEmpty() ->
                "0 match officiel programmé le ${formatDateChipLabel(selectedDateKey!!)} (GMT Africa/Ouagadougou) sur football-data.org v4.\nAppuyez ici pour voir toutes les dates (${allTickets.size})."
            currentMode == MODE_COMBINES && filtered.isEmpty() ->
                "Appuyez sur des matchs dans « Football » ou « Analyses » pour précharger leurs probabilités Poisson 5M et assembler les Coupons Sécurité / Duo / Trio."
            selectedCategory == TicketCategory.VIP_GOLD && filtered.none { it.hasAnalysis5m } ->
                lastAnalysesNotice
                    ?: "Appuyez sur n'importe quel match ci-dessous pour charger son analyse statistique 5M en direct (5 derniers matchs terminés football-data.org v4)."
            selectedCategory == TicketCategory.VIP_GOLD && lastAnalysesNotice != null ->
                lastAnalysesNotice
            selectedCategory == TicketCategory.FUN && filtered.isEmpty() ->
                "Aucun combiné VIP haute confiance disponible sur cette date. Consultez « Analyses » ou appuyez sur Actualiser."
            else -> null
        }

        if (noticeText != null) {
            b.tvMatchesNotice.text = noticeText
            b.tvMatchesNotice.visibility = View.VISIBLE
        } else {
            b.tvMatchesNotice.visibility = View.GONE
        }

        val isVipNow = Drabo73Application.instance.preferencesManager.isVip
        val showSplitSections = currentMode != MODE_COMBINES &&
            selectedCategory != TicketCategory.FUN &&
            lastErrorMessage == null &&
            allTickets.isNotEmpty() &&
            (selectedDateKey == null || selectedDateKey == todayKeyNow)

        if (showSplitSections) {
            val todayMatches = geoFilteredAll
                .filter { it.dateKey == todayKeyNow }
                .sortedWith(
                    compareBy<PronoTicket> { getCompetitionPriority(it.competitionName) }
                        .thenBy { it.competitionName }
                        .thenBy { it.kickoffTime }
                )
            val upcomingMatches = geoFilteredAll
                .filter { it.dateKey > todayKeyNow }
                .sortedWith(
                    compareBy<PronoTicket> { it.dateKey }
                        .thenBy { getCompetitionPriority(it.competitionName) }
                        .thenBy { it.competitionName }
                        .thenBy { it.kickoffTime }
                )

            val todayDateShort = if (todayKeyNow.length == 10) {
                "${todayKeyNow.substring(8, 10)}/${todayKeyNow.substring(5, 7)}"
            } else ""
            b.tvTodaySectionHeader.text = "⚽ AUJOURD'HUI • $todayDateShort (${todayMatches.size})"
            b.tvTodaySectionHeader.visibility = View.VISIBLE
            if (todayMatches.isNotEmpty()) {
                b.tvTodaySectionEmpty.visibility = View.GONE
                b.rvTodayMatches.visibility = View.VISIBLE
                todayAdapter.submitList(todayMatches, isVipNow)
            } else {
                b.rvTodayMatches.visibility = View.GONE
                todayAdapter.submitList(emptyList(), isVipNow)
                b.tvTodaySectionEmpty.text = "0 match officiel aujourd'hui (GMT Africa/Ouagadougou) sur football-data.org v4 — aucun match fictif généré. Consultez les prochains matchs officiels ci-dessous."
                b.tvTodaySectionEmpty.visibility = View.VISIBLE
            }

            if (upcomingMatches.isNotEmpty()) {
                b.tvUpcomingSectionHeader.text = "📅 DEMAIN & JOURS SUIVANTS (${upcomingMatches.size})"
                b.tvUpcomingSectionHeader.visibility = View.VISIBLE
                b.rvUpcomingMatches.visibility = View.VISIBLE
                upcomingAdapter.submitList(upcomingMatches, isVipNow)
            } else {
                b.tvUpcomingSectionHeader.visibility = View.GONE
                b.rvUpcomingMatches.visibility = View.GONE
                upcomingAdapter.submitList(emptyList(), isVipNow)
            }

            b.rvPronoTickets.visibility = View.GONE
            adapter.submitList(emptyList(), isVipNow)
        } else {
            b.tvTodaySectionHeader.visibility = View.GONE
            b.tvTodaySectionEmpty.visibility = View.GONE
            b.rvTodayMatches.visibility = View.GONE
            b.tvUpcomingSectionHeader.visibility = View.GONE
            b.rvUpcomingMatches.visibility = View.GONE
            todayAdapter.submitList(emptyList(), isVipNow)
            upcomingAdapter.submitList(emptyList(), isVipNow)

            val displayList = if (fallbackNextDayMatches.isNotEmpty()) fallbackNextDayMatches else filtered
            b.rvPronoTickets.visibility = View.VISIBLE
            adapter.submitList(displayList, isVipNow)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        screenCooldownJob?.cancel()
        autoRefreshJob?.cancel()
        worldFilterStrip = null
        worldFilterContainer = null
        _binding = null
    }

    private fun setupCustomAnalysisCard() {
        val b = _binding ?: return
        b.cardCustomAnalysis.visibility = if (currentMode == MODE_ANALYSES) View.VISIBLE else View.GONE
        b.btnAnalyzeCustomMatch.setOnClickListener {
            runCustomAnalysis(null, null)
        }
    }

    private fun runCustomAnalysis(homeId: Int?, awayId: Int?) {
        val b = _binding ?: return
        val hName = b.etCustomHomeTeam.text?.toString()?.trim().orEmpty()
        val aName = b.etCustomAwayTeam.text?.toString()?.trim().orEmpty()
        if (homeId == null && hName.length < 2) {
            b.tvCustomAnalysisResult.text = "⚠️ Saisissez le nom de l'équipe à domicile (min 2 caractères)."
            b.tvCustomAnalysisResult.visibility = View.VISIBLE
            return
        }
        if (awayId == null && aName.length < 2) {
            b.tvCustomAnalysisResult.text = "⚠️ Saisissez le nom de l'équipe à l'extérieur (min 2 caractères)."
            b.tvCustomAnalysisResult.visibility = View.VISIBLE
            return
        }
        b.btnAnalyzeCustomMatch.isEnabled = false
        b.progressCustomAnalysis.visibility = View.VISIBLE
        b.tvCustomAnalysisResult.visibility = View.GONE
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val res = repository.analyzeCustomMatchup(hName, aName, homeId, awayId)
                val cb = _binding ?: return@launch
                if (res.status == "AMBIGUOUS") {
                    val hNames = res.homeCandidates.joinToString(", ") { it.name }
                    val aNames = res.awayCandidates.joinToString(", ") { it.name }
                    cb.tvCustomAnalysisResult.text = "ℹ️ " + (res.message ?: "Plusieurs équipes correspondent.") +
                        (if (hNames.isNotBlank()) "\nDom : " + hNames else "") +
                        (if (aNames.isNotBlank()) "\nExt : " + aNames else "")
                    cb.tvCustomAnalysisResult.visibility = View.VISIBLE
                } else if (!res.success) {
                    if (res.retryAfterSeconds > 0) startScreenCooldownCountdown()
                    cb.tvCustomAnalysisResult.text = "⚠️ " + (res.message ?: "Erreur lors de l'analyse.")
                    cb.tvCustomAnalysisResult.visibility = View.VISIBLE
                } else {
                    val sb = StringBuilder()
                    sb.append(res.homeTeam?.name ?: hName).append(" vs ").append(res.awayTeam?.name ?: aName)
                    if (!res.reliabilityWarning.isNullOrBlank()) {
                        sb.append("\n⚠️ ").append(res.reliabilityWarning)
                    } else if (res.complete5Matches) {
                        sb.append("\n✅ 5/5 derniers matchs officiels terminés vérifiés.")
                    }
                    if (!res.insufficientData) {
                        sb.append("\n1 / N / 2 : ").append(res.probHome).append(" | ").append(res.probDraw).append(" | ").append(res.probAway)
                        sb.append("\nDouble chance : 1X ").append(res.dc1X).append(" • X2 ").append(res.dcX2).append(" • 12 ").append(res.dc12)
                        sb.append("\nButs att. : ").append(res.expectedTotalGoals).append(" • +1,5 ").append(res.over15).append(" • +2,5 ").append(res.over25)
                        if (res.halfTimeSummary.isNotBlank()) {
                            sb.append("\n1ère MT : ").append(res.halfTimeSummary)
                        } else {
                            sb.append("\n1ère MT : ").append(res.halfTimeStatus)
                        }
                        sb.append("\nBTTS : OUI ").append(res.bttsYes).append(" • NON ").append(res.bttsNo)
                        if (res.exactScores.isNotEmpty()) {
                            sb.append("\nScores exacts : ").append(res.exactScores.joinToString(" | ") { it.first + " (" + it.second + ")" })
                        }
                        sb.append("\nDom BP/BC : ").append(res.homeAvgFor).append("/").append(res.homeAvgAgainst).append(" (").append(res.homeFormText).append(")")
                        sb.append("\nExt BP/BC : ").append(res.awayAvgFor).append("/").append(res.awayAvgAgainst).append(" (").append(res.awayFormText).append(")")
                    }
                    sb.append("\n━━━ CORNERS VIP (6.5 → 11.5) ━━━")
                    if (res.cornersAvailable && res.cornersSummaryText.isNotBlank()) {
                        sb.append("\nQualité : ").append(res.cornersReliability).append("\n").append(res.cornersSummaryText)
                    } else {
                        sb.append("\n").append(res.cornersStatusLabel)
                        if (res.cornersNote.isNotBlank()) sb.append(" : ").append(res.cornersNote)
                    }
                    sb.append("\n").append(res.disclaimer)
                    cb.tvCustomAnalysisResult.text = sb.toString()
                    cb.tvCustomAnalysisResult.visibility = View.VISIBLE
                }
            } finally {
                _binding?.let {
                    it.btnAnalyzeCustomMatch.isEnabled = true
                    it.progressCustomAnalysis.visibility = View.GONE
                }
            }
        }
    }
}
