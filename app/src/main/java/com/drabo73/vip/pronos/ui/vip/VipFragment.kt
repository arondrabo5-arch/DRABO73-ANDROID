package com.drabo73.vip.pronos.ui.vip

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.util.Base64
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.drabo73.vip.pronos.Drabo73Application
import com.drabo73.vip.pronos.R
import com.drabo73.vip.pronos.data.repository.PronoRepository
import com.drabo73.vip.pronos.databinding.FragmentVipBinding
import com.drabo73.vip.pronos.ui.MainActivity
import com.drabo73.vip.pronos.util.Constants
import com.drabo73.vip.pronos.util.SafeJson
import com.drabo73.vip.pronos.util.safeAsObj
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class VipFragment : Fragment() {

    private var _binding: FragmentVipBinding? = null
    private val binding get() = _binding!!
    private val repository = PronoRepository()

    private var pendingProofDataUrl: String? = null
    private var pendingProofFileName: String? = null
    private var activeProofStatusLabel: TextView? = null
    private var proofPickerCallback: ((dataUrl: String?, fileName: String?, error: String?) -> Unit)? = null

    private val proofImagePicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val (dataUrl, fileName, err) = encodeProofImageToDataUrl(uri)
        val cb = proofPickerCallback
        if (cb != null) {
            cb(dataUrl, fileName, err)
        } else {
            if (err != null) {
                Toast.makeText(requireContext(), err, Toast.LENGTH_LONG).show()
            } else {
                pendingProofDataUrl = dataUrl
                pendingProofFileName = fileName
                activeProofStatusLabel?.text = "✓ Capture prête : ${fileName ?: "preuve.jpg"}"
            }
        }
    }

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

        binding.btnCopyOrangeNumber.setOnClickListener {
            copyReceivingPhone("Orange Money")
        }

        binding.btnCopyWaveNumber.setOnClickListener {
            copyReceivingPhone("Wave")
        }

        binding.btnSubscribeMobileMoney.setOnClickListener {
            showMobileMoneyDialog()
        }

        binding.btnPaymentHistory.setOnClickListener {
            showPaymentHistoryDialog()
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

    private fun copyText(label: String, value: String, toastMessage: String) {
        val ctx = context ?: return
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(ctx, toastMessage, Toast.LENGTH_SHORT).show()
    }

    private fun copyReceivingPhone(methodLabel: String, phone: String = Constants.OFFICIAL_PAYMENT_PHONE_DISPLAY) {
        copyText("DRABO73 $methodLabel", phone, "Numéro $methodLabel copié : $phone")
    }

    private fun formatPaymentMethodLabel(method: String?): String {
        return when ((method ?: "").uppercase(Locale.ROOT)) {
            "WAVE" -> "Wave"
            "MOOV_MONEY" -> "Moov Money"
            else -> "Orange Money"
        }
    }

    private fun generatePaymentReference(method: String): String {
        val prefix = if (method.equals("WAVE", ignoreCase = true)) "WV" else "OM"
        val df = SimpleDateFormat("yyyyMMdd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Africa/Ouagadougou")
        }
        val bytes = ByteArray(2)
        SecureRandom().nextBytes(bytes)
        val hex = bytes.joinToString("") { String.format(Locale.US, "%02X", it) }
        return "D73-$prefix-${df.format(Date())}-$hex"
    }

    private fun resolveFileName(uri: Uri): String {
        val ctx = context ?: return "preuve.jpg"
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val raw = cursor.getString(idx)?.trim()
                        if (!raw.isNullOrBlank()) return raw.take(60)
                    }
                }
            }
        } catch (_: Exception) {}
        return "preuve_paiement.jpg"
    }

    private fun encodeProofImageToDataUrl(uri: Uri): Triple<String?, String?, String?> {
        val ctx = context ?: return Triple(null, null, "Contexte Android indisponible.")
        return try {
            val mime = (ctx.contentResolver.getType(uri) ?: "").lowercase(Locale.ROOT)
            if (mime.isNotBlank() && mime !in setOf("image/jpeg", "image/jpg", "image/png", "image/webp")) {
                return Triple(null, null, "Format non supporté. Choisissez PNG, JPEG ou WEBP.")
            }
            val rawBytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return Triple(null, null, "Impossible de lire l'image sélectionnée.")
            if (rawBytes.size > 8 * 1024 * 1024) {
                return Triple(null, null, "Image trop volumineuse (max 8 Mo avant compression).")
            }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                ?: return Triple(null, null, "Fichier image invalide ou corrompu.")
            val maxWidth = 1080
            val scaled = if (decoded.width > maxWidth) {
                val ratio = maxWidth.toFloat() / decoded.width.toFloat()
                Bitmap.createScaledBitmap(decoded, maxWidth, (decoded.height * ratio).toInt().coerceAtLeast(1), true)
            } else {
                decoded
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 76, out)
            val compressedBytes = out.toByteArray()
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
            val b64 = Base64.encodeToString(compressedBytes, Base64.NO_WRAP)
            val dataUrl = "data:image/jpeg;base64,$b64"
            if (dataUrl.length > 850_000) {
                return Triple(null, null, "Capture trop volumineuse après compression (max 600 Ko).")
            }
            val safeName = resolveFileName(uri).replace(Regex("\\.[^.]+$"), "") + ".jpg"
            Triple(dataUrl, safeName, null)
        } catch (e: Exception) {
            Triple(null, null, "Erreur lecture image : ${e.message}")
        }
    }

    private fun readLocalPaymentHistory(): MutableList<JsonObject> {
        val raw = Drabo73Application.instance.preferencesManager.getPaymentHistoryJson()
        val list = mutableListOf<JsonObject>()
        SafeJson.parseArray(raw)?.forEach { item ->
            item.safeAsObj()?.let { list.add(it) }
        }
        return list
    }

    private fun saveLocalPaymentHistoryEntry(entry: JsonObject) {
        val existing = readLocalPaymentHistory()
        existing.add(0, entry)
        val trimmed = JsonArray()
        existing.take(25).forEach { trimmed.add(it) }
        Drabo73Application.instance.preferencesManager.savePaymentHistoryJson(trimmed.toString())
    }

    private fun showPaymentHistoryDialog() {
        val ctx = requireContext()
        val history = readLocalPaymentHistory()
        if (history.isEmpty()) {
            AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                .setTitle("📋 Historique des demandes")
                .setMessage("Aucune demande de paiement enregistrée depuis cet appareil.\n\nToutes vos demandes réelles Orange Money / Wave envoyées au serveur apparaîtront ici avec leur statut PENDING_VALIDATION.")
                .setPositiveButton("Souscrire") { _, _ -> showMobileMoneyDialog() }
                .setNegativeButton("Fermer", null)
                .show()
            return
        }
        val labels = history.map { item ->
            val st = item.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "PENDING_VALIDATION"
            val method = formatPaymentMethodLabel(item.get("paymentMethod")?.takeIf { !it.isJsonNull }?.asString)
            val price = item.get("priceFCFA")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
            val pRef = item.get("paymentReference")?.takeIf { !it.isJsonNull }?.asString ?: "-"
            val proofFlag = if (item.get("hasProof")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean == true) "Preuve ✓" else "Sans preuve"
            "[$st] $method • $price FCFA\nRéf : $pRef • $proofFlag"
        }.toTypedArray()

        AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("📋 Mes demandes (${history.size})")
            .setItems(labels) { _, idx ->
                val item = history[idx]
                val subId = item.get("id")?.takeIf { !it.isJsonNull }?.asString ?: ""
                val pRef = item.get("paymentReference")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                val txnRef = item.get("transactionRef")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                val phone = item.get("phone")?.takeIf { !it.isJsonNull }?.asString ?: ""
                val method = formatPaymentMethodLabel(item.get("paymentMethod")?.takeIf { !it.isJsonNull }?.asString)
                val price = item.get("priceFCFA")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt ?: 0
                val st = item.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "PENDING_VALIDATION"
                val dt = item.get("createdAt")?.takeIf { !it.isJsonNull }?.asString ?: "-"

                val msg = buildString {
                    appendLine("Moyen : $method")
                    appendLine("Montant : $price FCFA")
                    appendLine("Réf paiement : $pRef")
                    appendLine("Réf SMS : $txnRef")
                    appendLine("Statut : $st")
                    appendLine("Date : $dt")
                    appendLine()
                    append("Votre paiement sera vérifié manuellement par l'administrateur.")
                }
                val builder = AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                    .setTitle("Demande de paiement")
                    .setMessage(msg)
                    .setNegativeButton("Fermer", null)
                if (subId.isNotBlank() && st == "PENDING_VALIDATION" && phone.isNotBlank() && pRef != "-") {
                    builder.setPositiveButton("ENVOYER MA PREUVE") { _, _ ->
                        showUploadProofDialog(subId, pRef, phone)
                    }
                }
                builder.show()
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun showUploadProofDialog(subId: String, paymentReference: String, phone: String) {
        val ctx = requireContext()
        var localProofData: String? = null
        var localProofName: String? = null

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 16)
        }
        val tvInfo = TextView(ctx).apply {
            text = "Demande : $paymentReference\nStatut : PENDING_VALIDATION\nVotre paiement sera vérifié manuellement par l'administrateur."
            textSize = 12f
            setTextColor(ContextCompat.getColor(ctx, R.color.gold_bright))
            setPadding(0, 0, 0, 12)
        }
        val tvProofFile = TextView(ctx).apply {
            text = "Aucune capture sélectionnée"
            textSize = 11f
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            setPadding(0, 8, 0, 8)
        }
        val btnPick = AppCompatButton(ctx).apply {
            text = "📎 Joindre une capture d'écran"
            setBackgroundResource(R.drawable.bg_vip_badge)
            setTextColor(ContextCompat.getColor(ctx, R.color.gold_bright))
            setOnClickListener {
                proofPickerCallback = { dataUrl, fName, err ->
                    if (err != null) {
                        tvProofFile.text = "Erreur : $err"
                    } else {
                        localProofData = dataUrl
                        localProofName = fName
                        tvProofFile.text = "✓ Capture prête : ${fName ?: "preuve.jpg"}"
                    }
                }
                proofImagePicker.launch("image/*")
            }
        }
        val etNote = EditText(ctx).apply {
            hint = "Message / détail du transfert (optionnel)"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_white))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
        }
        container.addView(tvInfo)
        container.addView(btnPick)
        container.addView(tvProofFile)
        container.addView(etNote)

        AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("ENVOYER MA PREUVE")
            .setView(container)
            .setPositiveButton("ENVOYER MA PREUVE") { _, _ ->
                proofPickerCallback = null
                val note = etNote.text.toString().trim()
                if (localProofData.isNullOrBlank() && note.isBlank()) {
                    Toast.makeText(ctx, "Ajoutez une capture ou un message de preuve.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    val (ok, msg) = repository.submitPaymentProof(
                        subscriptionId = subId,
                        paymentReference = paymentReference,
                        phone = phone,
                        proofNote = note.ifBlank { null },
                        proofFileName = localProofName,
                        proofImageData = localProofData
                    )
                    if (!isAdded) return@launch
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                    if (ok) {
                        val updated = readLocalPaymentHistory()
                        val arr = JsonArray()
                        updated.forEach { entry ->
                            if (entry.get("id")?.takeIf { !it.isJsonNull }?.asString == subId) {
                                entry.addProperty("hasProof", true)
                            }
                            arr.add(entry)
                        }
                        Drabo73Application.instance.preferencesManager.savePaymentHistoryJson(arr.toString())
                    }
                }
            }
            .setNegativeButton("Annuler") { _, _ -> proofPickerCallback = null }
            .setOnDismissListener { proofPickerCallback = null }
            .show()
    }

    private fun showOwnerVerifyDialog(prefillIdentifier: String = Constants.OWNER_ALIAS) {
        val ctx = requireContext()
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }
        val tvInfo = TextView(ctx).apply {
            text = "✓ Compte Propriétaire ARON73 / DRABO ARON.\nStatut accordé : ADMIN + VIP ILLIMITÉ À VIE • Sans code VIP ni paiement Orange Money / Wave.\n(Vérification sécurisée côté serveur via OWNER_ACCESS_CODE.)"
            textSize = 12f
            setTextColor(ContextCompat.getColor(requireContext(), R.color.gold_bright))
            setPadding(0, 0, 0, 20)
        }
        val lblId = TextView(ctx).apply {
            text = "1. Identifiant Propriétaire (ARON73 ou DRABO ARON)"
            textSize = 11f
            setTextColor(ContextCompat.getColor(requireContext(), R.color.text_white))
        }
        val safePrefill = if (Constants.isOwnerLoginIdentifier(prefillIdentifier)) Constants.stripInvisibleChars(prefillIdentifier).trim() else Constants.OWNER_ALIAS
        val etIdentifier = EditText(ctx).apply {
            hint = "ARON73 ou DRABO ARON"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(safePrefill)
            setSingleLine(true)
        }
        val lblPass = TextView(ctx).apply {
            text = "2. Code secret Propriétaire (mot de passe Render)"
            textSize = 11f
            setTextColor(ContextCompat.getColor(requireContext(), R.color.text_white))
            setPadding(0, 16, 0, 0)
        }
        val etPasscode = EditText(ctx).apply {
            hint = "Saisissez votre code secret Propriétaire"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val cbShow = CheckBox(ctx).apply {
            text = "Afficher le code secret"
            textSize = 12f
            setTextColor(ContextCompat.getColor(requireContext(), R.color.text_white))
            setOnCheckedChangeListener { _, checked ->
                val cursor = etPasscode.selectionEnd
                etPasscode.inputType = if (checked) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                if (cursor >= 0 && cursor <= (etPasscode.text?.length ?: 0)) {
                    etPasscode.setSelection(cursor)
                }
            }
        }
        val tvError = TextView(ctx).apply {
            textSize = 12f
            setTextColor(0xFFFCA5A5.toInt())
            visibility = View.GONE
            setPadding(0, 12, 0, 0)
        }
        container.addView(tvInfo)
        container.addView(lblId)
        container.addView(etIdentifier)
        container.addView(lblPass)
        container.addView(etPasscode)
        container.addView(cbShow)
        container.addView(tvError)

        val dialog = AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("👑 CONNEXION PROPRIÉTAIRE ADMIN")
            .setView(container)
            .setPositiveButton("Authentifier", null)
            .setNegativeButton("Annuler", null)
            .create()

        dialog.setOnShowListener {
            val btnAuth = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            btnAuth.setOnClickListener {
                val idVal = Constants.stripInvisibleChars(etIdentifier.text.toString()).trim()
                val passVal = Constants.stripInvisibleChars(etPasscode.text.toString()).trim()
                tvError.visibility = View.GONE
                btnAuth.isEnabled = false
                btnAuth.text = "Vérification..."
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = repository.verifyOwnerAccess(idVal, passVal)
                    if (!isAdded) return@launch
                    btnAuth.isEnabled = true
                    btnAuth.text = "Authentifier"
                    if (res.ok && !res.ownerToken.isNullOrBlank()) {
                        Drabo73Application.instance.preferencesManager.activateVerifiedOwnerSession(
                            token = res.ownerToken,
                            email = res.ownerEmail ?: Constants.OWNER_EMAIL
                        )
                        Toast.makeText(requireContext(), "DRABO ARON • ADMINISTRATEUR PROPRIÉTAIRE • VIP À VIE ACTIVÉ 👑", Toast.LENGTH_LONG).show()
                        (activity as? MainActivity)?.updateVipBadge()
                        if (_binding != null) refreshUi()
                        dialog.dismiss()
                    } else {
                        tvError.text = res.message
                        tvError.visibility = View.VISIBLE
                    }
                }
            }
        }
        dialog.show()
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
                "💳 Gérer Paiements Orange/Wave (${subs.size} total • $pendingCount en attente)",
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
            setTextColor(ContextCompat.getColor(ctx, R.color.text_white))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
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
            setTextColor(ContextCompat.getColor(ctx, R.color.text_white))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
        }
        val etNote = EditText(ctx).apply {
            hint = "Note / analyse courte (optionnel)"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_white))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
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

    private fun decodeProofBitmapSafely(dataUrl: String?): Bitmap? {
        if (dataUrl.isNullOrBlank()) return null
        if (!Regex("^data:image/(png|jpeg|webp);base64,[A-Za-z0-9+/=]+$").matches(dataUrl)) return null
        return try {
            val b64 = dataUrl.substringAfter("base64,")
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    private fun showAdminSubscriptionsManager(token: String, subs: List<com.google.gson.JsonObject>) {
        val ctx = requireContext()
        if (subs.isEmpty()) {
            AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                .setTitle("💳 Paiements Orange Money / Wave")
                .setMessage("Aucune demande de paiement enregistrée sur le serveur.")
                .setPositiveButton("Retour") { _, _ -> showOwnerAdminDialog() }
                .show()
            return
        }
        val labels = subs.map { s ->
            val name = s.get("name")?.takeIf { !it.isJsonNull }?.asString ?: "-"
            val phone = s.get("phone")?.takeIf { !it.isJsonNull }?.asString ?: "-"
            val method = formatPaymentMethodLabel(s.get("paymentMethod")?.takeIf { !it.isJsonNull }?.asString)
            val plan = s.get("plan")?.takeIf { !it.isJsonNull }?.asString ?: "-"
            val pRef = s.get("paymentReference")?.takeIf { !it.isJsonNull }?.asString
            val ref = s.get("transactionRef")?.takeIf { !it.isJsonNull }?.asString ?: "-"
            val st = s.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "PENDING_VALIDATION"
            val hasProof = !s.get("proofImageData")?.takeIf { !it.isJsonNull }?.asString.isNullOrBlank()
            "[$st] $name ($phone)\n$method • $plan • Réf: ${pRef ?: ref}${if (hasProof) " • 📎" else ""}"
        }.toTypedArray()

        AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("💳 Paiements (${subs.size}) — Appuyer pour gérer")
            .setItems(labels) { _, index ->
                val item = subs[index]
                val subId = item.get("id")?.takeIf { !it.isJsonNull }?.asString ?: return@setItems
                val name = item.get("name")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                val phone = item.get("phone")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                val method = formatPaymentMethodLabel(item.get("paymentMethod")?.takeIf { !it.isJsonNull }?.asString)
                val ref = item.get("transactionRef")?.takeIf { !it.isJsonNull }?.asString ?: "-"
                val pRef = item.get("paymentReference")?.takeIf { !it.isJsonNull }?.asString
                val proofNote = item.get("proofNote")?.takeIf { !it.isJsonNull }?.asString
                val proofImg = item.get("proofImageData")?.takeIf { !it.isJsonNull }?.asString
                val st = item.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "PENDING_VALIDATION"
                val code = item.get("issuedVipCode")?.takeIf { !it.isJsonNull }?.asString
                val detail = buildString {
                    appendLine("Client : $name ($phone)")
                    appendLine("Moyen : $method")
                    if (!pRef.isNullOrBlank()) appendLine("Réf paiement : $pRef")
                    appendLine("Réf SMS : $ref")
                    appendLine("Statut actuel : $st")
                    if (!proofNote.isNullOrBlank()) appendLine("Preuve : $proofNote")
                    if (!code.isNullOrBlank()) appendLine("Code VIP généré : $code")
                }

                val viewContainer = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(36, 20, 36, 8)
                }
                val tvDetail = TextView(ctx).apply {
                    text = detail
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(ctx, R.color.text_white))
                }
                viewContainer.addView(tvDetail)
                val bmp = decodeProofBitmapSafely(proofImg)
                if (bmp != null) {
                    val iv = ImageView(ctx).apply {
                        setImageBitmap(bmp)
                        adjustViewBounds = true
                        maxHeight = 700
                        setPadding(0, 16, 0, 8)
                    }
                    viewContainer.addView(iv)
                }

                AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
                    .setTitle("Gérer Paiement")
                    .setView(ScrollView(ctx).apply { addView(viewContainer) })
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
        pendingProofDataUrl = null
        pendingProofFileName = null
        proofPickerCallback = null

        var activeReceivingPhone = Constants.OFFICIAL_PAYMENT_PHONE_DISPLAY
        var currentPaymentRef = generatePaymentReference("ORANGE_MONEY")

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 24, 44, 16)
        }
        val tvTitleNotice = TextView(ctx).apply {
            text = "Votre paiement sera vérifié manuellement par l'administrateur."
            textSize = 11f
            setTextColor(ContextCompat.getColor(ctx, R.color.status_pending))
            setPadding(0, 0, 0, 12)
        }
        val rgPlan = RadioGroup(ctx).apply {
            addView(RadioButton(ctx).apply { id = 1; text = "Pass 7 Jours (5 000 FCFA)"; setTextColor(ContextCompat.getColor(ctx, R.color.text_white)) })
            addView(RadioButton(ctx).apply { id = 2; text = "Pass 30 Jours (15 000 FCFA)"; isChecked = true; setTextColor(ContextCompat.getColor(ctx, R.color.text_white)) })
            addView(RadioButton(ctx).apply { id = 3; text = "Pass 90 Jours (35 000 FCFA)"; setTextColor(ContextCompat.getColor(ctx, R.color.text_white)) })
        }
        val rgMethod = RadioGroup(ctx).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(RadioButton(ctx).apply { id = 10; text = "Orange Money"; isChecked = true; setTextColor(ContextCompat.getColor(ctx, R.color.gold_bright)) })
            addView(RadioButton(ctx).apply { id = 11; text = "Wave"; setTextColor(ContextCompat.getColor(ctx, R.color.gold_light)) })
        }
        val tvTransferInfo = TextView(ctx).apply {
            textSize = 12f
            setPadding(0, 10, 0, 8)
            setTextColor(ContextCompat.getColor(ctx, R.color.gold_bright))
        }
        val btnCopyDialogNumber = AppCompatButton(ctx).apply {
            text = "COPIER LE NUMÉRO"
            setBackgroundResource(R.drawable.bg_vip_badge)
            setTextColor(ContextCompat.getColor(ctx, R.color.gold_bright))
            textSize = 11f
            setOnClickListener {
                val label = if (rgMethod.checkedRadioButtonId == 11) "Wave" else "Orange Money"
                copyReceivingPhone(label, activeReceivingPhone)
            }
        }
        val tvPaymentRef = TextView(ctx).apply {
            textSize = 11f
            setPadding(0, 10, 0, 4)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_white))
        }
        val etName = EditText(ctx).apply {
            hint = "Nom du payeur *"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_white))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
        }
        val etPhone = EditText(ctx).apply {
            hint = "Téléphone (+226...) *"
            inputType = InputType.TYPE_CLASS_PHONE
            setTextColor(ContextCompat.getColor(ctx, R.color.text_white))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
        }
        val etRef = EditText(ctx).apply {
            hint = "Référence de transaction SMS *"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_white))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
        }
        val etProofNote = EditText(ctx).apply {
            hint = "Détail de preuve / heure d'envoi (optionnel)"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_white))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
        }
        val tvProofStatus = TextView(ctx).apply {
            text = "Capture d'écran (PNG/JPEG/WEBP, optionnelle)"
            textSize = 11f
            setPadding(0, 6, 0, 10)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
        }
        activeProofStatusLabel = tvProofStatus

        val btnAttachProof = AppCompatButton(ctx).apply {
            text = "📎 Joindre une capture d'écran"
            setBackgroundResource(R.drawable.bg_vip_badge)
            setTextColor(ContextCompat.getColor(ctx, R.color.gold_bright))
            textSize = 11f
            setOnClickListener {
                proofPickerCallback = null
                proofImagePicker.launch("image/*")
            }
        }

        fun updateTransferInfo() {
            val amountStr = when (rgPlan.checkedRadioButtonId) {
                1 -> "5 000 FCFA"
                3 -> "35 000 FCFA"
                else -> "15 000 FCFA"
            }
            val method = if (rgMethod.checkedRadioButtonId == 11) "WAVE" else "ORANGE_MONEY"
            val opName = formatPaymentMethodLabel(method)
            tvTransferInfo.text = "Transfert $opName vers : $activeReceivingPhone (DRABO ARON)\nMontant exact : $amountStr"
            tvPaymentRef.text = "Référence de paiement : $currentPaymentRef"
        }

        updateTransferInfo()
        rgPlan.setOnCheckedChangeListener { _, _ -> updateTransferInfo() }
        rgMethod.setOnCheckedChangeListener { _, _ ->
            val method = if (rgMethod.checkedRadioButtonId == 11) "WAVE" else "ORANGE_MONEY"
            currentPaymentRef = generatePaymentReference(method)
            updateTransferInfo()
        }

        // Synchronisation réelle avec GET /api/vip/payment-methods (sans inventer de numéro)
        viewLifecycleOwner.lifecycleScope.launch {
            val remote = repository.fetchPaymentMethods()
            if (!isAdded) return@launch
            if (remote.ok && remote.receivingPhone.isNotBlank()) {
                activeReceivingPhone = remote.receivingPhone
                updateTransferInfo()
            }
        }

        container.addView(tvTitleNotice)
        container.addView(rgPlan)
        container.addView(rgMethod)
        container.addView(tvTransferInfo)
        container.addView(btnCopyDialogNumber)
        container.addView(tvPaymentRef)
        container.addView(etName)
        container.addView(etPhone)
        container.addView(etRef)
        container.addView(etProofNote)
        container.addView(btnAttachProof)
        container.addView(tvProofStatus)

        AlertDialog.Builder(ctx, R.style.Theme_Drabo73VipPronos_Dialog)
            .setTitle("Paiement VIP Orange Money / Wave")
            .setView(ScrollView(ctx).apply { addView(container) })
            .setPositiveButton("ENVOYER MA PREUVE") { _, _ ->
                val name = etName.text.toString().trim()
                val phone = etPhone.text.toString().trim()
                val ref = etRef.text.toString().trim()
                val note = etProofNote.text.toString().trim()
                val plan = when (rgPlan.checkedRadioButtonId) {
                    1 -> "7_DAYS"
                    3 -> "90_DAYS"
                    else -> "30_DAYS"
                }
                val method = if (rgMethod.checkedRadioButtonId == 11) "WAVE" else "ORANGE_MONEY"
                if (name.isEmpty() || phone.isEmpty() || ref.isEmpty()) {
                    Toast.makeText(ctx, "Nom, téléphone et référence de transaction sont obligatoires.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                if (
                    Constants.isReservedOwnerIdentity(name) ||
                    Constants.isReservedOwnerIdentity(phone) ||
                    Constants.isReservedOwnerIdentity(ref) ||
                    Constants.isReservedOwnerIdentity(note)
                ) {
                    Toast.makeText(ctx, "Identité Propriétaire DRABO ARON / ARON73 protégée : non autorisée pour un compte public.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val imgToSend = pendingProofDataUrl
                val fileToSend = pendingProofFileName
                viewLifecycleOwner.lifecycleScope.launch {
                    val result = repository.submitVipSubscriptionDetailed(
                        name = name,
                        phone = phone,
                        plan = plan,
                        paymentMethod = method,
                        transactionRef = ref,
                        paymentReference = currentPaymentRef,
                        proofNote = note.ifBlank { null },
                        proofFileName = fileToSend,
                        proofImageData = imgToSend
                    )
                    if (!isAdded) return@launch
                    if (result.ok) {
                        val finalRef = result.paymentReference ?: currentPaymentRef
                        val record = JsonObject().apply {
                            addProperty("id", result.subscriptionId ?: "")
                            addProperty("name", name)
                            addProperty("phone", phone)
                            addProperty("plan", plan)
                            addProperty("priceFCFA", result.priceFCFA)
                            addProperty("paymentMethod", result.paymentMethod ?: method)
                            addProperty("paymentReference", finalRef)
                            addProperty("transactionRef", ref)
                            addProperty("status", result.status)
                            addProperty("hasProof", result.hasProofImage || note.isNotBlank())
                            addProperty("createdAt", result.createdAt ?: "")
                        }
                        saveLocalPaymentHistoryEntry(record)

                        AlertDialog.Builder(requireContext(), R.style.Theme_Drabo73VipPronos_Dialog)
                            .setTitle("Demande reçue — ${result.status}")
                            .setMessage(
                                "Moyen : ${formatPaymentMethodLabel(result.paymentMethod ?: method)}\n" +
                                    "Montant : ${result.priceFCFA} FCFA\n" +
                                    "Référence : $finalRef\n" +
                                    "Statut : ${result.status}\n\n" +
                                    "Votre paiement sera vérifié manuellement par l'administrateur."
                            )
                            .setPositiveButton("OK", null)
                            .setNeutralButton("Copier réf.") { _, _ ->
                                copyText("DRABO73 Référence", finalRef, "Référence copiée : $finalRef")
                            }
                            .show()
                    } else {
                        Toast.makeText(requireContext(), result.message, Toast.LENGTH_LONG).show()
                    }
                    pendingProofDataUrl = null
                    pendingProofFileName = null
                    activeProofStatusLabel = null
                    if (_binding != null) refreshUi()
                }
            }
            .setNegativeButton("Annuler") { _, _ ->
                pendingProofDataUrl = null
                pendingProofFileName = null
                activeProofStatusLabel = null
            }
            .show()
    }

    private fun refreshUi() {
        val prefs = Drabo73Application.instance.preferencesManager
        val isVip = prefs.isVip
        if (prefs.isOwnerAdmin) {
            binding.tvVipSub.text = "ADMIN • VIP ILLIMITÉ • Portefeuille ${Constants.OFFICIAL_PAYMENT_PHONE_DISPLAY} • Accès gratuit à vie"
            binding.tvCurrentVipStatus.text = "DRABO ARON\nADMINISTRATEUR PROPRIÉTAIRE\nVIP À VIE ACTIVÉ 👑\n✓ Identifiant : ARON73 • Toutes analyses & Poisson 5M • 1N2 & 1X/X2/12 • 3 scores exacts • +1.5/+2.5 & BTTS • 1ère MT officielle • Coupons Sécurité/Duo/Trio • Historique complet • Toutes compétitions V4 • Zéro limite • Zéro pub • Zéro paiement"
            binding.tvCurrentVipStatus.setBackgroundResource(R.drawable.bg_gold_gradient)
            binding.tvCurrentVipStatus.setTextColor(resources.getColor(android.R.color.black, null))
            binding.btnOwnerAdminLogin.text = "👑 Espace Admin & Coupons Duo/Trio/Sécurité (ARON73)"
            binding.cardSubscriptionPlans.visibility = View.GONE
            binding.cardVipCodeActivation.visibility = View.GONE
        } else if (isVip) {
            binding.tvVipSub.text = "Abonnements officiels Orange Money & Wave"
            binding.tvCurrentVipStatus.text = "✓ Membre VIP Actif • « LA CONFIANCE RESTE »"
            binding.tvCurrentVipStatus.setBackgroundResource(R.drawable.bg_gold_gradient)
            binding.tvCurrentVipStatus.setTextColor(resources.getColor(android.R.color.black, null))
            binding.btnOwnerAdminLogin.text = "👑 CONNEXION PROPRIÉTAIRE ADMIN (ARON73)"
            binding.cardSubscriptionPlans.visibility = View.VISIBLE
            binding.cardVipCodeActivation.visibility = View.VISIBLE
            binding.btnSubmitVipCode.text = "Accès VIP Déjà Débloqué"
            binding.btnSubmitVipCode.isEnabled = false
        } else {
            binding.tvVipSub.text = "Abonnements officiels Orange Money & Wave"
            binding.tvCurrentVipStatus.text = getString(R.string.vip_status_inactive)
            binding.tvCurrentVipStatus.setBackgroundResource(R.drawable.bg_vip_badge)
            binding.tvCurrentVipStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.gold_bright))
            binding.btnOwnerAdminLogin.text = "👑 CONNEXION PROPRIÉTAIRE ADMIN"
            binding.cardSubscriptionPlans.visibility = View.VISIBLE
            binding.cardVipCodeActivation.visibility = View.VISIBLE
            binding.btnSubmitVipCode.text = "Valider le Code VIP"
            binding.btnSubmitVipCode.isEnabled = true
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        activeProofStatusLabel = null
        proofPickerCallback = null
        _binding = null
    }
}
