package com.drabo73.vip.pronos.ui.bankroll

import androidx.appcompat.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.RadioButton
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.drabo73.vip.pronos.Drabo73Application
import com.drabo73.vip.pronos.R
import com.drabo73.vip.pronos.data.model.BankrollBet
import com.drabo73.vip.pronos.data.repository.BankrollRepository
import com.drabo73.vip.pronos.databinding.FragmentBankrollBinding
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

class BankrollFragment : Fragment() {

    private var _binding: FragmentBankrollBinding? = null
    private val binding get() = _binding!!

    private val repository by lazy {
        BankrollRepository(Drabo73Application.instance.database.bankrollDao())
    }
    private lateinit var adapter: BankrollAdapter
    private var currentBets: List<BankrollBet> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBankrollBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = BankrollAdapter(
            onSetStatus = { bet, newStatus ->
                viewLifecycleOwner.lifecycleScope.launch {
                    repository.update(bet.copy(status = newStatus))
                }
            },
            onEditBet = { bet ->
                showAddOrEditBetDialog(bet)
            },
            onDeleteBet = { bet ->
                AlertDialog.Builder(requireContext(), R.style.Theme_Drabo73VipPronos_Dialog)
                    .setTitle("Supprimer ce pari ?")
                    .setMessage("${bet.title} (${bet.selection})")
                    .setPositiveButton("Supprimer") { _, _ ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            repository.delete(bet)
                            if (isAdded) {
                                Toast.makeText(requireContext(), "Pari supprimé", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .setNegativeButton("Annuler", null)
                    .show()
            }
        )
        binding.rvBankrollBets.layoutManager = LinearLayoutManager(requireContext())
        binding.rvBankrollBets.adapter = adapter

        binding.btnAddNewBet.setOnClickListener {
            showAddOrEditBetDialog(null)
        }

        binding.btnEditInitialCapital.setOnClickListener {
            showEditInitialCapitalDialog()
        }

        binding.btnClearAllBets.setOnClickListener {
            if (currentBets.isEmpty()) {
                Toast.makeText(requireContext(), "Aucun pari à supprimer.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            AlertDialog.Builder(requireContext(), R.style.Theme_Drabo73VipPronos_Dialog)
                .setTitle("Vider l'historique Bankroll ?")
                .setMessage("Cette action supprime les ${currentBets.size} paris enregistrés localement.")
                .setPositiveButton("Tout supprimer") { _, _ ->
                    val toDelete = currentBets.toList()
                    viewLifecycleOwner.lifecycleScope.launch {
                        toDelete.forEach { repository.delete(it) }
                        if (isAdded) {
                            Toast.makeText(requireContext(), "Historique bankroll vidé.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                .setNegativeButton("Annuler", null)
                .show()
        }

        observeData()
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            calculateStatistics(currentBets)
            adapter.notifyDataSetChanged()
        }
    }

    private fun observeData() {
        viewLifecycleOwner.lifecycleScope.launch {
            repository.allBets.collectLatest { bets ->
                currentBets = bets
                adapter.submitList(bets)
                calculateStatistics(bets)
            }
        }
    }

    private fun calculateStatistics(bets: List<BankrollBet>) {
        val prefs = Drabo73Application.instance.preferencesManager
        val initialCapital = prefs.initialBankroll.toDouble()
        val unit = prefs.currencyUnit
        var netProfit = 0.0
        var totalStaked = 0.0
        var wonCount = 0
        var settledCount = 0

        for (bet in bets) {
            when (bet.status) {
                "WON" -> {
                    netProfit += bet.netProfit
                    totalStaked += bet.stake
                    wonCount++
                    settledCount++
                }
                "LOST" -> {
                    netProfit += bet.netProfit
                    totalStaked += bet.stake
                    settledCount++
                }
                else -> {}
            }
        }

        val totalCapital = initialCapital + netProfit
        binding.tvTotalCapital.text = String.format(Locale.US, "%.2f %s", totalCapital, unit)
        binding.tvNetProfit.text = String.format(Locale.US, "%s%.2f %s", if (netProfit >= 0) "+ " else "", netProfit, unit)
        binding.tvNetProfit.setTextColor(
            resources.getColor(if (netProfit >= 0) R.color.status_won else R.color.status_lost, null)
        )

        val roi = if (totalStaked > 0) (netProfit / totalStaked) * 100 else 0.0
        binding.tvRoiValue.text = String.format(Locale.US, "%s%.1f %%", if (roi >= 0) "+ " else "", roi)

        val winRate = if (settledCount > 0) (wonCount.toDouble() / settledCount) * 100 else 0.0
        binding.tvWinRate.text = String.format(Locale.US, "%.1f %%", winRate)
    }

    private fun showEditInitialCapitalDialog() {
        val prefs = Drabo73Application.instance.preferencesManager
        val input = EditText(requireContext()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(prefs.initialBankroll.toString())
        }
        AlertDialog.Builder(requireContext(), R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("Capital Initial (${prefs.currencyUnit})")
            .setView(input)
            .setPositiveButton("Enregistrer") { _, _ ->
                val v = input.text.toString().replace(",", ".").toFloatOrNull()
                if (v != null && v > 0f) {
                    prefs.initialBankroll = v
                    calculateStatistics(currentBets)
                    Toast.makeText(requireContext(), "Capital initial mis à jour : $v ${prefs.currencyUnit}", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(requireContext(), "Montant invalide.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun showAddOrEditBetDialog(existingBet: BankrollBet?) {
        val prefs = Drabo73Application.instance.preferencesManager
        val dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_add_bet, null)
        val etMatchTitle = dialogView.findViewById<EditText>(R.id.etMatchTitle)
        val etBetSelection = dialogView.findViewById<EditText>(R.id.etBetSelection)
        val etOdds = dialogView.findViewById<EditText>(R.id.etOdds)
        val etStake = dialogView.findViewById<EditText>(R.id.etStake)
        val rbPending = dialogView.findViewById<RadioButton>(R.id.rbPending)
        val rbWon = dialogView.findViewById<RadioButton>(R.id.rbWon)
        val rbLost = dialogView.findViewById<RadioButton>(R.id.rbLost)

        if (existingBet != null) {
            etMatchTitle.setText(existingBet.title)
            etBetSelection.setText(existingBet.selection)
            etOdds.setText(existingBet.odds.toString())
            etStake.setText(existingBet.stake.toString())
            when (existingBet.status) {
                "WON" -> rbWon.isChecked = true
                "LOST" -> rbLost.isChecked = true
                else -> rbPending.isChecked = true
            }
        } else {
            etStake.setText(prefs.defaultStake.toString())
        }

        AlertDialog.Builder(requireContext(), R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle(if (existingBet == null) "Enregistrer un Pari" else "Modifier le Pari")
            .setView(dialogView)
            .setPositiveButton(if (existingBet == null) "Enregistrer" else "Mettre à jour") { _, _ ->
                val title = etMatchTitle.text.toString().trim()
                val selection = etBetSelection.text.toString().trim()
                val odds = etOdds.text.toString().replace(",", ".").toDoubleOrNull() ?: 1.0
                val stake = etStake.text.toString().replace(",", ".").toDoubleOrNull() ?: 0.0
                val status = when {
                    rbWon.isChecked -> "WON"
                    rbLost.isChecked -> "LOST"
                    else -> "PENDING"
                }

                if (title.isEmpty() || stake <= 0 || odds < 1.0) {
                    Toast.makeText(requireContext(), "Titre, cote >= 1.0 et mise > 0 requis.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                viewLifecycleOwner.lifecycleScope.launch {
                    if (existingBet == null) {
                        repository.insert(
                            BankrollBet(
                                title = title,
                                selection = selection.ifBlank { "Prono VIP" },
                                odds = odds,
                                stake = stake,
                                status = status
                            )
                        )
                        if (isAdded) {
                            Toast.makeText(requireContext(), "Pari enregistré avec succès", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        repository.update(
                            existingBet.copy(
                                title = title,
                                selection = selection.ifBlank { "Prono VIP" },
                                odds = odds,
                                stake = stake,
                                status = status
                            )
                        )
                        if (isAdded) {
                            Toast.makeText(requireContext(), "Pari mis à jour", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
