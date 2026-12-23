package com.drabo73.vip.pronos.ui.pronos

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.drabo73.vip.pronos.data.model.SubMatch
import com.drabo73.vip.pronos.databinding.ItemSubMatchBinding
import java.util.Locale

class SubMatchAdapter(
    private val matches: List<SubMatch>
) : RecyclerView.Adapter<SubMatchAdapter.SubMatchViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SubMatchViewHolder {
        val binding = ItemSubMatchBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return SubMatchViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SubMatchViewHolder, position: Int) {
        holder.bind(matches[position])
    }

    override fun getItemCount(): Int = matches.size

    class SubMatchViewHolder(private val binding: ItemSubMatchBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(match: SubMatch) {
            binding.tvLeague.text = match.league
            binding.tvTeams.text = match.matchName
            binding.tvPrediction.text = match.prediction
            binding.tvMatchOdd.text = if (match.odds > 0.0) {
                String.format(Locale.US, "%.2f", match.odds)
            } else {
                "API v4"
            }
        }
    }
}
