package com.drabo73.vip.pronos.ui.bankroll

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.drabo73.vip.pronos.Drabo73Application
import com.drabo73.vip.pronos.R
import com.drabo73.vip.pronos.data.model.BankrollBet
import com.drabo73.vip.pronos.databinding.ItemBankrollHistoryBinding
import java.util.Locale

class BankrollAdapter(
    private val onSetStatus: (BankrollBet, String) -> Unit = { _, _ -> },
    private val onEditBet: (BankrollBet) -> Unit = {},
    private val onDeleteBet: (BankrollBet) -> Unit = {}
) : RecyclerView.Adapter<BankrollAdapter.BankrollViewHolder>() {

    private val bets = mutableListOf<BankrollBet>()

    fun submitList(newBets: List<BankrollBet>) {
        bets.clear()
        bets.addAll(newBets)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BankrollViewHolder {
        val binding = ItemBankrollHistoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return BankrollViewHolder(binding)
    }

    override fun onBindViewHolder(holder: BankrollViewHolder, position: Int) {
        holder.bind(bets[position], onSetStatus, onEditBet, onDeleteBet)
    }

    override fun getItemCount(): Int = bets.size

    class BankrollViewHolder(private val binding: ItemBankrollHistoryBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(
            bet: BankrollBet,
            onSetStatus: (BankrollBet, String) -> Unit,
            onEditBet: (BankrollBet) -> Unit,
            onDeleteBet: (BankrollBet) -> Unit
        ) {
            val unit = try {
                Drabo73Application.instance.preferencesManager.currencyUnit
            } catch (_: Exception) {
                "FCFA"
            }
            binding.tvBetMatchName.text = bet.title
            binding.tvBetDetails.text = "Sélection: ${bet.selection} • Mise: ${bet.stake} $unit • Cote: ${bet.odds}"

            val context = binding.root.context
            when (bet.status) {
                "WON" -> {
                    binding.tvBetStatusBadge.text = "GAGNÉ (+${String.format(Locale.US, "%.2f", bet.netProfit)} $unit)"
                    binding.tvBetStatusBadge.setTextColor(context.getColor(R.color.status_won))
                }
                "LOST" -> {
                    binding.tvBetStatusBadge.text = "PERDU (-${bet.stake} $unit)"
                    binding.tvBetStatusBadge.setTextColor(context.getColor(R.color.status_lost))
                }
                else -> {
                    binding.tvBetStatusBadge.text = "EN COURS"
                    binding.tvBetStatusBadge.setTextColor(context.getColor(R.color.status_pending))
                }
            }

            binding.root.setOnClickListener { onEditBet(bet) }
            binding.btnBetWon.setOnClickListener { onSetStatus(bet, if (bet.status == "WON") "PENDING" else "WON") }
            binding.btnBetLost.setOnClickListener { onSetStatus(bet, if (bet.status == "LOST") "PENDING" else "LOST") }
            binding.btnBetEdit.setOnClickListener { onEditBet(bet) }
            binding.btnBetDelete.setOnClickListener { onDeleteBet(bet) }
        }
    }
}
