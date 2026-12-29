package com.drabo73.vip.pronos.ui.support

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.drabo73.vip.pronos.Drabo73Application
import com.drabo73.vip.pronos.data.repository.PronoRepository
import com.drabo73.vip.pronos.databinding.FragmentSupportBinding
import com.drabo73.vip.pronos.util.Constants
import kotlinx.coroutines.launch

class SupportFragment : Fragment() {

    private var _binding: FragmentSupportBinding? = null
    private val binding get() = _binding!!
    private val repository = PronoRepository()

    private val filterCycle = listOf("ALL", "SAFE", "VIP_GOLD", "FUN")

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSupportBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        loadSettingsIntoViews()

        binding.btnCurrencyToggle.setOnClickListener {
            val prefs = Drabo73Application.instance.preferencesManager
            prefs.currencyUnit = if (prefs.currencyUnit == "€") "FCFA" else "€"
            binding.btnCurrencyToggle.text = "Devise : ${prefs.currencyUnit}"
            Toast.makeText(requireContext(), "Devise : ${prefs.currencyUnit}", Toast.LENGTH_SHORT).show()
        }

        binding.btnFilterToggle.setOnClickListener {
            val prefs = Drabo73Application.instance.preferencesManager
            val idx = filterCycle.indexOf(prefs.defaultFilter).let { if (it < 0) 0 else it }
            val next = filterCycle[(idx + 1) % filterCycle.size]
            prefs.defaultFilter = next
            binding.btnFilterToggle.text = "Filtre : $next"
            Toast.makeText(requireContext(), "Filtre par défaut : $next", Toast.LENGTH_SHORT).show()
        }

        binding.btnSaveSettings.setOnClickListener {
            val prefs = Drabo73Application.instance.preferencesManager
            val urlInput = binding.etServerUrl.text.toString().trim().trimEnd('/')
            if (!urlInput.startsWith("https://") && !urlInput.startsWith("http://10.0.2.2") && !urlInput.startsWith("http://127.0.0.1")) {
                Toast.makeText(requireContext(), "URL invalide : utilisez une URL https:// valide.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val bankrollVal = binding.etInitialBankroll.text.toString().replace(",", ".").toFloatOrNull()
            val stakeVal = binding.etDefaultStake.text.toString().replace(",", ".").toFloatOrNull()
            prefs.serverBaseUrl = urlInput
            if (bankrollVal != null && bankrollVal > 0f) prefs.initialBankroll = bankrollVal
            if (stakeVal != null && stakeVal > 0f) prefs.defaultStake = stakeVal
            repository.clearCaches()
            loadSettingsIntoViews()
            Toast.makeText(requireContext(), "Paramètres enregistrés (${prefs.serverBaseUrl})", Toast.LENGTH_SHORT).show()
        }

        binding.btnClearCache.setOnClickListener {
            repository.clearCaches()
            Toast.makeText(requireContext(), "Cache matchs & analyses vidé.", Toast.LENGTH_SHORT).show()
        }

        binding.btnResetSettings.setOnClickListener {
            val prefs = Drabo73Application.instance.preferencesManager
            prefs.resetCustomSettings()
            repository.clearCaches()
            loadSettingsIntoViews()
            Toast.makeText(requireContext(), "Paramètres réinitialisés vers Render officiel.", Toast.LENGTH_SHORT).show()
        }

        binding.btnRunDiagnostic.setOnClickListener {
            val baseUrl = Drabo73Application.instance.preferencesManager.serverBaseUrl
            binding.tvServerDiagnosticUrl.text = baseUrl
            binding.tvDiagnosticResult.text = "Test en cours sur $baseUrl..."
            viewLifecycleOwner.lifecycleScope.launch {
                val checks = repository.runServerDiagnostics()
                if (_binding == null) return@launch
                val report = checks.joinToString("\n") { c ->
                    val badge = if (c.ok) "✓" else "✗"
                    "$badge ${c.endpoint} -> ${c.summary}"
                }
                binding.tvDiagnosticResult.text = report
            }
        }

        binding.btnJoinWhatsAppGroup.setOnClickListener {
            openExternalUrl(Constants.WHATSAPP_GROUP_URL, "WhatsApp ou navigateur introuvable sur cet appareil.")
        }

        binding.btnTelegram.setOnClickListener {
            openExternalUrl(Constants.TELEGRAM_CHANNEL_URL, "Telegram ou navigateur introuvable sur cet appareil.")
        }

        binding.btnWhatsApp.setOnClickListener {
            openExternalUrl(Constants.WHATSAPP_CONTACT_URL, "WhatsApp ou navigateur introuvable sur cet appareil.")
        }
    }

    private fun loadSettingsIntoViews() {
        val prefs = Drabo73Application.instance.preferencesManager
        binding.etServerUrl.setText(prefs.serverBaseUrl)
        binding.etInitialBankroll.setText(prefs.initialBankroll.toString())
        binding.etDefaultStake.setText(prefs.defaultStake.toString())
        binding.btnCurrencyToggle.text = "Devise : ${prefs.currencyUnit}"
        binding.btnFilterToggle.text = "Filtre : ${prefs.defaultFilter}"
        binding.tvServerDiagnosticUrl.text = prefs.serverBaseUrl
    }

    private fun openExternalUrl(url: String, fallbackMsg: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(requireContext(), fallbackMsg, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
