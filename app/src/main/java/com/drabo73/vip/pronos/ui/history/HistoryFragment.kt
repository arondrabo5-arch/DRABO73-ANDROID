package com.drabo73.vip.pronos.ui.history

import androidx.appcompat.app.AlertDialog
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.drabo73.vip.pronos.R
import com.drabo73.vip.pronos.data.model.PronoTicket
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.drabo73.vip.pronos.data.repository.PronoRepository
import com.drabo73.vip.pronos.databinding.FragmentHistoryBinding
import com.drabo73.vip.pronos.ui.pronos.PronoTicketAdapter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class HistoryFragment : Fragment() {

    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!

    private val repository = PronoRepository()
    private lateinit var adapter: PronoTicketAdapter
    private var isLoadingHistory: Boolean = false
    private var cooldownJob: Job? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = PronoTicketAdapter(
            isUserVip = true,
            onUnlockClicked = {},
            onAnalyzeClicked = { ticket -> showHistoryDetailDialog(ticket) }
        )
        binding.rvHistoryList.layoutManager = LinearLayoutManager(requireContext())
        binding.rvHistoryList.adapter = adapter

        binding.btnRefreshHistory.setOnClickListener {
            if (!isLoadingHistory && repository.getRemainingCooldownSeconds() == 0) {
                loadHistory(forceRefresh = true)
            } else {
                startCooldownWatcher()
            }
        }

        binding.tvHistoryStatus.setOnClickListener {
            if (!isLoadingHistory && repository.getRemainingCooldownSeconds() == 0) {
                loadHistory(forceRefresh = true)
            } else {
                startCooldownWatcher()
            }
        }

        updateRefreshButtonState()
        loadHistory(forceRefresh = false)
    }

    private fun updateRefreshButtonState() {
        val b = _binding ?: return
        val rem = repository.getRemainingCooldownSeconds()
        when {
            isLoadingHistory -> {
                b.btnRefreshHistory.isEnabled = false
                b.btnRefreshHistory.alpha = 0.65f
                b.btnRefreshHistory.text = "↻ Actualisation..."
            }
            rem > 0 -> {
                b.btnRefreshHistory.isEnabled = false
                b.btnRefreshHistory.alpha = 0.55f
                b.btnRefreshHistory.text = "⏳ Réessayer (${rem}s)"
            }
            else -> {
                b.btnRefreshHistory.isEnabled = true
                b.btnRefreshHistory.alpha = 1.0f
                b.btnRefreshHistory.text = "↻ Actualiser l'historique"
            }
        }
    }

    private fun startCooldownWatcher() {
        cooldownJob?.cancel()
        cooldownJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isAdded && _binding != null) {
                val rem = repository.getRemainingCooldownSeconds()
                updateRefreshButtonState()
                if (rem <= 0) break
                delay(1000L)
            }
        }
    }

    private fun loadHistory(forceRefresh: Boolean = false) {
        val bInitial = _binding ?: return
        val rem = repository.getRemainingCooldownSeconds()
        if (rem > 0) {
            bInitial.progressHistory.visibility = View.GONE
            bInitial.tvHistoryStatus.text = "⏳ Limitation API HTTP 429 active : réessayez dans ${rem}s."
            bInitial.tvHistoryStatus.visibility = View.VISIBLE
            updateRefreshButtonState()
            startCooldownWatcher()
            return
        }
        isLoadingHistory = true
        updateRefreshButtonState()
        bInitial.progressHistory.visibility = View.VISIBLE
        bInitial.tvHistoryStatus.visibility = View.GONE
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = repository.loadRealHistory(forceRefresh = forceRefresh)
                val b = _binding ?: return@launch
                if (!isAdded) return@launch
                if (result.retryAfterSeconds > 0 || repository.getRemainingCooldownSeconds() > 0) {
                    startCooldownWatcher()
                }
                when {
                    result.errorMessage != null -> {
                        b.tvHistoryStatus.text = "⚠️ Erreur serveur / API : ${result.errorMessage}\n\nAppuyez ici ou sur Actualiser pour réessayer."
                        b.tvHistoryStatus.visibility = View.VISIBLE
                    }
                    result.tickets.isEmpty() -> {
                        b.tvHistoryStatus.text = "Aucun match terminé sur les 14 derniers jours sur football-data.org v4. Appuyez sur Actualiser."
                        b.tvHistoryStatus.visibility = View.VISIBLE
                    }
                    else -> {
                        b.tvHistoryStatus.visibility = View.GONE
                    }
                }
                adapter.submitList(result.tickets, true)
            } finally {
                isLoadingHistory = false
                val current = _binding
                if (current != null) {
                    current.progressHistory.visibility = View.GONE
                    updateRefreshButtonState()
                }
            }
        }
    }

    private fun showHistoryDetailDialog(ticket: PronoTicket) {
        val ctx = requireContext()
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.parseColor("#0D0D12"))
            setPadding(48, 32, 48, 24)
        }
        val tvTitle = TextView(ctx).apply {
            text = "📜 ${ticket.title}"
            textSize = 15f
            setTextColor(resources.getColor(R.color.gold_bright, null))
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, 12)
        }
        val progress = ProgressBar(ctx).apply { isIndeterminate = true }
        val tvBody = TextView(ctx).apply {
            text = "Chargement de l'analyse Poisson & des 5 derniers matchs officiels..."
            textSize = 13f
            setTextColor(resources.getColor(R.color.text_white, null))
            setPadding(0, 12, 0, 0)
        }
        container.addView(tvTitle)
        container.addView(progress)
        container.addView(tvBody)
        val scroll = ScrollView(ctx).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#0D0D12"))
            addView(container)
        }
        val dialog = AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setView(scroll)
            .setPositiveButton("Fermer", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.parseColor("#0D0D12")))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(resources.getColor(R.color.gold_bright, null))
            viewLifecycleOwner.lifecycleScope.launch {
                val res = repository.fetchMatchAnalysisWithMeta(ticket, forceRefresh = false)
                if (!dialog.isShowing || !isAdded) return@launch
                progress.visibility = View.GONE
                val d = res.detail
                tvBody.text = if (d != null && !d.insufficientData) {
                    buildString {
                        appendLine("COMPÉTITION : ${ticket.competitionName}")
                        appendLine("SCORE FINAL OFFICIEL : ${ticket.scoreText}")
                        appendLine("DATE : ${ticket.dateDisplay}")
                        appendLine()
                        appendLine("• 1N2 Poisson : 1=${d.prob1}% | N=${d.probX}% | 2=${d.prob2}%")
                        appendLine("• Double Chance : 1X=${d.prob1X}% | X2=${d.probX2}% | 12=${d.prob12}%")
                        appendLine("• +1.5=${d.over15Pct}% | +2.5=${d.over25Pct}% | BTTS=${d.bttsPct}%")
                        appendLine("• 1ère MT : ${d.halfTimePrediction}")
                        appendLine("• Forme Dom (${d.homeForm.count}/5) : ${d.homeForm.formString}")
                        appendLine("• Forme Ext (${d.awayForm.count}/5) : ${d.awayForm.formString}")
                    }
                } else {
                    buildString {
                        appendLine("COMPÉTITION : ${ticket.competitionName}")
                        appendLine("RÉSULTAT OFFICIEL : ${ticket.scoreText}")
                        appendLine("STATUT : ${ticket.statusLabel}")
                        appendLine("DATE : ${ticket.dateDisplay}")
                        if (!res.errorMessage.isNullOrBlank()) {
                            appendLine()
                            appendLine("ℹ️ ${res.errorMessage}")
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        cooldownJob?.cancel()
        _binding = null
    }
}
