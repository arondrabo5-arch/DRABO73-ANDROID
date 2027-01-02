package com.drabo73.vip.pronos.ui.exactscores

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import coil.load
import coil.request.CachePolicy
import com.drabo73.vip.pronos.R
import com.drabo73.vip.pronos.data.model.ExactScoreBoard
import com.drabo73.vip.pronos.data.model.ExactScoreComparisonMetrics
import com.drabo73.vip.pronos.data.model.ExactScoreDetail
import com.drabo73.vip.pronos.data.model.ExactScoreMatchItem
import com.drabo73.vip.pronos.data.model.ExactScoreTrackedRecord
import com.drabo73.vip.pronos.data.repository.ExactScoresRepository
import com.drabo73.vip.pronos.databinding.FragmentExactScoresBinding
import kotlinx.coroutines.launch
import java.util.Locale

class ExactScoresFragment : Fragment() {

    companion object {
        private const val ARG_MATCH_ID = "arg_match_id"

        fun newInstance(matchId: String? = null): ExactScoresFragment {
            return ExactScoresFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_MATCH_ID, matchId)
                }
            }
        }
    }

    private var _binding: FragmentExactScoresBinding? = null
    private val binding get() = _binding!!

    private val repository = ExactScoresRepository()
    private var currentTab = 0 // 0=Live+Today, 1=History, 2=Comparisons
    private var boardData: ExactScoreBoard? = null
    private var comparisonRecords: List<ExactScoreTrackedRecord> = emptyList()
    private var latestMetrics: ExactScoreComparisonMetrics? = null
    private var isLoading = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentExactScoresBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.swipeRefreshExactScores.setColorSchemeColors(Color.parseColor("#D4AF37"))
        binding.swipeRefreshExactScores.setOnRefreshListener { loadAll(forceRefresh = true) }
        binding.btnExactBack.setOnClickListener { parentFragmentManager.popBackStack() }
        binding.btnExactRefresh.setOnClickListener { loadAll(forceRefresh = true) }

        binding.tabExactLive.setOnClickListener { selectTab(0) }
        binding.tabExactHistory.setOnClickListener { selectTab(1) }
        binding.tabExactComparisons.setOnClickListener { selectTab(2) }

        loadAll(forceRefresh = false)

        val autoMatchId = arguments?.getString(ARG_MATCH_ID)?.takeIf { it.isNotBlank() }
        if (autoMatchId != null) {
            openMatchExactScoreDialog(autoMatchId, "Match #$autoMatchId")
        }
    }

    private fun selectTab(tab: Int) {
        currentTab = tab
        val b = _binding ?: return
        val tabs = listOf(b.tabExactLive, b.tabExactHistory, b.tabExactComparisons)
        tabs.forEachIndexed { idx, tv ->
            if (idx == tab) {
                tv.setBackgroundResource(R.drawable.bg_chip_selected)
                tv.setTextColor(Color.BLACK)
            } else {
                tv.setBackgroundResource(R.drawable.bg_chip_unselected)
                tv.setTextColor(resources.getColor(R.color.text_secondary, null))
            }
        }
        renderCurrentTab()
    }

    private fun loadAll(forceRefresh: Boolean) {
        val b = _binding ?: return
        if (isLoading) return
        isLoading = true
        b.progressExactScores.visibility = View.VISIBLE
        b.tvExactNotice.visibility = View.GONE

        viewLifecycleOwner.lifecycleScope.launch {
            val boardRes = repository.fetchBoard(forceRefresh = forceRefresh)
            val cmpRes = repository.fetchComparisons()
            isLoading = false
            if (!isAdded || _binding == null) return@launch
            binding.progressExactScores.visibility = View.GONE
            binding.swipeRefreshExactScores.isRefreshing = false

            if (!boardRes.success || boardRes.data == null) {
                showNotice("❌ ${boardRes.errorMessage ?: "Scores exacts indisponibles."}")
                return@launch
            }
            boardData = boardRes.data
            if (cmpRes.success && cmpRes.data != null) {
                comparisonRecords = cmpRes.data.records
                latestMetrics = cmpRes.data.metrics ?: boardRes.data.metrics
            } else {
                latestMetrics = boardRes.data.metrics
            }

            if (boardRes.data.warnings.isNotEmpty()) {
                showNotice(boardRes.data.warnings.joinToString("\n") { "ℹ️ $it" })
            }
            updateMetricsBanner()
            renderCurrentTab()
        }
    }

    private fun updateMetricsBanner() {
        val b = _binding ?: return
        val bd = boardData
        val m = latestMetrics
        val liveCount = bd?.liveMatches?.size ?: 0
        val finCount = bd?.recentFinished?.size ?: 0
        val evalCount = m?.totalEvaluated ?: 0
        val top1 = fmtPct(m?.top1RatePct)
        val top3 = fmtPct(m?.top3RatePct)
        val d1n2 = fmtPct(m?.outcome1N2RatePct)
        b.tvExactMetricsBanner.text =
            "En direct : $liveCount • Finaux officiels : $finCount • Évalués auto : $evalCount\n" +
            "Exact #1 : $top1 • Top 3 : $top3 • Direction 1N2 : $d1n2"
    }

    private fun renderCurrentTab() {
        val b = _binding ?: return
        val container = b.llExactScoresList
        container.removeAllViews()
        val bd = boardData ?: return

        when (currentTab) {
            0 -> {
                container.addView(buildSectionHeader("🔴 MATCHS EN DIRECT (${bd.liveMatches.size})"))
                if (bd.liveMatches.isEmpty()) {
                    container.addView(buildEmptyCard("Aucun match en direct actuellement sur football-data.org v4."))
                } else {
                    bd.liveMatches.forEach { container.addView(buildMatchCard(it)) }
                }
                container.addView(buildSectionHeader("📅 MATCHS DU JOUR (${bd.todayMatches.size})"))
                if (bd.todayMatches.isEmpty()) {
                    container.addView(buildEmptyCard("Aucun autre match programmé aujourd'hui."))
                } else {
                    bd.todayMatches.forEach { container.addView(buildMatchCard(it)) }
                }
            }
            1 -> {
                container.addView(buildSectionHeader("🏁 RÉSULTATS FINAUX OFFICIELS (${bd.recentFinished.size})"))
                if (bd.recentFinished.isEmpty()) {
                    container.addView(buildEmptyCard("Aucun résultat officiel disponible."))
                } else {
                    bd.recentFinished.forEach { container.addView(buildMatchCard(it)) }
                }
            }
            else -> {
                val m = latestMetrics
                if (m != null) {
                    container.addView(
                        buildEmptyCard(
                            "Suivis : ${m.totalTracked} | Évalués : ${m.totalEvaluated} | En attente : ${m.pendingCount}\n" +
                            "Top 1 : ${fmtPct(m.top1RatePct)} (${m.top1Hits}) • Top 3 : ${fmtPct(m.top3RatePct)} (${m.top3Hits})\n" +
                            "Top 5 : ${fmtPct(m.top5RatePct)} (${m.top5Hits}) • Top 10 : ${fmtPct(m.top10RatePct)} (${m.top10Hits})\n" +
                            "1N2 : ${fmtPct(m.outcome1N2RatePct)} • BTTS : ${fmtPct(m.bttsRatePct)} • +2.5 : ${fmtPct(m.over25RatePct)}\n" +
                            "Exact Mi-temps #1 : ${fmtPct(m.halfTimeTop1RatePct)} (${m.halfTimeTop1Hits}/${m.halfTimeTop1Evaluated})"
                        )
                    )
                }
                container.addView(buildSectionHeader("📊 PRÉDICTIONS VS RÉSULTATS (${comparisonRecords.size})"))
                if (comparisonRecords.isEmpty()) {
                    container.addView(buildEmptyCard("Aucune prédiction enregistrée pour l'instant. Touchez un match dans « Direct & Jour » ou « Résultats » pour calculer son Top 10 et activer la comparaison auto."))
                } else {
                    comparisonRecords.forEach { container.addView(buildComparisonRow(it)) }
                }
            }
        }
    }

    private fun buildMatchCard(m: ExactScoreMatchItem): View {
        val ctx = requireContext()
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_luxury)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        val metaRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        metaRow.addView(TextView(ctx).apply {
            text = (m.competitionName ?: "Compétition inconnue")
            setTextColor(resources.getColor(R.color.text_secondary, null))
            textSize = 10f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
        })
        val stLabel = when {
            m.status == "PAUSED" -> "MI-TEMPS"
            m.isLive -> "EN DIRECT"
            m.isFinished -> "TERMINÉ"
            else -> "À VENIR"
        }
        val stColor = when {
            m.isLive -> resources.getColor(R.color.status_won, null)
            m.isFinished -> resources.getColor(R.color.text_secondary, null)
            else -> resources.getColor(R.color.gold_bright, null)
        }
        metaRow.addView(TextView(ctx).apply {
            text = stLabel
            setTextColor(stColor)
            textSize = 9.5f
            setTypeface(null, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_vip_badge)
            setPadding(dp(7), dp(2), dp(7), dp(2))
        })
        card.addView(metaRow)

        val bodyRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        val teamsCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        teamsCol.addView(buildTeamLine(m.homeTeamName, m.homeCrestUrl))
        teamsCol.addView(buildTeamLine(m.awayTeamName, m.awayCrestUrl))
        bodyRow.addView(teamsCol)

        val scoresCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        scoresCol.addView(TextView(ctx).apply {
            text = m.fullTime.label()
            setTextColor(resources.getColor(R.color.gold_bright, null))
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
        })
        scoresCol.addView(TextView(ctx).apply {
            text = "MT : ${m.halfTime.label()}"
            setTextColor(resources.getColor(R.color.text_secondary, null))
            textSize = 10f
        })
        bodyRow.addView(scoresCol)
        card.addView(bodyRow)

        val footerText = buildString {
            if (!m.predictedTop1Score.isNullOrBlank()) {
                append("Prédit #1 : ${m.predictedTop1Score} (${fmtPct(m.predictedTop1Pct)})")
                m.evaluation?.let { append(" • [${badgeLabel(it.verdictBadge)}]") }
            } else {
                append("Touchez pour calculer le Top 10 Scores Exacts")
            }
        }
        card.addView(TextView(ctx).apply {
            text = footerText
            setTextColor(resources.getColor(R.color.gold_light, null))
            textSize = 10.5f
            setPadding(0, dp(4), 0, 0)
        })

        card.setOnClickListener {
            openMatchExactScoreDialog(m.matchId, "${m.homeTeamName} vs ${m.awayTeamName}")
        }
        return card
    }

    private fun buildComparisonRow(r: ExactScoreTrackedRecord): View {
        val ctx = requireContext()
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_luxury)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        card.addView(TextView(ctx).apply {
            text = r.matchName
            setTextColor(resources.getColor(R.color.text_white, null))
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
        })
        val ev = r.evaluation
        val statusTxt = if (ev != null) {
            "Score officiel : ${ev.actualScoreLabel} (MT : ${ev.actualHalfTimeLabel}) • [${badgeLabel(ev.verdictBadge)}]"
        } else {
            "Officiel : ${r.officialFullTimeLabel} (EN ATTENTE)"
        }
        card.addView(TextView(ctx).apply {
            text = "Prédit #1 : ${r.predictedTop1Score ?: "INDISP."} (${fmtPct(r.predictedTop1Pct)})"
            setTextColor(resources.getColor(R.color.gold_bright, null))
            textSize = 11f
        })
        card.addView(TextView(ctx).apply {
            text = statusTxt
            setTextColor(resources.getColor(R.color.text_secondary, null))
            textSize = 10.5f
        })
        card.setOnClickListener {
            openMatchExactScoreDialog(r.matchId, r.matchName)
        }
        return card
    }

    private fun openMatchExactScoreDialog(matchId: String, title: String) {
        val ctx = requireContext()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0D12"))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val tvHeader = TextView(ctx).apply {
            text = "⚽ $title"
            setTextColor(resources.getColor(R.color.gold_bright, null))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
        }
        val progress = ProgressBar(ctx).apply { isIndeterminate = true }
        val tvBody = TextView(ctx).apply {
            text = "Calcul Dixon-Coles sur les statistiques réelles..."
            setTextColor(resources.getColor(R.color.text_white, null))
            textSize = 12f
            setLineSpacing(3f, 1.15f)
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(ctx).apply {
            addView(tvBody)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.52f).toInt()
            )
        }
        root.addView(tvHeader)
        root.addView(progress)
        root.addView(scroll)

        var lastShareText = ""
        val dialog = AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setView(root)
            .setNegativeButton("💬 WhatsApp") { _, _ ->
                if (lastShareText.isNotBlank()) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=${Uri.encode(lastShareText)}")))
                    } catch (_: Exception) {
                    }
                }
            }
            .setPositiveButton("Fermer", null)
            .create()
        dialog.show()

        viewLifecycleOwner.lifecycleScope.launch {
            val res = repository.fetchMatchDetail(matchId, forceRefresh = false)
            if (!isAdded || !dialog.isShowing) return@launch
            progress.visibility = View.GONE
            if (!res.success || res.data == null) {
                tvBody.text = "❌ ${res.errorMessage ?: "Détail indisponible."}"
                return@launch
            }
            val formatted = formatDetailText(res.data)
            tvBody.text = formatted
            lastShareText = formatted
        }
    }

    private fun formatDetailText(d: ExactScoreDetail): String = buildString {
        appendLine("👑 DRABO73 VIP PRONOS V4.0.7 — SCORES EXACTS RÉELS")
        appendLine(d.matchName)
        d.competitionName?.let { appendLine("Compétition : $it") }
        appendLine("Score officiel (FT) : ${d.fullTime.label()}")
        appendLine("Score mi-temps (MT) : ${d.halfTime.label()}")
        d.evaluation?.let { ev ->
            appendLine("Verdict comparaison : ${badgeLabel(ev.verdictBadge)}")
        }
        appendLine()
        if (d.predictionAvailable && d.topScores.isNotEmpty()) {
            appendLine("Moteur : ${d.method}")
            if (d.lambdaHome != null && d.lambdaAway != null) {
                appendLine("Buts attendus (λ) : Dom ${fmt(d.lambdaHome)} | Ext ${fmt(d.lambdaAway)}")
            }
            d.probabilities1N2?.let {
                appendLine("1 / N / 2 : ${fmtPct(it.homeWinPct)} / ${fmtPct(it.drawPct)} / ${fmtPct(it.awayWinPct)}")
            }
            appendLine()
            appendLine("TOP ${d.topScores.size} SCORES EXACTS PROBABILISTES :")
            d.topScores.forEachIndexed { idx, s ->
                appendLine("  #${idx + 1}  ${s.score}  —  ${fmtPct(s.probabilityPct)}")
            }
            appendLine()
            appendLine("1ÈRE MI-TEMPS (SCORES EXACTS) :")
            if (d.halfTimeAvailable && d.halfTimeTopScores.isNotEmpty()) {
                d.halfTimeTopScores.forEach { ht ->
                    appendLine("  • ${ht.score} (${fmtPct(ht.probabilityPct)})")
                }
            } else {
                appendLine("  • ${d.halfTimeNote}")
            }
        } else {
            appendLine("INDISPONIBLE — statistiques réelles insuffisantes pour calculer les scores exacts.")
        }
        appendLine()
        appendLine(d.disclaimer)
    }.trim()

    private fun buildTeamLine(name: String, crestUrl: String?): View {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(2))
        }
        val iv = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
            if (!crestUrl.isNullOrBlank()) {
                load(crestUrl) {
                    memoryCachePolicy(CachePolicy.ENABLED)
                    diskCachePolicy(CachePolicy.ENABLED)
                    placeholder(R.drawable.ic_crest_placeholder)
                    error(R.drawable.ic_crest_placeholder)
                }
            } else {
                setImageResource(R.drawable.ic_crest_placeholder)
            }
        }
        row.addView(iv)
        row.addView(TextView(ctx).apply {
            text = name
            setTextColor(resources.getColor(R.color.text_white, null))
            textSize = 12.5f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
        })
        return row
    }

    private fun buildSectionHeader(text: String): TextView = TextView(requireContext()).apply {
        this.text = text
        setTextColor(resources.getColor(R.color.gold_bright, null))
        textSize = 11.5f
        setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(10), 0, dp(2))
    }

    private fun buildEmptyCard(text: String): TextView = TextView(requireContext()).apply {
        this.text = text
        setTextColor(resources.getColor(R.color.text_secondary, null))
        textSize = 11f
        setBackgroundResource(R.drawable.bg_card_luxury)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
    }

    private fun showNotice(msg: String) {
        val b = _binding ?: return
        b.tvExactNotice.text = msg
        b.tvExactNotice.visibility = View.VISIBLE
    }

    private fun badgeLabel(badge: String): String = when (badge) {
        "EXACT" -> "SCORE EXACT"
        "TOP_3" -> "TOP 3 OK"
        "TOP_5" -> "TOP 5 OK"
        "TOP_10" -> "TOP 10 OK"
        "DIRECTION_OK" -> "1N2 OK"
        else -> "MANQUÉ"
    }

    private fun fmt(v: Double?): String = if (v == null) "INDISP." else String.format(Locale.US, "%.2f", v)
    private fun fmtPct(v: Double?): String = if (v == null) "INDISPONIBLE" else String.format(Locale.US, "%.1f%%", v)
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
