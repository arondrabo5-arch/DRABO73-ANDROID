package com.drabo73.vip.pronos.ui.pronos

import android.graphics.Color
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.request.CachePolicy
import com.drabo73.vip.pronos.R
import com.drabo73.vip.pronos.data.model.PronoTicket
import com.drabo73.vip.pronos.databinding.ItemPronoTicketBinding
import java.util.Locale

class PronoTicketAdapter(
    private var isUserVip: Boolean,
    private val onUnlockClicked: () -> Unit,
    private val onAnalyzeClicked: (PronoTicket) -> Unit = {},
    private val showAnalysisAction: Boolean = true,
    private val showDateHeaders: Boolean = false,
    private val dateHeaderFormatter: ((String, Int) -> String)? = null
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_TICKET = 1
    }

    private val rows = mutableListOf<Any>()

    fun submitList(newTickets: List<PronoTicket>, isVip: Boolean) {
        this.isUserVip = isVip
        rows.clear()
        if (showDateHeaders && newTickets.isNotEmpty()) {
            val countsByDate = newTickets.groupingBy { it.dateKey }.eachCount()
            var lastDateKey: String? = null
            for (ticket in newTickets) {
                val dk = ticket.dateKey
                if (dk != lastDateKey) {
                    val count = countsByDate[dk] ?: 0
                    val label = dateHeaderFormatter?.invoke(dk, count)
                        ?: "${dk.ifBlank { "AUTRES DATES" }} ($count match${if (count > 1) "s" else ""})"
                    rows.add(label)
                    lastDateKey = dk
                }
                rows.add(ticket)
            }
        } else {
            rows.addAll(newTickets)
        }
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int {
        return if (rows[position] is String) VIEW_TYPE_HEADER else VIEW_TYPE_TICKET
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == VIEW_TYPE_HEADER) {
            val density = parent.resources.displayMetrics.density
            val tv = TextView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (10 * density).toInt()
                    bottomMargin = (4 * density).toInt()
                }
                setPadding((12 * density).toInt(), (8 * density).toInt(), (12 * density).toInt(), (8 * density).toInt())
                setBackgroundResource(R.drawable.bg_chip_unselected)
                setTextColor(Color.parseColor("#F5D77F"))
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.04f
            }
            return DateHeaderViewHolder(tv)
        }
        val binding = ItemPronoTicketBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TicketViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = rows[position]
        if (holder is DateHeaderViewHolder && item is String) {
            holder.bind(item)
        } else if (holder is TicketViewHolder && item is PronoTicket) {
            holder.bind(item)
        }
    }

    override fun getItemCount(): Int = rows.size

    class DateHeaderViewHolder(private val textView: TextView) : RecyclerView.ViewHolder(textView) {
        fun bind(label: String) {
            textView.text = label
        }
    }

    private fun extractInitials(teamName: String, fallback: String): String {
        val words = teamName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            words.size >= 2 -> "${words[0].first()}${words[1].first()}".uppercase(Locale.US)
            teamName.trim().length >= 3 -> teamName.trim().take(3).uppercase(Locale.US)
            teamName.trim().isNotEmpty() -> teamName.trim().uppercase(Locale.US)
            else -> fallback
        }
    }

    private fun bindCachedLogo(
        imageView: ImageView,
        fallbackInitials: TextView?,
        url: String?,
        placeholderRes: Int = R.drawable.ic_crest_placeholder
    ) {
        val safeUrl = url?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
        if (safeUrl == null) {
            imageView.setImageResource(placeholderRes)
            imageView.visibility = View.VISIBLE
            fallbackInitials?.visibility = View.GONE
            return
        }
        imageView.visibility = View.VISIBLE
        fallbackInitials?.visibility = View.GONE
        imageView.load(safeUrl) {
            crossfade(180)
            memoryCachePolicy(CachePolicy.ENABLED)
            diskCachePolicy(CachePolicy.ENABLED)
            placeholder(placeholderRes)
            error(placeholderRes)
        }
    }

    inner class TicketViewHolder(private val binding: ItemPronoTicketBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(ticket: PronoTicket) {
            val isLocked = ticket.isVipOnly && !isUserVip

            // Bannière stade : image stade réelle si fournie par le serveur, sinon décor officiel noir & or
            val stadiumUrl = ticket.stadiumImageUrl?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
            if (stadiumUrl != null) {
                binding.ivStadiumBanner.load(stadiumUrl) {
                    crossfade(200)
                    memoryCachePolicy(CachePolicy.ENABLED)
                    diskCachePolicy(CachePolicy.ENABLED)
                    placeholder(R.drawable.bg_stadium_luxury)
                    error(R.drawable.bg_stadium_luxury)
                }
            } else {
                binding.ivStadiumBanner.setImageResource(R.drawable.bg_stadium_luxury)
            }
            binding.tvBannerBrand.visibility = View.VISIBLE

            // Entête Championnat + Drapeau pays (SVG supporté via Coil)
            binding.layoutLeagueHeader.visibility = View.VISIBLE
            binding.tvLeagueHeader.text = ticket.competitionName.ifBlank { "Compétition Officielle" }
            binding.tvCategoryBadge.text = ticket.category.displayName
            bindCachedLogo(
                imageView = binding.ivLeagueEmblem,
                fallbackInitials = null,
                url = ticket.competitionEmblemUrl,
                placeholderRes = R.drawable.ic_crest_placeholder
            )
            val flagUrl = ticket.areaFlagUrl?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
            if (flagUrl != null) {
                binding.ivAreaFlag.visibility = View.VISIBLE
                binding.ivAreaFlag.load(flagUrl) {
                    crossfade(120)
                    memoryCachePolicy(CachePolicy.ENABLED)
                    diskCachePolicy(CachePolicy.ENABLED)
                }
            } else {
                binding.ivAreaFlag.visibility = View.GONE
            }

            // Date / Heure (GMT Africa/Ouagadougou) / Statut / Stade si disponible
            val shortDay = if (ticket.dateKey.length == 10) {
                "${ticket.dateKey.substring(8, 10)}/${ticket.dateKey.substring(5, 7)}"
            } else {
                ""
            }
            val venueSuffix = if (ticket.venueName.isNotBlank()) " • ${ticket.venueName}" else ""
            binding.tvTicketDate.text = if (ticket.kickoffTime.isNotBlank() && ticket.statusLabel.isNotBlank()) {
                if (shortDay.isNotBlank()) "$shortDay • ${ticket.kickoffTime} GMT • ${ticket.statusLabel}$venueSuffix"
                else "${ticket.kickoffTime} GMT • ${ticket.statusLabel}$venueSuffix"
            } else {
                ticket.dateDisplay
            }

            // Face-à-Face Logos + Score officiel + Mi-temps
            val showScoreboard = ticket.awayTeamName.isNotBlank() && ticket.matches.size <= 1
            if (showScoreboard) {
                binding.layoutScoreboard.visibility = View.VISIBLE
                binding.dividerTicket.visibility = View.VISIBLE
                val homeLabel = ticket.homeTeamName.ifBlank { ticket.title }
                val awayLabel = ticket.awayTeamName
                binding.tvTicketTitle.text = homeLabel
                binding.tvAwayTeamTitle.text = awayLabel
                binding.tvHomeInitials.text = extractInitials(homeLabel, "DOM")
                binding.tvAwayInitials.text = extractInitials(awayLabel, "EXT")
                bindCachedLogo(binding.ivHomeCrest, binding.tvHomeInitials, ticket.homeCrestUrl, R.drawable.ic_crest_placeholder)
                bindCachedLogo(binding.ivAwayCrest, binding.tvAwayInitials, ticket.awayCrestUrl, R.drawable.ic_crest_placeholder)
                binding.tvMatchScore.text = ticket.scoreText.ifBlank { "VS" }
                if (ticket.halfTimeScoreText.isNotBlank()) {
                    binding.tvHalfTimeScore.text = ticket.halfTimeScoreText
                    binding.tvHalfTimeScore.visibility = View.VISIBLE
                } else {
                    binding.tvHalfTimeScore.visibility = View.GONE
                }
            } else {
                binding.layoutScoreboard.visibility = View.GONE
                binding.dividerTicket.visibility = View.GONE
                binding.tvHalfTimeScore.visibility = View.GONE
            }

            // Bandeau joueurs (uniquement si de vraies URLs https:// sont fournies)
            val hpUrl = ticket.homePlayerImageUrl?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
            val apUrl = ticket.awayPlayerImageUrl?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
            if (hpUrl != null || apUrl != null) {
                binding.layoutPlayersStrip.visibility = View.VISIBLE
                if (hpUrl != null) {
                    binding.ivHomePlayer.visibility = View.VISIBLE
                    binding.ivHomePlayer.load(hpUrl) {
                        crossfade(180)
                        memoryCachePolicy(CachePolicy.ENABLED)
                        diskCachePolicy(CachePolicy.ENABLED)
                    }
                } else {
                    binding.ivHomePlayer.visibility = View.GONE
                }
                if (apUrl != null) {
                    binding.ivAwayPlayer.visibility = View.VISIBLE
                    binding.ivAwayPlayer.load(apUrl) {
                        crossfade(180)
                        memoryCachePolicy(CachePolicy.ENABLED)
                        diskCachePolicy(CachePolicy.ENABLED)
                    }
                } else {
                    binding.ivAwayPlayer.visibility = View.GONE
                }
            } else {
                binding.layoutPlayersStrip.visibility = View.GONE
            }

            // Bandeau 5 Marchés Pronostics : 1N2 • DC • O/U • BTTS • Corners
            if (showScoreboard && !isLocked) {
                binding.layoutPredictionsStrip.visibility = View.VISIBLE
                binding.tvMarket1N2.text = ticket.prono1N2.ifBlank { "—" }
                binding.tvMarketDc.text = ticket.pronoDoubleChance.ifBlank { "—" }
                binding.tvMarketOu.text = ticket.pronoOverUnder.ifBlank { "—" }
                binding.tvMarketBtts.text = ticket.pronoBtts.ifBlank { "—" }
                binding.tvMarketCorners.text = if (ticket.cornersAvailable && ticket.pronoCorners.isNotBlank()) {
                    ticket.pronoCorners
                } else {
                    "INDISP."
                }
                binding.tvMarketCorners.setTextColor(
                    Color.parseColor(if (ticket.cornersAvailable) "#10B981" else "#F59E0B")
                )
            } else {
                binding.layoutPredictionsStrip.visibility = View.GONE
            }

            val subAdapter = SubMatchAdapter(ticket.matches)
            binding.rvMatches.layoutManager = LinearLayoutManager(binding.root.context)
            binding.rvMatches.adapter = subAdapter

            val showSubMatches = isLocked || ticket.matches.size > 1 || ticket.awayTeamName.isBlank()
            binding.rvMatches.visibility = if (showSubMatches) View.VISIBLE else View.GONE

            if (isLocked) {
                binding.layoutLockedVip.visibility = View.VISIBLE
                binding.btnUnlockInCard.setOnClickListener { onUnlockClicked() }
            } else {
                binding.layoutLockedVip.visibility = View.GONE
            }

            val autoAnalysis = ticket.matchAnalysis
            if (autoAnalysis != null && ticket.matches.size <= 1 && !isLocked) {
                binding.layoutMatchAnalysis.visibility = View.VISIBLE
                binding.tvAnalysisAdvice.text = autoAnalysis.advice.label
                try {
                    binding.tvAnalysisAdvice.setTextColor(Color.parseColor(autoAnalysis.advice.colorHex))
                } catch (_: Exception) {
                    binding.tvAnalysisAdvice.setTextColor(Color.parseColor("#F59E0B"))
                }
                val hForm = autoAnalysis.homeForm
                val aForm = autoAnalysis.awayForm
                binding.tvHomeFormLine.text = if (hForm.matchesCount > 0) {
                    "Dom (${hForm.matchesCount}/5M) : ${hForm.toCircles()} • ${hForm.formPoints} pts"
                } else {
                    "Dom : 0/5M terminé dans la fenêtre récente"
                }
                binding.tvAwayFormLine.text = if (aForm.matchesCount > 0) {
                    "Ext (${aForm.matchesCount}/5M) : ${aForm.toCircles()} • ${aForm.formPoints} pts"
                } else {
                    "Ext : 0/5M terminé dans la fenêtre récente"
                }
                binding.tvMatchStatsLine.text = String.format(
                    Locale.US,
                    "Moy. buts — Dom: %.2f BM / %.2f BE  •  Ext: %.2f BM / %.2f BE",
                    hForm.avgGoalsScored,
                    hForm.avgGoalsConceded,
                    aForm.avgGoalsScored,
                    aForm.avgGoalsConceded
                )
                val homeWinText = hForm.venueWinRatePct?.let {
                    val venueGoals = if (hForm.venueAvgGoalsScored != null && hForm.venueAvgGoalsConceded != null) {
                        String.format(Locale.US, " [%.1f/%.1f]", hForm.venueAvgGoalsScored, hForm.venueAvgGoalsConceded)
                    } else ""
                    "${it.toInt()}% (${hForm.venueWinsCount}/${hForm.venueMatchesCount})${venueGoals}"
                } ?: "N/D (0M dom)"
                val awayWinText = aForm.venueWinRatePct?.let {
                    val venueGoals = if (aForm.venueAvgGoalsScored != null && aForm.venueAvgGoalsConceded != null) {
                        String.format(Locale.US, " [%.1f/%.1f]", aForm.venueAvgGoalsScored, aForm.venueAvgGoalsConceded)
                    } else ""
                    "${it.toInt()}% (${aForm.venueWinsCount}/${aForm.venueMatchesCount})${venueGoals}"
                } ?: "N/D (0M ext)"
                binding.tvVenueWinStatsLine.text = "Dom chez soi : $homeWinText  •  Ext dehors : $awayWinText"
                if (autoAnalysis.hasSufficientData) {
                    val signals = buildList {
                        if (autoAnalysis.over15Signal) {
                            val pctInfo = autoAnalysis.over15RealRatePct?.let { " ($it%)" } ?: ""
                            add("Plus de 1.5 buts$pctInfo")
                        }
                        if (autoAnalysis.awayStrongSignal) add("Extérieur fort")
                        if (autoAnalysis.isDangerousMatch) add("⚠️ Match DANGEREUX")
                        if (!autoAnalysis.isComplete5History) add("Partiel ${hForm.matchesCount}/${aForm.matchesCount}M")
                    }.joinToString(" • ")
                    binding.tvConfidenceAutoLine.text = if (signals.isNotBlank()) {
                        "Indice analytique : ${autoAnalysis.confidenceScore}/100 (pas une proba) • $signals"
                    } else {
                        "Indice analytique : ${autoAnalysis.confidenceScore}/100 (heuristique, pas une proba)"
                    }
                } else {
                    binding.tvConfidenceAutoLine.text = "⚠️ Données insuffisantes (Dom ${hForm.matchesCount}/5M • Ext ${aForm.matchesCount}/5M) — aucune stat inventée"
                }
            } else {
                binding.layoutMatchAnalysis.visibility = View.GONE
            }
            binding.tvPronoSummary.text = ticket.pronosticSummary.ifBlank {
                ticket.matches.firstOrNull()?.prediction ?: "Appuyer pour charger l'analyse Poisson 5M"
            }

            binding.tvTotalOdds.text = if (ticket.totalOdds > 0.0) {
                String.format(Locale.US, "%.2f", ticket.totalOdds)
            } else if (ticket.confidencePercent > 0) {
                "${ticket.confidencePercent}/100"
            } else {
                "POISSON"
            }

            binding.tvConfidenceValue.text = if (ticket.confidencePercent > 0) {
                "Indice modèle : ${ticket.confidencePercent}/100 (non probabiliste) • LA CONFIANCE RESTE"
            } else {
                "Données réelles API v4 • LA CONFIANCE RESTE"
            }

            binding.tvOpenAnalysis.visibility = if (showAnalysisAction) View.VISIBLE else View.GONE
            binding.tvOpenAnalysis.text = when {
                isLocked -> "🔒 VIP"
                ticket.hasAnalysis5m -> "✓ VOIR ANALYSE"
                else -> "⚡ ANALYSER"
            }
            binding.tvOpenAnalysis.setOnClickListener {
                if (isLocked) onUnlockClicked() else onAnalyzeClicked(ticket)
            }

            binding.root.setOnClickListener {
                if (isLocked) onUnlockClicked() else onAnalyzeClicked(ticket)
            }
        }
    }
}
