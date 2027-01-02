package com.drabo73.vip.pronos.ui.teamintel

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.result.contract.ActivityResultContracts
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import coil.load
import coil.request.CachePolicy
import com.drabo73.vip.pronos.R
import com.drabo73.vip.pronos.data.model.IntelH2HSummary
import com.drabo73.vip.pronos.data.model.IntelMatchItem
import com.drabo73.vip.pronos.data.model.IntelSplitStats
import com.drabo73.vip.pronos.data.model.TeamIntelComparison
import com.drabo73.vip.pronos.data.model.TeamIntelCompetitionHelper
import com.drabo73.vip.pronos.data.model.TeamIntelProfile
import com.drabo73.vip.pronos.data.model.TeamIntelSearchOption
import com.drabo73.vip.pronos.data.repository.TeamIntelligenceRepository
import com.drabo73.vip.pronos.databinding.FragmentTeamIntelligenceBinding
import kotlinx.coroutines.launch
import java.util.Locale

class TeamIntelligenceFragment : Fragment() {

    companion object {
        private const val ARG_MATCH_ID = "arg_match_id"
        private const val ARG_HOME_ID = "arg_home_id"
        private const val ARG_HOME_NAME = "arg_home_name"
        private const val ARG_AWAY_ID = "arg_away_id"
        private const val ARG_AWAY_NAME = "arg_away_name"
        private const val ARG_COMP_CODE = "arg_comp_code"

        fun newInstance(
            matchId: String? = null,
            homeId: Long = 0L,
            homeName: String? = null,
            awayId: Long = 0L,
            awayName: String? = null,
            competitionCode: String? = null
        ): TeamIntelligenceFragment {
            return TeamIntelligenceFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_MATCH_ID, matchId)
                    putLong(ARG_HOME_ID, homeId)
                    putString(ARG_HOME_NAME, homeName)
                    putLong(ARG_AWAY_ID, awayId)
                    putString(ARG_AWAY_NAME, awayName)
                    putString(ARG_COMP_CODE, competitionCode)
                }
            }
        }
    }

    private var _binding: FragmentTeamIntelligenceBinding? = null
    private val binding get() = _binding!!

    private val repository = TeamIntelligenceRepository()

    private var selectedMatchId: String? = null
    private var selectedHomeId: Long? = null
    private var selectedAwayId: Long? = null
    private var suppressTextReset = false
    private var isLoading = false
    private var latestComparison: TeamIntelComparison? = null
    private var showAllHomeMatches = false
    private var showAllAwayMatches = false
    private var lastOcrBase64: String? = null
    private var lastOcrBitmap: Bitmap? = null

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            processPickedImageUri(uri)
        }
    }

    private val takePhotoLauncher = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap: Bitmap? ->
        if (bitmap != null) {
            processPickedBitmap(bitmap)
        }
    }

    private val competitions = TeamIntelCompetitionHelper.supportedCompetitions

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTeamIntelligenceBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupCompetitionSpinner()
        setupListeners()

        val args = arguments
        selectedMatchId = args?.getString(ARG_MATCH_ID)?.takeIf { it.isNotBlank() }
        val initHomeId = args?.getLong(ARG_HOME_ID, 0L) ?: 0L
        val initAwayId = args?.getLong(ARG_AWAY_ID, 0L) ?: 0L
        val initHomeName = args?.getString(ARG_HOME_NAME)?.trim().orEmpty()
        val initAwayName = args?.getString(ARG_AWAY_NAME)?.trim().orEmpty()
        val initCompCode = args?.getString(ARG_COMP_CODE)?.trim()?.uppercase().orEmpty()

        suppressTextReset = true
        if (initHomeName.isNotBlank()) binding.etIntelHomeTeam.setText(initHomeName)
        if (initAwayName.isNotBlank()) binding.etIntelAwayTeam.setText(initAwayName)
        suppressTextReset = false

        selectedHomeId = initHomeId.takeIf { it > 0L }
        selectedAwayId = initAwayId.takeIf { it > 0L }

        if (initCompCode.isNotBlank()) {
            val idx = competitions.indexOfFirst { it.first.equals(initCompCode, ignoreCase = true) }
            if (idx >= 0) binding.spinnerIntelCompetition.setSelection(idx)
        }
        updateSelectionHint()

        if ((selectedHomeId != null || initHomeName.isNotBlank()) && (selectedAwayId != null || initAwayName.isNotBlank())) {
            runComparison(forceRefresh = false)
        }
    }

    private fun setupCompetitionSpinner() {
        val labels = competitions.map { it.second }
        val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, labels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spinnerIntelCompetition.adapter = adapter
    }

    private fun setupListeners() {
        binding.btnIntelBack.setOnClickListener {
            parentFragmentManager.popBackStack()
        }
        binding.swipeRefreshIntel.setColorSchemeColors(Color.parseColor("#D4AF37"))
        binding.swipeRefreshIntel.setOnRefreshListener {
            runComparison(forceRefresh = true)
        }
        binding.etIntelHomeTeam.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!suppressTextReset) {
                    selectedHomeId = null
                    updateSelectionHint()
                }
            }
        })
        binding.etIntelAwayTeam.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!suppressTextReset) {
                    selectedAwayId = null
                    updateSelectionHint()
                }
            }
        })
        binding.btnIntelImportScreenshot.setOnClickListener {
            openCaptureSourceChooser()
        }
        binding.btnIntelRetryOcr.setOnClickListener {
            val cached = lastOcrBase64
            if (!cached.isNullOrBlank()) {
                runOcrExtraction(cached, forceRefresh = true)
            } else {
                openCaptureSourceChooser()
            }
        }
        binding.btnIntelSearchHome.setOnClickListener {
            searchAndPickTeam(isHome = true)
        }
        binding.btnIntelSearchAway.setOnClickListener {
            searchAndPickTeam(isHome = false)
        }
        binding.btnIntelCompare.setOnClickListener {
            runComparison(forceRefresh = false)
        }
        binding.btnIntelRefresh.setOnClickListener {
            runComparison(forceRefresh = true)
        }
        binding.btnIntelShareWhatsApp.setOnClickListener {
            shareComparisonOnWhatsApp()
        }
    }

    private fun updateSelectionHint() {
        val b = _binding ?: return
        val hInfo = selectedHomeId?.let { "Dom ID #$it" } ?: "Dom : recherche auto"
        val aInfo = selectedAwayId?.let { "Ext ID #$it" } ?: "Ext : recherche auto"
        val mInfo = selectedMatchId?.takeIf { it.isNotBlank() }?.let { " • Match #$it" } ?: ""
        b.tvIntelSelectionHint.text = "$hInfo | $aInfo$mInfo"
    }

    private fun selectedCompetitionCode(): String? {
        val pos = binding.spinnerIntelCompetition.selectedItemPosition
        return competitions.getOrNull(pos)?.first?.takeIf { it.isNotBlank() }
    }

    private fun searchAndPickTeam(isHome: Boolean) {
        val b = _binding ?: return
        val query = (if (isHome) b.etIntelHomeTeam.text else b.etIntelAwayTeam.text)?.toString()?.trim().orEmpty()
        if (query.length < 2) {
            showNotice("⚠️ Saisissez au moins 2 caractères avant de lancer la recherche officielle.")
            return
        }
        setLoading(true)
        viewLifecycleOwner.lifecycleScope.launch {
            val res = repository.searchTeams(query, forceRefresh = false)
            if (!isAdded || _binding == null) return@launch
            setLoading(false)
            if (!res.success || res.data == null) {
                showNotice("⚠️ ${res.errorMessage ?: "Recherche indisponible."}")
                return@launch
            }
            val options = res.data
            if (options.isEmpty()) {
                showNotice("ℹ️ Aucune équipe officielle trouvée pour « $query ».")
                return@launch
            }
            showTeamPickerDialog(options, isHome)
        }
    }

    private fun showTeamPickerDialog(options: List<TeamIntelSearchOption>, isHome: Boolean) {
        val labels = options.map { opt ->
            val src = if (opt.sourceKind == "MANUAL") "[MANUEL]" else "[AUTO]"
            val comp = opt.competitionName ?: opt.competitionCode ?: ""
            val suffix = if (comp.isNotBlank()) " — $comp" else ""
            "$src ${opt.name}$suffix"
        }.toTypedArray()

        AlertDialog.Builder(requireContext(), R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle(if (isHome) "Choisir l'équipe à domicile" else "Choisir l'équipe à l'extérieur")
            .setItems(labels) { _, which ->
                val chosen = options[which]
                suppressTextReset = true
                if (isHome) {
                    binding.etIntelHomeTeam.setText(chosen.name)
                    selectedHomeId = chosen.id?.takeIf { it > 0L }
                } else {
                    binding.etIntelAwayTeam.setText(chosen.name)
                    selectedAwayId = chosen.id?.takeIf { it > 0L }
                }
                suppressTextReset = false
                if (!chosen.competitionCode.isNullOrBlank() && selectedCompetitionCode() == null) {
                    val idx = competitions.indexOfFirst { it.first.equals(chosen.competitionCode, ignoreCase = true) }
                    if (idx >= 0) binding.spinnerIntelCompetition.setSelection(idx)
                }
                updateSelectionHint()
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun runComparison(forceRefresh: Boolean) {
        val b = _binding ?: return
        if (isLoading) return
        val hName = b.etIntelHomeTeam.text?.toString()?.trim().orEmpty()
        val aName = b.etIntelAwayTeam.text?.toString()?.trim().orEmpty()
        if (selectedHomeId == null && hName.length < 2) {
            b.swipeRefreshIntel.isRefreshing = false
            showNotice("⚠️ Indiquez l'équipe à domicile (min 2 caractères).")
            return
        }
        if (selectedAwayId == null && aName.length < 2) {
            b.swipeRefreshIntel.isRefreshing = false
            showNotice("⚠️ Indiquez l'équipe à l'extérieur (min 2 caractères).")
            return
        }

        isLoading = true
        setLoading(true)
        b.tvIntelNotice.visibility = View.GONE

        viewLifecycleOwner.lifecycleScope.launch {
            var resolvedHomeId = selectedHomeId
            var resolvedAwayId = selectedAwayId
            var resolvedHomeName = hName
            var resolvedAwayName = aName
            var resolvedComp = selectedCompetitionCode()

            // Résolution auto d'ID football-data.org V4 si non encore sélectionné
            if (resolvedHomeId == null && hName.length >= 2) {
                val sr = repository.searchTeams(hName, forceRefresh = false)
                val firstAuto = sr.data?.firstOrNull { it.sourceKind == "AUTO" && (it.id ?: 0L) > 0L }
                if (firstAuto != null) {
                    resolvedHomeId = firstAuto.id
                    resolvedHomeName = firstAuto.name
                    if (resolvedComp == null) resolvedComp = firstAuto.competitionCode
                }
            }
            if (resolvedAwayId == null && aName.length >= 2) {
                val sr = repository.searchTeams(aName, forceRefresh = false)
                val firstAuto = sr.data?.firstOrNull { it.sourceKind == "AUTO" && (it.id ?: 0L) > 0L }
                if (firstAuto != null) {
                    resolvedAwayId = firstAuto.id
                    resolvedAwayName = firstAuto.name
                    if (resolvedComp == null) resolvedComp = firstAuto.competitionCode
                }
            }

            if (!isAdded || _binding == null) {
                isLoading = false
                return@launch
            }

            selectedHomeId = resolvedHomeId
            selectedAwayId = resolvedAwayId
            updateSelectionHint()

            val res = repository.compareTeams(
                homeId = resolvedHomeId,
                homeName = resolvedHomeName,
                awayId = resolvedAwayId,
                awayName = resolvedAwayName,
                competitionCode = resolvedComp,
                matchId = selectedMatchId,
                limit = 10,
                forceRefresh = forceRefresh
            )
            isLoading = false
            if (!isAdded || _binding == null) return@launch
            setLoading(false)
            binding.swipeRefreshIntel.isRefreshing = false

            if (!res.success || res.data == null) {
                showNotice("❌ ${res.errorMessage ?: "Impossible de récupérer les renseignements."}")
                binding.llIntelResults.visibility = View.GONE
                return@launch
            }

            latestComparison = res.data
            showAllHomeMatches = false
            showAllAwayMatches = false
            renderComparison(res.data)
        }
    }

    private fun setLoading(loading: Boolean) {
        val b = _binding ?: return
        b.progressIntel.visibility = if (loading) View.VISIBLE else View.GONE
        b.btnIntelCompare.isEnabled = !loading
        b.btnIntelRefresh.isEnabled = !loading
        b.btnIntelSearchHome.isEnabled = !loading
        b.btnIntelSearchAway.isEnabled = !loading
    }

    private fun showNotice(msg: String) {
        val b = _binding ?: return
        b.tvIntelNotice.text = msg
        b.tvIntelNotice.visibility = View.VISIBLE
    }

    private fun renderComparison(data: TeamIntelComparison) {
        val b = _binding ?: return
        b.llIntelResults.visibility = View.VISIBLE

        if (data.warnings.isNotEmpty()) {
            showNotice(data.warnings.joinToString("\n") { "ℹ️ $it" })
        } else if (data.insufficientData && !data.reason.isNullOrBlank()) {
            showNotice("⚠️ ${data.reason}")
        } else {
            b.tvIntelNotice.visibility = View.GONE
        }

        renderComparisonSummaryCard(b.llIntelComparisonCard, data)
        renderTeamCard(b.llIntelHomeCard, data.homeTeam, isHome = true, data = data)
        renderTeamCard(b.llIntelAwayCard, data.awayTeam, isHome = false, data = data)
        renderH2HCard(b.llIntelH2HCard, data.h2h, data.homeTeam.teamName, data.awayTeam.teamName)
        b.tvIntelDisclaimer.text = data.disclaimer
    }

    private fun renderComparisonSummaryCard(container: LinearLayout, data: TeamIntelComparison) {
        container.removeAllViews()
        val eng = data.engineIntegration
        val mixLabel = when (eng?.dataMix?.uppercase()) {
            "AUTO_ONLY" -> "AUTO (football-data.org v4)"
            "AUTO_PLUS_MANUAL", "HYBRID" -> "AUTO + MANUEL"
            "MANUAL_ONLY" -> "MANUEL"
            "FALLBACK_AUTO" -> "COMPATIBILITÉ AUTO"
            else -> "INDISPONIBLE"
        }

        container.addView(buildTitleRow("COMPARAISON & MOTEUR VIP", mixLabel))
        data.competitionName?.takeIf { it.isNotBlank() }?.let {
            container.addView(buildMetaText("Compétition : $it"))
        }

        val cmp = data.comparison
        if (cmp != null) {
            container.addView(buildDivider())
            container.addView(buildKeyValueRow("Force offensive", "${fmt(cmp.homeAttackRating)} vs ${fmt(cmp.awayAttackRating)}"))
            container.addView(buildKeyValueRow("Force défensive", "${fmt(cmp.homeDefenseRating)} vs ${fmt(cmp.awayDefenseRating)}"))
            container.addView(buildKeyValueRow("Forme récente", "${fmtPct(cmp.homeFormPct)} vs ${fmtPct(cmp.awayFormPct)}"))
            container.addView(buildKeyValueRow("Régularité", "${fmtPct(cmp.homeRegularityPct)} vs ${fmtPct(cmp.awayRegularityPct)}"))
            container.addView(buildKeyValueRow("Avantage domicile", cmp.homeAdvantageFactor?.let { "×${fmt(it)}" } ?: "INDISPONIBLE"))
            cmp.homeAdvantageNote?.takeIf { it.isNotBlank() }?.let {
                container.addView(buildMetaText(it))
            }
        }

        val pred = data.predictions
        if (pred != null && pred.available) {
            container.addView(buildDivider())
            container.addView(buildSectionLabel("ESTIMATIONS STATISTIQUES (DIXON-COLES)"))
            container.addView(
                buildKeyValueRow(
                    "Buts attendus (λ)",
                    "Dom ${fmt(pred.expectedHomeGoals)} | Ext ${fmt(pred.expectedAwayGoals)} | Tot ${fmt(pred.expectedTotalGoals)}"
                )
            )
            container.addView(
                buildKeyValueRow(
                    "Probabilités 1 / N / 2",
                    "1: ${fmtPct(pred.homeWinPct)} • N: ${fmtPct(pred.drawPct)} • 2: ${fmtPct(pred.awayWinPct)}"
                )
            )
            container.addView(
                buildKeyValueRow(
                    "Double Chance",
                    "1X: ${fmtPct(pred.dc1XPct)} • X2: ${fmtPct(pred.dcX2Pct)} • 12: ${fmtPct(pred.dc12Pct)}"
                )
            )
            container.addView(
                buildKeyValueRow(
                    "BTTS (2 équipes marquent)",
                    "Oui: ${fmtPct(pred.bttsYesPct)} • Non: ${fmtPct(pred.bttsNoPct)}"
                )
            )
            if (pred.overUnderLines.isNotEmpty()) {
                val ouSummary = pred.overUnderLines.joinToString(" | ") {
                    "+${it.line}: ${fmtPct(it.overPct)}"
                }
                container.addView(buildKeyValueRow("Over (Plus de buts)", ouSummary))
            }
            if (pred.exactScores.isNotEmpty()) {
                val scSummary = pred.exactScores.take(5).joinToString(" • ") {
                    "${it.score} (${fmtPct(it.probabilityPct)})"
                }
                container.addView(buildKeyValueRow("Scores exacts estimés", scSummary))
            }
            val verdictText = listOfNotNull(
                pred.recommendedPick?.let { "Choix : $it (${fmtPct(pred.recommendedPickPct)})" },
                pred.riskLevel?.let { "Risque : $it" },
                pred.verdict?.let { "Verdict : $it" }
            ).joinToString(" • ")
            if (verdictText.isNotBlank()) {
                container.addView(buildHighlightBanner(verdictText))
            }
            if (pred.justifications.isNotEmpty()) {
                container.addView(buildMetaText(pred.justifications.joinToString("\n") { "• $it" }))
            }
        } else {
            container.addView(buildDivider())
            container.addView(
                buildMetaText(
                    pred?.modelMethod ?: "Estimations 1/N/2 INDISPONIBLES faute de données vérifiées suffisantes."
                )
            )
        }
    }

    private fun renderTeamCard(
        container: LinearLayout,
        team: TeamIntelProfile,
        isHome: Boolean,
        data: TeamIntelComparison
    ) {
        container.removeAllViews()
        val ctx = requireContext()

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val ivCrest = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            if (!team.crestUrl.isNullOrBlank()) {
                load(team.crestUrl) {
                    crossfade(true)
                    memoryCachePolicy(CachePolicy.ENABLED)
                    diskCachePolicy(CachePolicy.ENABLED)
                    placeholder(R.drawable.ic_crest_placeholder)
                    error(R.drawable.ic_crest_placeholder)
                }
            } else {
                setImageResource(R.drawable.ic_crest_placeholder)
            }
        }
        header.addView(ivCrest)

        val titleCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(10)
            }
        }
        titleCol.addView(TextView(ctx).apply {
            text = (if (isHome) "🏠 " else "✈️ ") + team.teamName
            setTextColor(resources.getColor(R.color.gold_bright, null))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
        })
        titleCol.addView(TextView(ctx).apply {
            text = team.competitionName ?: team.competitionCode ?: "Compétition : INDISPONIBLE"
            setTextColor(resources.getColor(R.color.text_secondary, null))
            textSize = 11f
        })
        header.addView(titleCol)

        header.addView(buildBadgeView(team.dataAvailability))
        container.addView(header)

        // Sources utilisées
        if (team.sourcesSummary.isNotEmpty()) {
            val srcLine = team.sourcesSummary.joinToString(" • ") {
                "${it.section}: ${TeamIntelCompetitionHelper.sourceBadgeText(it.sourceKind)}"
            }
            container.addView(buildMetaText(srcLine))
        }

        // Classement officiel
        container.addView(buildDivider())
        container.addView(buildSectionLabel("CLASSEMENT OFFICIEL"))
        val st = team.standing
        if (st == null) {
            container.addView(buildMetaText("INDISPONIBLE"))
        } else {
            val gd = st.goalDifference?.let { if (it >= 0) "+$it" else "$it" } ?: "—"
            container.addView(
                buildKeyValueRow(
                    "Position & Points",
                    "${st.position?.let { "#$it" } ?: "—"} • ${st.points ?: "—"} pts (${st.playedGames ?: "—"} J)"
                )
            )
            container.addView(
                buildKeyValueRow(
                    "Bilan V / N / D",
                    "${st.won ?: "—"} V • ${st.draw ?: "—"} N • ${st.lost ?: "—"} D"
                )
            )
            container.addView(
                buildKeyValueRow(
                    "Buts BP : BC (Diff)",
                    "${st.goalsFor ?: "—"} : ${st.goalsAgainst ?: "—"} ($gd)"
                )
            )
            st.form?.takeIf { it.isNotBlank() }?.let {
                container.addView(buildKeyValueRow("Forme championnat", it.replace(",", "-")))
            }
        }

        // Performances globales, Domicile & Extérieur
        container.addView(buildDivider())
        container.addView(buildSectionLabel("PERFORMANCES (GLOBAL / DOMICILE / EXTÉRIEUR)"))
        container.addView(buildSplitBox("Global (matchs récents)", team.overallStats))
        container.addView(buildSplitBox("Domicile uniquement", team.homeStats))
        container.addView(buildSplitBox("Extérieur uniquement", team.awayStats))

        // Offensif / Défensif
        val off = team.offensiveMetrics
        val def = team.defensiveMetrics
        if (off != null || def != null) {
            container.addView(buildDivider())
            container.addView(buildSectionLabel("EFFICACITÉ OFFENSIVE & DÉFENSIVE"))
            container.addView(
                buildKeyValueRow(
                    "Attaque (moy / indice)",
                    "${fmt(off?.avgGoalsFor)} b/m • Indice ${fmt(off?.strengthIndex)} • Marque ${fmtPct(off?.scoringFrequencyPct)}"
                )
            )
            container.addView(
                buildKeyValueRow(
                    "Défense (enc / CS)",
                    "${fmt(def?.avgGoalsAgainst)} b/m • Indice ${fmt(def?.strengthIndex)} • CS ${fmtPct(def?.cleanSheetPct)}"
                )
            )
        }

        // 5 derniers matchs (extensible à 10 si disponibles)
        container.addView(buildDivider())
        val showAll = if (isHome) showAllHomeMatches else showAllAwayMatches
        val displayedMatches = if (showAll) team.recentMatches else team.recentMatches.take(5)
        container.addView(
            buildSectionLabel(
                if (team.recentMatches.isEmpty()) "5 DERNIERS MATCHS"
                else "${displayedMatches.size} DERNIERS MATCHS (sur ${team.recentMatches.size})"
            )
        )
        if (team.recentMatches.isEmpty()) {
            container.addView(buildMetaText("NON DISPONIBLES — aucun match récent vérifié."))
        } else {
            displayedMatches.forEach { m ->
                container.addView(buildRecentMatchRow(m))
            }
            if (team.recentMatches.size > 5) {
                val toggle = TextView(ctx).apply {
                    text = if (showAll) "▲ Réduire aux 5 derniers matchs" else "▼ Afficher les ${team.recentMatches.size} matchs"
                    setTextColor(resources.getColor(R.color.gold_bright, null))
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(8), dp(8), dp(4))
                    setOnClickListener {
                        if (isHome) showAllHomeMatches = !showAllHomeMatches else showAllAwayMatches = !showAllAwayMatches
                        renderTeamCard(container, team, isHome, data)
                    }
                }
                container.addView(toggle)
            }
        }

        // Compléments manuels admin (clairement badgés MANUEL)
        val man = team.manualOverride
        if (man != null) {
            container.addView(buildDivider())
            container.addView(buildSectionLabel("COMPLÉMENTS ADMIN [MANUEL]"))
            man.injuries?.takeIf { it.isNotBlank() }?.let {
                container.addView(buildKeyValueRow("Absences / Blessés", it))
            }
            man.coachContext?.takeIf { it.isNotBlank() }?.let {
                container.addView(buildKeyValueRow("Contexte / Coach", it))
            }
            man.notes?.takeIf { it.isNotBlank() }?.let {
                container.addView(buildKeyValueRow("Notes", it))
            }
        }
    }

    private fun renderH2HCard(
        container: LinearLayout,
        h2h: IntelH2HSummary,
        homeName: String,
        awayName: String
    ) {
        container.removeAllViews()
        container.addView(buildTitleRow("CONFRONTATIONS DIRECTES (H2H)", TeamIntelCompetitionHelper.sourceBadgeText(h2h.sourceKind)))
        if (h2h.totalMatches <= 0 || h2h.matches.isEmpty()) {
            container.addView(
                buildMetaText(
                    "NON DISPONIBLES — aucune confrontation directe vérifiée pour $homeName vs $awayName."
                )
            )
            return
        }
        container.addView(
            buildKeyValueRow(
                "Bilan (${h2h.totalMatches} matchs)",
                "Dom ${h2h.homeWins} V • ${h2h.draws} N • Ext ${h2h.awayWins} V"
            )
        )
        container.addView(
            buildKeyValueRow(
                "Moyenne buts / BTTS / +2.5",
                "${fmt(h2h.avgTotalGoals)} b/m • BTTS ${fmtPct(h2h.bttsPct)} • +2.5 ${fmtPct(h2h.over25Pct)}"
            )
        )
        container.addView(buildDivider())
        h2h.matches.take(10).forEach { m ->
            val score = if (m.homeGoals != null && m.awayGoals != null) "${m.homeGoals} - ${m.awayGoals}" else "— - —"
            val date = TeamIntelCompetitionHelper.formatDateShort(m.dateUtc)
            val comp = m.competition?.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""
            val src = TeamIntelCompetitionHelper.sourceBadgeText(m.sourceKind)
            container.addView(
                buildKeyValueRow(
                    "$date$comp [$src]",
                    "${m.homeTeam} $score ${m.awayTeam}"
                )
            )
        }
    }

    private fun buildSplitBox(label: String, stats: IntelSplitStats?): View {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_chip_unselected)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        }
        box.addView(TextView(ctx).apply {
            text = label
            setTextColor(resources.getColor(R.color.gold_light, null))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
        })
        if (stats == null) {
            box.addView(TextView(ctx).apply {
                text = "INDISPONIBLE"
                setTextColor(resources.getColor(R.color.text_muted, null))
                textSize = 11f
            })
        } else {
            val line1 = "${stats.played ?: "—"}J • ${stats.wins ?: "—"}V ${stats.draws ?: "—"}N ${stats.losses ?: "—"}D • BP ${stats.goalsFor ?: "—"} (${fmt(stats.avgGoalsFor)}/m) • BC ${stats.goalsAgainst ?: "—"} (${fmt(stats.avgGoalsAgainst)}/m)"
            box.addView(TextView(ctx).apply {
                text = line1
                setTextColor(resources.getColor(R.color.text_white, null))
                textSize = 11.5f
            })
            val extras = listOfNotNull(
                stats.cleanSheets?.let { "CS: $it" },
                stats.bttsPct?.let { "BTTS: ${fmtPct(it)}" },
                stats.over25Pct?.let { "+2.5: ${fmtPct(it)}" },
                stats.pointsPerGame?.let { "Pts/m: ${fmt(it)}" }
            )
            if (extras.isNotEmpty()) {
                box.addView(TextView(ctx).apply {
                    text = extras.joinToString(" • ")
                    setTextColor(resources.getColor(R.color.text_secondary, null))
                    textSize = 10.5f
                })
            }
        }
        return box
    }

    private fun buildRecentMatchRow(m: IntelMatchItem): View {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        val resChar = m.result?.uppercase()?.firstOrNull()
        val badgeBg = when (resChar) {
            'V', 'W' -> Color.parseColor("#10B981")
            'D', 'L' -> Color.parseColor("#EF4444")
            'N' -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#4B5563")
        }
        val resBadge = TextView(ctx).apply {
            text = when (resChar) {
                'W' -> "V"
                'L' -> "D"
                null -> "?"
                else -> resChar.toString()
            }
            setTextColor(Color.BLACK)
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setBackgroundColor(badgeBg)
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        }
        row.addView(resBadge)

        val info = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            }
        }
        val venueTag = when (m.venue.uppercase()) {
            "HOME" -> "DOM"
            "AWAY" -> "EXT"
            else -> "NEU"
        }
        info.addView(TextView(ctx).apply {
            text = "[$venueTag] vs ${m.opponentName}"
            setTextColor(resources.getColor(R.color.text_white, null))
            textSize = 11.5f
            maxLines = 1
        })
        val subText = listOfNotNull(
            TeamIntelCompetitionHelper.formatDateShort(m.dateUtc),
            m.competition?.takeIf { it.isNotBlank() },
            TeamIntelCompetitionHelper.sourceBadgeText(m.sourceKind)
        ).joinToString(" • ")
        info.addView(TextView(ctx).apply {
            text = subText
            setTextColor(resources.getColor(R.color.text_secondary, null))
            textSize = 10f
            maxLines = 1
        })
        row.addView(info)

        val score = if (m.teamGoals != null && m.opponentGoals != null) "${m.teamGoals} - ${m.opponentGoals}" else "—"
        row.addView(TextView(ctx).apply {
            text = score
            setTextColor(resources.getColor(R.color.gold_bright, null))
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
        })
        return row
    }

    private fun buildTitleRow(title: String, badge: String): View {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(TextView(ctx).apply {
            text = title
            setTextColor(resources.getColor(R.color.gold_bright, null))
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(buildBadgeView(badge))
        return row
    }

    private fun buildBadgeView(label: String): TextView {
        val ctx = requireContext()
        val upper = label.uppercase()
        val color = when {
            upper.contains("COMPLET") || upper == "AUTO" -> resources.getColor(R.color.status_won, null)
            upper.contains("MANUEL") || upper.contains("PARTIEL") -> resources.getColor(R.color.status_pending, null)
            else -> resources.getColor(R.color.text_secondary, null)
        }
        return TextView(ctx).apply {
            text = label
            setTextColor(color)
            textSize = 9.5f
            setTypeface(null, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_vip_badge)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
    }

    private fun buildSectionLabel(text: String): TextView {
        return TextView(requireContext()).apply {
            this.text = text
            setTextColor(resources.getColor(R.color.gold_primary, null))
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(2), 0, dp(4))
        }
    }

    private fun buildKeyValueRow(label: String, value: String): View {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(3), 0, dp(3))
        }
        row.addView(TextView(ctx).apply {
            text = label
            setTextColor(resources.getColor(R.color.text_secondary, null))
            textSize = 10f
        })
        row.addView(TextView(ctx).apply {
            text = value
            setTextColor(resources.getColor(R.color.text_white, null))
            textSize = 12f
        })
        return row
    }

    private fun buildMetaText(text: String): TextView {
        return TextView(requireContext()).apply {
            this.text = text
            setTextColor(resources.getColor(R.color.text_secondary, null))
            textSize = 11f
            setLineSpacing(2f, 1.15f)
            setPadding(0, dp(4), 0, dp(2))
        }
    }

    private fun buildHighlightBanner(text: String): TextView {
        return TextView(requireContext()).apply {
            this.text = text
            setTextColor(resources.getColor(R.color.gold_bright, null))
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_vip_badge)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }
    }

    private fun buildDivider(): View {
        return View(requireContext()).apply {
            setBackgroundColor(resources.getColor(R.color.divider_dark, null))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(8)
            }
        }
    }

    private fun shareComparisonOnWhatsApp() {
        val d = latestComparison ?: run {
            Toast.makeText(requireContext(), "Lancez d'abord une comparaison.", Toast.LENGTH_SHORT).show()
            return
        }
        val body = buildString {
            appendLine("👑 DRABO73 VIP PRONOS V4.0.7 — RENSEIGNEMENTS ÉQUIPES")
            appendLine("${d.homeTeam.teamName} vs ${d.awayTeam.teamName}")
            d.competitionName?.let { appendLine("Compétition : $it") }
            d.homeTeam.standing?.let {
                appendLine("• ${d.homeTeam.teamName} : #${it.position ?: "—"} (${it.points ?: "—"} pts, ${it.won ?: "—"}V/${it.draw ?: "—"}N/${it.lost ?: "—"}D)")
            }
            d.awayTeam.standing?.let {
                appendLine("• ${d.awayTeam.teamName} : #${it.position ?: "—"} (${it.points ?: "—"} pts, ${it.won ?: "—"}V/${it.draw ?: "—"}N/${it.lost ?: "—"}D)")
            }
            d.predictions?.takeIf { it.available }?.let { p ->
                appendLine("• 1/N/2 : ${fmtPct(p.homeWinPct)} / ${fmtPct(p.drawPct)} / ${fmtPct(p.awayWinPct)}")
                appendLine("• BTTS : ${fmtPct(p.bttsYesPct)} | Choix : ${p.recommendedPick ?: "—"} (${p.verdict ?: "—"})")
            }
            appendLine("• H2H : ${if (d.h2h.totalMatches > 0) "${d.h2h.totalMatches} match(s) vérifié(s)" else "INDISPONIBLE"}")
            appendLine("LA CONFIANCE RESTE.")
        }.trim()
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=${Uri.encode(body)}")))
        } catch (_: Exception) {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, body)
            }
            startActivity(Intent.createChooser(send, "Partager les renseignements"))
        }
    }

    private fun fmt(v: Double?): String = if (v == null) "INDISP." else String.format(Locale.US, "%.2f", v)
    private fun fmtPct(v: Double?): String = if (v == null) "INDISP." else String.format(Locale.US, "%.1f%%", v)
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()


    private fun openCaptureSourceChooser() {
        val choices = arrayOf(
            "Galerie / Captures d'écran",
            "Prendre une photo (caméra)"
        )
        AlertDialog.Builder(requireContext(), R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("IMPORTER UNE CAPTURE")
            .setItems(choices) { _, which ->
                try {
                    if (which == 0) {
                        pickImageLauncher.launch("image/*")
                    } else {
                        takePhotoLauncher.launch(null)
                    }
                } catch (_: Exception) {
                    showNotice("⚠️ Impossible d'ouvrir la galerie ou la caméra sur cet appareil.")
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun processPickedImageUri(uri: Uri) {
        val b = _binding ?: return
        b.progressIntel.visibility = View.VISIBLE
        b.tvIntelOcrStatus.text = "Préparation de l'image..."
        b.llIntelOcrPreviewRow.visibility = View.VISIBLE
        viewLifecycleOwner.lifecycleScope.launch {
            val encoded = withContext(Dispatchers.IO) {
                try {
                    val stream = requireContext().contentResolver.openInputStream(uri) ?: return@withContext null
                    val raw = stream.use { BitmapFactory.decodeStream(it) } ?: return@withContext null
                    encodeBitmapToJpegBase64(raw)
                } catch (_: Exception) {
                    null
                }
            }
            if (!isAdded || _binding == null) return@launch
            if (encoded == null) {
                binding.progressIntel.visibility = View.GONE
                binding.tvIntelOcrStatus.text = "Image invalide ou illisible."
                showNotice("❌ Impossible de lire l'image sélectionnée.")
                return@launch
            }
            lastOcrBitmap = encoded.first
            lastOcrBase64 = encoded.second
            binding.ivIntelOcrPreview.setImageBitmap(encoded.first)
            binding.btnIntelRetryOcr.visibility = View.VISIBLE
            runOcrExtraction(encoded.second, forceRefresh = false)
        }
    }

    private fun processPickedBitmap(bitmap: Bitmap) {
        val b = _binding ?: return
        b.progressIntel.visibility = View.VISIBLE
        b.tvIntelOcrStatus.text = "Préparation de la capture..."
        b.llIntelOcrPreviewRow.visibility = View.VISIBLE
        viewLifecycleOwner.lifecycleScope.launch {
            val encoded = withContext(Dispatchers.IO) { encodeBitmapToJpegBase64(bitmap) }
            if (!isAdded || _binding == null) return@launch
            lastOcrBitmap = encoded.first
            lastOcrBase64 = encoded.second
            binding.ivIntelOcrPreview.setImageBitmap(encoded.first)
            binding.btnIntelRetryOcr.visibility = View.VISIBLE
            runOcrExtraction(encoded.second, forceRefresh = false)
        }
    }

    private fun encodeBitmapToJpegBase64(src: Bitmap): Pair<Bitmap, String> {
        val maxDim = 1280
        val w = src.width
        val h = src.height
        val resized = if (w > maxDim || h > maxDim) {
            val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
            Bitmap.createScaledBitmap(
                src,
                maxOf(1, (w * ratio).toInt()),
                maxOf(1, (h * ratio).toInt()),
                true
            )
        } else {
            src
        }
        val out = ByteArrayOutputStream()
        resized.compress(Bitmap.CompressFormat.JPEG, 82, out)
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        return Pair(resized, b64)
    }

    private fun runOcrExtraction(imageBase64: String, forceRefresh: Boolean) {
        val b = _binding ?: return
        b.progressIntel.visibility = View.VISIBLE
        b.btnIntelImportScreenshot.isEnabled = false
        b.btnIntelRetryOcr.isEnabled = false
        b.tvIntelOcrStatus.text = "Lecture OCR sur le serveur Render..."
        b.llIntelOcrPreviewRow.visibility = View.VISIBLE

        viewLifecycleOwner.lifecycleScope.launch {
            val res = repository.extractTeamsFromScreenshot(
                imageBase64 = imageBase64,
                mimeType = "image/jpeg",
                forceRefresh = forceRefresh
            )
            if (!isAdded || _binding == null) return@launch
            binding.progressIntel.visibility = View.GONE
            binding.btnIntelImportScreenshot.isEnabled = true
            binding.btnIntelRetryOcr.isEnabled = true

            if (!res.success || res.data == null) {
                binding.tvIntelOcrStatus.text = "OCR indisponible : ${res.errorMessage ?: "erreur"}"
                showNotice("⚠️ ${res.errorMessage ?: "Impossible d'identifier les équipes. Saisissez-les manuellement."}")
                return@launch
            }
            val ext = res.data
            val hRaw = ext.homeTeam
            val aRaw = ext.awayTeam
            if (!ext.isFootballMatch || hRaw.isNullOrBlank() || aRaw.isNullOrBlank()) {
                binding.tvIntelOcrStatus.text = "Équipes non lisibles avec certitude."
                showNotice("⚠️ Les deux équipes n'ont pas pu être reconnues clairement. Importez une capture plus nette ou saisissez-les manuellement.")
                return@launch
            }

            // Pré-remplir les noms OCR et tenter la résolution officielle football-data.org V4
            suppressTextReset = true
            binding.etIntelHomeTeam.setText(hRaw)
            binding.etIntelAwayTeam.setText(aRaw)
            suppressTextReset = false
            selectedHomeId = null
            selectedAwayId = null

            val hSearch = repository.searchTeams(hRaw, forceRefresh = false)
            val aSearch = repository.searchTeams(aRaw, forceRefresh = false)
            if (!isAdded || _binding == null) return@launch

            val hMatch = hSearch.data?.firstOrNull { it.sourceKind == "AUTO" && (it.id ?: 0L) > 0L }
            val aMatch = aSearch.data?.firstOrNull { it.sourceKind == "AUTO" && (it.id ?: 0L) > 0L }

            val finalHomeName = hMatch?.name ?: hRaw
            val finalAwayName = aMatch?.name ?: aRaw
            val finalComp = ext.competitionCodeHint ?: hMatch?.competitionCode ?: aMatch?.competitionCode

            suppressTextReset = true
            binding.etIntelHomeTeam.setText(finalHomeName)
            binding.etIntelAwayTeam.setText(finalAwayName)
            suppressTextReset = false
            selectedHomeId = hMatch?.id
            selectedAwayId = aMatch?.id
            if (!finalComp.isNullOrBlank()) {
                val idx = competitions.indexOfFirst { it.first.equals(finalComp, ignoreCase = true) }
                if (idx >= 0) binding.spinnerIntelCompetition.setSelection(idx)
            }
            updateSelectionHint()

            val certaintyFr = when (ext.certainty) {
                "HIGH" -> "ÉLEVÉE"
                "MEDIUM" -> "MOYENNE"
                else -> "FAIBLE"
            }
            val scoreInfo = ext.visibleScore ?: "NON DISPONIBLES"
            val compInfo = ext.competition ?: "NON DISPONIBLES"
            val cacheTag = if (ext.fromCache) " • cache" else ""
            binding.tvIntelOcrStatus.text =
                "$finalHomeName vs $finalAwayName\nCertitude : $certaintyFr (${ext.confidencePct}%)$cacheTag\nComp : $compInfo • Score : $scoreInfo"

            val needsConfirmation = ext.certainty != "HIGH" || ext.confidencePct < 80 || selectedHomeId == null || selectedAwayId == null
            if (needsConfirmation) {
                AlertDialog.Builder(requireContext(), R.style.Theme_Drabo73VipPronos_Dialog)
                    .setTitle("Confirmer les équipes détectées")
                    .setMessage(
                        "Équipe domicile : $finalHomeName\n" +
                        "Équipe extérieur : $finalAwayName\n" +
                        "Certitude OCR : $certaintyFr (${ext.confidencePct}%)\n\n" +
                        "Souhaitez-vous lancer l'analyse comparative réelle ?"
                    )
                    .setPositiveButton("Confirmer & Analyser") { _, _ ->
                        runComparison(forceRefresh = false)
                    }
                    .setNegativeButton("Corriger manuellement", null)
                    .show()
            } else {
                runComparison(forceRefresh = false)
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastOcrBitmap = null
        _binding = null
    }
}
