package com.drabo73.vip.pronos.ui.pronos

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.drabo73.vip.pronos.R
import com.drabo73.vip.pronos.data.model.PronoTicket
import com.drabo73.vip.pronos.databinding.ItemPronoTicketBinding
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class PronoTicketAdapter(
    private var isUserVip: Boolean,
    private val onUnlockClicked: () -> Unit,
    private val onAnalyzeClicked: (PronoTicket) -> Unit = {},
    private val showAnalysisAction: Boolean = true
) : RecyclerView.Adapter<PronoTicketAdapter.TicketViewHolder>() {

    private val tickets = mutableListOf<PronoTicket>()

    companion object {
        private val imageCache = LruCache<String, Bitmap>(48)
        private val imageExecutor = Executors.newFixedThreadPool(3)
        private val mainHandler = Handler(Looper.getMainLooper())
    }

    fun submitList(newTickets: List<PronoTicket>, isVip: Boolean) {
        this.isUserVip = isVip
        tickets.clear()
        tickets.addAll(newTickets)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TicketViewHolder {
        val binding = ItemPronoTicketBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TicketViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TicketViewHolder, position: Int) {
        val ticket = tickets[position]
        val prevComp = if (position > 0) tickets[position - 1].competitionName else ""
        val showLeagueHeader = ticket.competitionName.isBlank() ||
            position == 0 ||
            !ticket.competitionName.equals(prevComp, ignoreCase = true)
        holder.bind(ticket, showLeagueHeader)
    }

    override fun getItemCount(): Int = tickets.size

    private fun extractInitials(teamName: String, fallback: String): String {
        val words = teamName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            words.size >= 2 -> "${words[0].first()}${words[1].first()}".uppercase(Locale.US)
            teamName.trim().length >= 3 -> teamName.trim().take(3).uppercase(Locale.US)
            teamName.trim().isNotEmpty() -> teamName.trim().uppercase(Locale.US)
            else -> fallback
        }
    }

    private fun bindRemoteLogo(
        imageView: ImageView,
        fallbackInitials: TextView?,
        url: String?,
        isLeagueEmblem: Boolean = false
    ) {
        imageView.tag = url
        if (url.isNullOrBlank() || url.lowercase(Locale.US).endsWith(".svg")) {
            if (isLeagueEmblem) {
                imageView.setImageResource(R.drawable.ic_shield_check)
                imageView.visibility = View.VISIBLE
            } else {
                imageView.visibility = View.GONE
                fallbackInitials?.visibility = View.VISIBLE
            }
            return
        }

        val cached = imageCache.get(url)
        if (cached != null) {
            imageView.setImageBitmap(cached)
            imageView.visibility = View.VISIBLE
            fallbackInitials?.visibility = View.GONE
            return
        }

        if (isLeagueEmblem) {
            imageView.setImageResource(R.drawable.ic_shield_check)
            imageView.visibility = View.VISIBLE
        } else {
            imageView.visibility = View.GONE
            fallbackInitials?.visibility = View.VISIBLE
        }

        imageExecutor.execute {
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 6000
                    readTimeout = 6000
                    setRequestProperty("User-Agent", "DRABO73-Android/4.0.1")
                }
                val statusCode = conn.responseCode
                val bmp = if (statusCode in 200..299) {
                    conn.inputStream.use { stream -> BitmapFactory.decodeStream(stream) }
                } else {
                    null
                }
                conn.disconnect()
                if (bmp != null) {
                    imageCache.put(url, bmp)
                    mainHandler.post {
                        if (imageView.tag == url) {
                            imageView.setImageBitmap(bmp)
                            imageView.visibility = View.VISIBLE
                            fallbackInitials?.visibility = View.GONE
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    inner class TicketViewHolder(private val binding: ItemPronoTicketBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(ticket: PronoTicket, showLeagueHeader: Boolean) {
            if (showLeagueHeader) {
                binding.layoutLeagueHeader.visibility = View.VISIBLE
                binding.tvLeagueHeader.text = ticket.competitionName.ifBlank { "Compétition Officielle" }
                binding.tvCategoryBadge.text = ticket.category.displayName
                bindRemoteLogo(
                    imageView = binding.ivLeagueEmblem,
                    fallbackInitials = null,
                    url = ticket.competitionEmblemUrl,
                    isLeagueEmblem = true
                )
            } else {
                binding.layoutLeagueHeader.visibility = View.GONE
            }

            val shortDay = if (ticket.dateKey.length == 10) {
                "${ticket.dateKey.substring(8, 10)}/${ticket.dateKey.substring(5, 7)}"
            } else {
                ""
            }
            binding.tvTicketDate.text = if (ticket.kickoffTime.isNotBlank() && ticket.statusLabel.isNotBlank()) {
                if (shortDay.isNotBlank()) "$shortDay • ${ticket.kickoffTime} GMT • ${ticket.statusLabel}"
                else "${ticket.kickoffTime} GMT • ${ticket.statusLabel}"
            } else {
                ticket.dateDisplay
            }

            val showScoreboard = ticket.awayTeamName.isNotBlank() && ticket.matches.size <= 1
            if (showScoreboard) {
                binding.layoutScoreboard.visibility = View.VISIBLE
                binding.dividerTicket.visibility = View.VISIBLE
                val homeLabel = ticket.homeTeamName.ifBlank { ticket.title }
                val awayLabel = ticket.awayTeamName
                binding.tvTicketTitle.text = homeLabel
                binding.tvAwayTeamTitle.visibility = View.VISIBLE
                binding.tvAwayTeamTitle.text = awayLabel
                binding.tvHomeInitials.text = extractInitials(homeLabel, "DOM")
                binding.tvAwayInitials.text = extractInitials(awayLabel, "EXT")
                bindRemoteLogo(binding.ivHomeCrest, binding.tvHomeInitials, ticket.homeCrestUrl, false)
                bindRemoteLogo(binding.ivAwayCrest, binding.tvAwayInitials, ticket.awayCrestUrl, false)
                binding.tvMatchScore.text = ticket.scoreText.ifBlank { "VS" }
            } else {
                binding.layoutScoreboard.visibility = View.GONE
                binding.dividerTicket.visibility = View.GONE
            }

            val subAdapter = SubMatchAdapter(ticket.matches)
            binding.rvMatches.layoutManager = LinearLayoutManager(binding.root.context)
            binding.rvMatches.adapter = subAdapter

            val isLocked = ticket.isVipOnly && !isUserVip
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
            binding.tvOpenAnalysis.setOnClickListener {
                if (isLocked) onUnlockClicked() else onAnalyzeClicked(ticket)
            }

            binding.root.setOnClickListener {
                if (isLocked) onUnlockClicked() else onAnalyzeClicked(ticket)
            }
        }
    }
}
