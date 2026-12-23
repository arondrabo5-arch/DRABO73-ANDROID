package com.drabo73.vip.pronos.ui.vip

import androidx.appcompat.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.drabo73.vip.pronos.Drabo73Application
import com.drabo73.vip.pronos.R
import com.drabo73.vip.pronos.data.repository.PronoRepository
import com.drabo73.vip.pronos.databinding.FragmentVipBinding
import com.drabo73.vip.pronos.ui.MainActivity
import com.drabo73.vip.pronos.util.Constants
import kotlinx.coroutines.launch

class VipFragment : Fragment() {

    private var _binding: FragmentVipBinding? = null
    private val binding get() = _binding!!
    private val repository = PronoRepository()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentVipBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        refreshUi()

        binding.btnSubscribeMobileMoney.setOnClickListener {
            showMobileMoneyDialog()
        }

        binding.btnOwnerAdminLogin.setOnClickListener {
            val prefs = Drabo73Application.instance.preferencesManager
            if (prefs.isOwnerAdmin) {
                showOwnerAdminDialog()
            } else {
                showOwnerVerifyDialog()
            }
        }

        binding.btnSubmitVipCode.setOnClickListener {
            val code = binding.etVipCode.text?.toString()?.trim() ?: ""
            if (code.isBlank()) {
                binding.tilVipCode.error = "Veuillez saisir votre code VIP"
                return@setOnClickListener
            }

            if (Constants.isOwnerLoginIdentifier(code) || Constants.isReservedOwnerIdentity(code)) {
                binding.etVipCode.text?.clear()
                binding.tilVipCode.error = null
                Toast.makeText(
                    requireContext(),
                    "Compte Propriétaire ARON73 reconnu : aucun code VIP ni paiement requis.",
                    Toast.LENGTH_LONG
                ).show()
                showOwnerVerifyDialog(prefillIdentifier = code)
                return@setOnClickListener
            }

            binding.btnSubmitVipCode.isEnabled = false
            viewLifecycleOwner.lifecycleScope.launch {
                val (ok, msg) = repository.activateStandardVipCode(code)
                if (!isAdded || _binding == null) return@launch
                if (ok) {
                    val cleanVipCode = code.trim().uppercase().replace(Regex("\\s+"), "")
                    Drabo73Application.instance.preferencesManager.activateStandardVipPass(cleanVipCode)
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                    binding.etVipCode.text?.clear()
                    binding.tilVipCode.error = null
                    (activity as? MainActivity)?.updateVipBadge()
                    refreshUi()
                } else {
                    binding.btnSubmitVipCode.isEnabled = true
                    binding.tilVipCode.error = msg
                }
            }
        }
    }

    fun refreshAccessUi() {
        if (isAdded && _binding != null) {
            refreshUi()
        }
    }

    private fun showOwnerVerifyDialog(prefillIdentifier: String = Constants.OWNER_ALIAS) {
        val ctx = requireContext()
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }
        val tvInfo = TextView(ctx).apply {
            text = "✓ Compte Propriétaire ARON73 / DRABO ARON reconnu.\nStatut accordé : ADMIN + VIP ILLIMITÉ À VIE • Sans code VIP ni paiement Orange/Moov Money.\n(Authentification requise via OWNER_ACCESS_CODE configuré sur Render.)"
            textSize = 12f
            setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.gold_bright))
            setPadding(0, 0, 0, 16)
        }
        val safePrefill = if (Constants.isOwnerLoginIdentifier(prefillIdentifier)) prefillIdentifier.trim() else Constants.OWNER_ALIAS
        val etIdentifier = EditText(ctx).apply {
            hint = "Identifiant Propriétaire (ARON73 ou DRABO ARON)"
            setText(safePrefill)
        }
        val etPasscode = EditText(ctx).apply {
            hint = "Code secret Propriétaire (min. 6 caractères)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        container.addView(tvInfo)
        container.addView(etIdentifier)
        container.addView(etPasscode)

        AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("👑 CONNEXION PROPRIÉTAIRE ADMIN")
            .setView(container)
            .setPositiveButton("Authentifier") { _, _ ->
                val idVal = etIdentifier.text.toString().trim()
                val passVal = etPasscode.text.toString().trim()
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = repository.verifyOwnerAccess(idVal, passVal)
                    if (!isAdded) return@launch
                    if (res.ok && !res.ownerToken.isNullOrBlank()) {
                        Drabo73Application.instance.preferencesManager.activateVerifiedOwnerSession(
                            token = res.ownerToken,
                            email = res.ownerEmail ?: Constants.OWNER_EMAIL
                        )
                        Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
                        (activity as? MainActivity)?.updateVipBadge()
                        if (_binding != null) refreshUi()
                    } else {
                        Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun showOwnerAdminDialog() {
        val ctx = requireContext()
        val prefs = Drabo73Application.instance.preferencesManager
        val token = prefs.ownerSessionToken
        if (token.isNullOrBlank()) {
            showOwnerVerifyDialog()
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val (subs, err) = repository.fetchAdminSubscriptions(token)
            val (vipUsers, usersErr) = repository.fetchAdminVipUsers(token)
            val (couponsText, couponsErr) = repository.fetchOwnerCoupons(token)
            if (!isAdded) return@launch

            val pendingCount = subs.count {
                val st = (it.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "").uppercase()
                st == "PENDING_VALIDATION" || st == "PENDING"
            }
            val activeUsersCount = vipUsers.count { (it.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "") == "ACTIVE" }

            val menuItems = arrayOf(
                "📊 Voir Coupons Duo / Trio / Sécurité",
                "📢 Publier un coupon VIP (illimité/jour)",
                "💳 Gérer Paiements Orange/Moov (${subs.size} total • $pendingCount en attente)",
                "👥 Gérer Pass & Utilisateurs VIP (${vipUsers.size} total • $activeUsersCount actifs)",
                "➕ Créer un Pass VIP Utilisateur",
                "🔓 Déconnexion Admin ARON73"
            )

            val syncNotice = err ?: usersErr
            if (!syncNotice.isNullOrBlank()) {
                Toast.makeText(ctx, syncNotice, Toast.LENGTH_LONG).show()
            }

            AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                .setTitle("👑 Console Admin ARON73 — VIP À VIE")
                .setItems(menuItems) { _, which ->
                    when (which) {
                        0 -> {
                            val msg = if (couponsErr != null) "ℹ️ $couponsErr" else couponsText.ifBlank { "Coupons Sécurité / Duo / Trio débloqués à vie." }
                            AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                                .setTitle("👑 Coupons Officiels VIP")
                                .setMessage(msg)
                                .setPositiveButton("Retour") { _, _ -> showOwnerAdminDialog() }
                                .setNeutralButton("💬 WhatsApp") { _, _ ->
                                    val shareBody = "👑 DRABO73 VIP PRONOS V4.0.1 — « LA CONFIANCE RESTE »\n\n$msg"
                                    try {
                                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=${Uri.encode(shareBody)}")))
                                    } catch (_: Exception) {
                                        val send = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, shareBody)
                                        }
                                        startActivity(Intent.createChooser(send, "Partager les coupons"))
                                    }
                                }
                                .setNegativeButton("Fermer", null)
                                .show()
                        }
                        1 -> showPublishVipCouponDialog(token)
                        2 -> showAdminSubscriptionsManager(token, subs)
                        3 -> showAdminVipUsersManager(token, vipUsers)
                        4 -> showCreateVipUserDialog(token)
                        5 -> {
                            prefs.revokeVip()
                            (activity as? MainActivity)?.updateVipBadge()
                            if (_binding != null) refreshUi()
                            Toast.makeText(ctx, "Session Admin déconnectée.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                .setNegativeButton("Fermer", null)
                .show()
        }
    }

    private fun showPublishVipCouponDialog(token: String) {
        val ctx = requireContext()
        val categories = arrayOf("VIP_GOLD", "SECURITE", "DUO", "TRIO")
        var selectedCat = "VIP_GOLD"

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val etTitle = EditText(ctx).apply {
            hint = "Titre du coupon (ex: Coupon Matin 19/12)"
            setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.text_white))
            setHintTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.text_muted))
        }
        val spinnerCat = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, categories)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    selectedCat = categories[position]
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        val etPicks = EditText(ctx).apply {
            hint = "1 match par ligne : Équipe A vs Équipe B | Pronostic"
            minLines = 3
            setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.text_white))
            setHintTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.text_muted))
        }
        val etNote = EditText(ctx).apply {
            hint = "Note / analyse courte (optionnel)"
            setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.text_white))
            setHintTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.text_muted))
        }
        container.addView(etTitle)
        container.addView(spinnerCat)
        container.addView(etPicks)
        container.addView(etNote)

        AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("📢 Publier un Coupon VIP (ARON73)")
            .setView(container)
            .setPositiveButton("Publier") { _, _ ->
                val title = etTitle.text.toString().trim()
                val note = etNote.text.toString().trim()
                val parsedPicks = etPicks.text.toString().lines().mapNotNull { line ->
                    val parts = line.split("|", limit = 2)
                    if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        Pair(parts[0].trim(), parts[1].trim())
                    } else null
                }
                if (title.isBlank() || parsedPicks.isEmpty()) {
                    Toast.makeText(ctx, "Entrez un titre et au moins 1 ligne 'Match | Pronostic'.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    val (ok, msg) = repository.publishAdminCoupon(token, title, selectedCat, note, parsedPicks)
                    if (!isAdded) return@launch
                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                    if (ok) showOwnerAdminDialog()
                }
            }
            .setNeutralButton("Gérer publiés") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val (published, err) = repository.fetchPublishedCoupons(ownerToken = token)
                    if (!isAdded) return@launch
                    if (published.isEmpty()) {
                        Toast.makeText(ctx, err ?: "Aucun coupon publié pour l'instant.", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    val labels = published.map { c ->
                        val t = c.get("title")?.takeIf { !it.isJsonNull }?.asString ?: "Coupon"
                        val cat = c.get("category")?.takeIf { !it.isJsonNull }?.asString ?: "VIP"
                        val dt = c.get("dateKey")?.takeIf { !it.isJsonNull }?.asString ?: ""
                        "🗑 [$cat] $t ($dt)"
                    }.toTypedArray()
                    AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                        .setTitle("Supprimer un coupon publié")
                        .setItems(labels) { _, idx ->
                            val cid = published[idx].get("id")?.takeIf { !it.isJsonNull }?.asString ?: return@setItems
                            viewLifecycleOwner.lifecycleScope.launch {
                                val (ok, msg) = repository.deleteAdminCoupon(token, cid)
                                if (!isAdded) return@launch
                                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                                if (ok) showOwnerAdminDialog()
                            }
                        }
                        .setNegativeButton("Retour") { _, _ -> showOwnerAdminDialog() }
                        .show()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun showAdminSubscriptionsManager(token: String, subs: List<com.google.gson.JsonObject>) {
        val ctx = requireContext()
        if (subs.isEmpty()) {
            AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                .setTitle("💳 Paiements Orange / Moov Money")
                .setMessage("Aucune demande de paiement enregistrée sur le serveur.")
                .setPositiveButton("Retour") { _, _ -> showOwnerAdminDialog() }
                .show()
            return
        }
        val labels = subs.map { s ->
            val name = s.get("name")?.takeIf { !it.isJsonNull }?.asString ?: "-"
            val phone = s.get("phone")?.takeIf { !it.isJsonNull }?.asString ?: "-"
            val method = s.get("paymentMethod")?.takeIf { !it.isJsonNull }?.asString ?: "MOBILE"
            val plan = s.get("plan")?.takeIf { !it.isJsonNull }?.asString ?: "-"
            val ref = s.get("transactionRef")?.takeIf { !it.isJsonNull }?.asString ?: "-"
            val st = s.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "PENDING_VALIDATION"
            "[$st] $name ($phone)\n$method • $plan • Réf: $ref"
        }.toTypedArray()

        AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("💳 Paiements (${subs.size}) — Appuyer pour gérer")
            .setItems(labels) { _, index ->
                val item = subs[index]
                val subId = item.get("id")?.takeIf { !it.isJsonNull }?.asString ?: return@setItems
                val name = item.get("name")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                val phone = item.get("phone")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                val ref = item.get("transactionRef")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                val st = item.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "PENDING_VALIDATION"
                val code = item.get("issuedVipCode")?.takeIf { !it.isJsonNull }?.asString
                val detail = buildString {
                    appendLine("Client : $name ($phone)")
                    appendLine("Référence : $ref")
                    appendLine("Statut actuel : $st")
                    if (!code.isNullOrBlank()) appendLine("Code VIP généré : $code")
                }
                AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                    .setTitle("Gérer Paiement")
                    .setMessage(detail)
                    .setPositiveButton("✓ Approuver (+Pass)") { _, _ ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            val (ok, msg) = repository.reviewAdminSubscription(token, subId, "APPROVED")
                            if (isAdded) Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                            if (ok) showOwnerAdminDialog()
                        }
                    }
                    .setNeutralButton("✕ Rejeter") { _, _ ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            val (ok, msg) = repository.reviewAdminSubscription(token, subId, "REJECTED")
                            if (isAdded) Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                            if (ok) showOwnerAdminDialog()
                        }
                    }
                    .setNegativeButton("🗑 Supprimer") { _, _ ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            val (ok, msg) = repository.deleteAdminSubscription(token, subId)
                            if (isAdded) Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                            if (ok) showOwnerAdminDialog()
                        }
                    }
                    .show()
            }
            .setNegativeButton("Retour") { _, _ -> showOwnerAdminDialog() }
            .show()
    }

    private fun showAdminVipUsersManager(token: String, users: List<com.google.gson.JsonObject>) {
        val ctx = requireContext()
        if (users.isEmpty()) {
            AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                .setTitle("👥 Utilisateurs & Pass VIP")
                .setMessage("Aucun Pass VIP enregistré. Appuyez sur « Créer un Pass VIP ».")
                .setPositiveButton("➕ Créer") { _, _ -> showCreateVipUserDialog(token) }
                .setNegativeButton("Retour") { _, _ -> showOwnerAdminDialog() }
                .show()
            return
        }
        val labels = users.map { u ->
            val name = u.get("name")?.takeIf { !it.isJsonNull }?.asString ?: "-"
            val phone = u.get("phone")?.takeIf { !it.isJsonNull }?.asString ?: "-"
            val code = (u.get("code")?.takeIf { !it.isJsonNull }?.asString ?: u.get("vipCode")?.takeIf { !it.isJsonNull }?.asString ?: "-")
            val st = u.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "ACTIVE"
            "[$st] $name ($phone)\nCode: $code"
        }.toTypedArray()

        AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("👥 Utilisateurs VIP (${users.size})")
            .setItems(labels) { _, index ->
                val u = users[index]
                val uid = u.get("id")?.takeIf { !it.isJsonNull }?.asString ?: return@setItems
                val name = u.get("name")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                val code = (u.get("code")?.takeIf { !it.isJsonNull }?.asString ?: u.get("vipCode")?.takeIf { !it.isJsonNull }?.asString ?: "-")
                val st = u.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "ACTIVE"
                val nextStatus = if (st == "ACTIVE") "SUSPENDED" else "ACTIVE"
                val toggleLabel = if (st == "ACTIVE") "⏸ Suspendre" else "▶ Réactiver"
                AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                    .setTitle("$name • $code ($st)")
                    .setMessage("Pass VIP : $code\nExpiration : ${u.get("expiresAt")?.takeIf { !it.isJsonNull }?.asString ?: "-"}")
                    .setPositiveButton(toggleLabel) { _, _ ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            val (ok, msg) = repository.updateAdminVipUserStatus(token, uid, status = nextStatus)
                            if (isAdded) Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                            if (ok) showOwnerAdminDialog()
                        }
                    }
                    .setNeutralButton("+30 jours") { _, _ ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            val (ok, msg) = repository.updateAdminVipUserStatus(token, uid, status = "ACTIVE", extendDays = 30)
                            if (isAdded) Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                            if (ok) showOwnerAdminDialog()
                        }
                    }
                    .setNegativeButton("🗑 Supprimer") { _, _ ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            val (ok, msg) = repository.deleteAdminVipUser(token, uid)
                            if (isAdded) Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                            if (ok) showOwnerAdminDialog()
                        }
                    }
                    .show()
            }
            .setPositiveButton("➕ Créer Pass") { _, _ -> showCreateVipUserDialog(token) }
            .setNegativeButton("Retour") { _, _ -> showOwnerAdminDialog() }
            .show()
    }

    private fun showCreateVipUserDialog(token: String) {
        val ctx = requireContext()
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }
        val etName = EditText(ctx).apply { hint = "Nom du client" }
        val etPhone = EditText(ctx).apply { hint = "Téléphone (+226...)" }
        val etCode = EditText(ctx).apply { hint = "Code VIP personnalisé (optionnel)" }
        val rgPlan = RadioGroup(ctx).apply {
            addView(RadioButton(ctx).apply { id = 1; text = "Pass 7 Jours" })
            addView(RadioButton(ctx).apply { id = 2; text = "Pass 30 Jours"; isChecked = true })
            addView(RadioButton(ctx).apply { id = 3; text = "Pass 90 Jours" })
        }
        container.addView(etName)
        container.addView(etPhone)
        container.addView(etCode)
        container.addView(rgPlan)

        AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("➕ Créer un Pass VIP Utilisateur")
            .setView(container)
            .setPositiveButton("Créer") { _, _ ->
                val name = etName.text.toString().trim()
                val phone = etPhone.text.toString().trim()
                val customCode = etCode.text.toString().trim()
                val plan = when (rgPlan.checkedRadioButtonId) {
                    1 -> "7_DAYS"
                    3 -> "90_DAYS"
                    else -> "30_DAYS"
                }
                if (name.isEmpty() || phone.isEmpty()) {
                    Toast.makeText(ctx, "Nom et téléphone obligatoires.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    val (ok, msg) = repository.createAdminVipUser(token, name, phone, plan, customCode)
                    if (isAdded) Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                    if (ok) showOwnerAdminDialog()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun showMobileMoneyDialog() {
        val ctx = requireContext()
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }
        val etName = EditText(ctx).apply { hint = "Nom et Prénom" }
        val etPhone = EditText(ctx).apply { hint = "Téléphone (+226...)" }
        val etRef = EditText(ctx).apply { hint = "Référence Transaction SMS" }
        val rgPlan = RadioGroup(ctx).apply {
            addView(RadioButton(ctx).apply { id = 1; text = "Pass 7 Jours (5 000 FCFA)" })
            addView(RadioButton(ctx).apply { id = 2; text = "Pass 30 Jours (15 000 FCFA)"; isChecked = true })
            addView(RadioButton(ctx).apply { id = 3; text = "Pass 90 Jours (35 000 FCFA)" })
        }
        val rgMethod = RadioGroup(ctx).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(RadioButton(ctx).apply { id = 10; text = "Orange Money"; isChecked = true })
            addView(RadioButton(ctx).apply { id = 11; text = "Moov Money" })
        }
        val tvTransferInfo = TextView(ctx).apply {
            textSize = 12f
            setPadding(0, 12, 0, 16)
            setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.gold_bright))
        }
        fun updateTransferInfo() {
            val amountStr = when (rgPlan.checkedRadioButtonId) {
                1 -> "5 000 FCFA"
                3 -> "35 000 FCFA"
                else -> "15 000 FCFA"
            }
            val isMoov = rgMethod.checkedRadioButtonId == 11
            val opName = if (isMoov) "Moov Money" else "Orange Money"
            val opNumber = if (isMoov) Constants.MOOV_MONEY_NUMBER else Constants.ORANGE_MONEY_NUMBER
            tvTransferInfo.text = "Transfert $opName vers : $opNumber (DRABO73 VIP)\nMontant exact : $amountStr"
        }
        updateTransferInfo()
        rgPlan.setOnCheckedChangeListener { _, _ -> updateTransferInfo() }
        rgMethod.setOnCheckedChangeListener { _, _ -> updateTransferInfo() }

        container.addView(rgPlan)
        container.addView(rgMethod)
        container.addView(tvTransferInfo)
        container.addView(etName)
        container.addView(etPhone)
        container.addView(etRef)

        AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("Souscription Mobile Money FCFA")
            .setView(container)
            .setPositiveButton("Envoyer") { _, _ ->
                val name = etName.text.toString().trim()
                val phone = etPhone.text.toString().trim()
                val ref = etRef.text.toString().trim()
                val plan = when (rgPlan.checkedRadioButtonId) {
                    1 -> "7_DAYS"
                    3 -> "90_DAYS"
                    else -> "30_DAYS"
                }
                val method = if (rgMethod.checkedRadioButtonId == 11) "MOOV_MONEY" else "ORANGE_MONEY"
                if (name.isEmpty() || phone.isEmpty() || ref.isEmpty()) {
                    Toast.makeText(ctx, "Tous les champs sont obligatoires.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (Constants.isReservedOwnerIdentity(name) || Constants.isReservedOwnerIdentity(phone) || Constants.isReservedOwnerIdentity(ref)) {
                    Toast.makeText(ctx, "Identité Propriétaire protégée : non autorisée pour un compte public.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    val (ok, msg) = repository.submitVipSubscription(name, phone, plan, method, ref)
                    if (isAdded) {
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                    }
                    if (ok && _binding != null) refreshUi()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun refreshUi() {
        val prefs = Drabo73Application.instance.preferencesManager
        val isVip = prefs.isVip
        if (prefs.isOwnerAdmin) {
            binding.tvVipSub.text = "ADMIN • VIP ILLIMITÉ • Portefeuille ${Constants.OWNER_WALLET_PHONE} • Accès gratuit à vie"
            binding.tvCurrentVipStatus.text = "👑 ADMIN ARON73 • VIP À VIE (ADMIN_LIFETIME) — DRABO ARON\n✓ Toutes analyses & Poisson 5M • 1N2 & 1X/X2/12 • 3 scores exacts • +1.5/+2.5 & BTTS • 1ère MT officielle • Coupons Sécurité/Duo/Trio • Historique complet • Toutes compétitions V4 • Zéro limite • Zéro pub • Zéro paiement"
            binding.tvCurrentVipStatus.setBackgroundResource(R.drawable.bg_gold_gradient)
            binding.tvCurrentVipStatus.setTextColor(resources.getColor(android.R.color.black, null))
            binding.btnOwnerAdminLogin.text = "👑 Espace Admin & Coupons Duo/Trio/Sécurité (ARON73)"
            binding.cardSubscriptionPlans.visibility = View.GONE
            binding.cardVipCodeActivation.visibility = View.GONE
        } else if (isVip) {
            binding.tvVipSub.text = "Abonnements officiels Orange Money & Moov Money"
            binding.tvCurrentVipStatus.text = "✓ Membre VIP Actif • « LA CONFIANCE RESTE »"
            binding.tvCurrentVipStatus.setBackgroundResource(R.drawable.bg_gold_gradient)
            binding.tvCurrentVipStatus.setTextColor(resources.getColor(android.R.color.black, null))
            binding.btnOwnerAdminLogin.text = "👑 CONNEXION PROPRIÉTAIRE ADMIN (ARON73)"
            binding.cardSubscriptionPlans.visibility = View.VISIBLE
            binding.cardVipCodeActivation.visibility = View.VISIBLE
            binding.btnSubmitVipCode.text = "Accès VIP Déjà Débloqué"
            binding.btnSubmitVipCode.isEnabled = false
        } else {
            binding.tvVipSub.text = "Abonnements officiels Orange Money & Moov Money"
            binding.tvCurrentVipStatus.text = getString(R.string.vip_status_inactive)
            binding.tvCurrentVipStatus.setBackgroundResource(R.drawable.bg_vip_badge)
            binding.tvCurrentVipStatus.setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.gold_bright))
            binding.btnOwnerAdminLogin.text = "👑 CONNEXION PROPRIÉTAIRE ADMIN"
            binding.cardSubscriptionPlans.visibility = View.VISIBLE
            binding.cardVipCodeActivation.visibility = View.VISIBLE
            binding.btnSubmitVipCode.text = "Valider le Code VIP"
            binding.btnSubmitVipCode.isEnabled = true
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
