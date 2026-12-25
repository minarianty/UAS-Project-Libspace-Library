package com.example.libspacelibrary

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class PengaturanActivity : AppCompatActivity() {

    private data class Tarif(
        val key: String,
        val nama: String,
        val kategori: String,
        var nilai: String,
        var aktif: Boolean,
        var updatedAtMillis: Long = 0L,
        var updatedBy: String = "Admin"
    )

    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }
    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }

    private var ratesListener: ListenerRegistration? = null
    private var auditListener: ListenerRegistration? = null
    private var currentActorLabel: String = "Admin"
    private var isAdminUser: Boolean = false
    private var hasUnsavedLocalEdit: Boolean = false

    private val defaultTarifList = listOf(
        Tarif("late_physical", "Keterlambatan Pengembalian Buku Fisik", "Keterlambatan", "Rp 2.000 / hari", true),
        Tarif("damage_light", "Kerusakan Ringan", "Kerusakan", "Rp 10.000 / buku", true),
        Tarif("damage_heavy", "Kerusakan Berat", "Kerusakan", "Rp 25.000 / buku", true),
        Tarif("lost_book", "Kehilangan Buku", "Kehilangan", "Ganti Buku + Adm Rp 15.000", true)
    )

    private val tarifList = defaultTarifList.map { it.copy() }.toMutableList()
    private val customRules = mutableListOf<Tarif>()
    private var previousSnapshotTarif = defaultTarifList.map { it.copy() }

    private val nilaiIds = intArrayOf(
        R.id.tvTarif1, R.id.tvTarif2, R.id.tvTarif3, R.id.tvTarif4
    )
    private val toggleIds = intArrayOf(
        R.id.btnToggleTarif1, R.id.btnToggleTarif2, R.id.btnToggleTarif3, R.id.btnToggleTarif4
    )
    private val editIds = intArrayOf(
        R.id.btnEditTarif1, R.id.btnEditTarif2, R.id.btnEditTarif3, R.id.btnEditTarif4
    )
    private val tanggalIds = intArrayOf(
        R.id.tvTanggalTarif1, R.id.tvTanggalTarif2, R.id.tvTanggalTarif3, R.id.tvTanggalTarif4
    )
    private val petugasIds = intArrayOf(
        R.id.tvPetugasTarif1, R.id.tvPetugasTarif2, R.id.tvPetugasTarif3, R.id.tvPetugasTarif4
    )

    private val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale.forLanguageTag("id-ID"))

    private lateinit var tvBadgeSumber: TextView
    private lateinit var tvBadgeTarif: TextView
    private lateinit var tvAuditLog: TextView
    private lateinit var tvAuditLog2: TextView
    private lateinit var tvAuditCount: TextView
    private lateinit var btnSimpan: Button
    private lateinit var btnTambahAturan: Button
    private lateinit var containerCustomRules: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pengaturan)

        AdminUi.setup(this, "Aturan", "pengaturan")

        tvBadgeSumber = findViewById(R.id.tvBadgeSumberPengaturan)
        tvBadgeTarif = findViewById(R.id.tvBadgeTarifSumber)
        tvAuditLog = findViewById(R.id.tvAuditLog)
        tvAuditLog2 = findViewById(R.id.tvAuditLog2)
        tvAuditCount = findViewById(R.id.tvAuditCount)
        btnSimpan = findViewById(R.id.btnSimpanPerubahan)
        btnTambahAturan = findViewById(R.id.btnTambahAturan)
        containerCustomRules = findViewById(R.id.containerCustomRules)

        btnTambahAturan.visibility = View.GONE
        btnTambahAturan.setOnClickListener { showAddRuleDialog() }

        render()
        loadActorAndRole()

        editIds.forEachIndexed { index, id ->
            findViewById<Button>(id).setOnClickListener { showEditDialog(index) }
        }
        toggleIds.forEachIndexed { index, id ->
            findViewById<View>(id).setOnClickListener {
                if (!isAdminUser) {
                    AdminUi.toast(this, "Hanya Admin yang dapat mengubah aturan")
                    return@setOnClickListener
                }
                tarifList[index].aktif = !tarifList[index].aktif
                hasUnsavedLocalEdit = true
                render()
                val statusLabel = if (tarifList[index].aktif) "diaktifkan" else "dinonaktifkan"
                AdminUi.toast(this, "Aturan ${tarifList[index].nama} $statusLabel (belum disimpan)")
            }
        }

        btnSimpan.setOnClickListener { showSaveConfirmation() }
    }

    override fun onStart() {
        super.onStart()
        attachRealtimeListeners()
    }

    override fun onStop() {
        ratesListener?.remove()
        ratesListener = null
        auditListener?.remove()
        auditListener = null
        super.onStop()
    }

    private fun loadActorAndRole() {
        val user = auth.currentUser ?: return
        currentActorLabel = user.email?.substringBefore("@") ?: user.uid.take(8)
        firestore.collection("users").document(user.uid).get()
            .addOnSuccessListener { doc ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val name = doc.getString("name")?.trim()
                if (!name.isNullOrEmpty()) {
                    currentActorLabel = name
                }
                val roleRaw = (doc.getString("role") ?: "").trim().uppercase(Locale.ROOT)
                isAdminUser = roleRaw in setOf("ADMIN", "ADMINISTRATOR", "SUPER_ADMIN", "SUPERADMIN")
                applyAdminPermissions()
            }
    }

    private fun applyAdminPermissions() {
        btnTambahAturan.visibility = if (isAdminUser) View.VISIBLE else View.GONE
        btnSimpan.isEnabled = isAdminUser
        editIds.forEach { id ->
            findViewById<Button>(id).isEnabled = isAdminUser
        }
    }

    private fun attachRealtimeListeners() {
        ratesListener?.remove()
        auditListener?.remove()

        val ratesDoc = firestore.collection("settings").document("fine_rates")
        ratesListener = ratesDoc.addSnapshotListener { snap, err ->
            if (isFinishing || isDestroyed) return@addSnapshotListener
            if (err != null) {
                tvBadgeSumber.text = "Gagal Sinkron"
                tvBadgeTarif.text = "Cek Rules"
                AdminUi.toast(this, "Sinkron aturan: ${err.localizedMessage ?: "Gagal"}")
                return@addSnapshotListener
            }

            tvBadgeSumber.text = "Firestore"
            tvBadgeTarif.text = "Realtime"

            if (snap != null && snap.exists()) {
                applySnapshotToState(snap)
            }
        }

        auditListener = ratesDoc.collection("audit_logs")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(5)
            .addSnapshotListener { snap, err ->
                if (isFinishing || isDestroyed || err != null) return@addSnapshotListener
                val docs = snap?.documents.orEmpty()
                tvAuditCount.text = "${docs.size} entri terbaru"

                if (docs.isEmpty()) {
                    tvAuditLog.text = "Belum ada riwayat perubahan aturan di Firestore"
                    tvAuditLog2.visibility = View.GONE
                    return@addSnapshotListener
                }

                tvAuditLog.text = formatAuditEntry(docs[0])
                if (docs.size > 1) {
                    tvAuditLog2.visibility = View.VISIBLE
                    tvAuditLog2.text = formatAuditEntry(docs[1])
                } else {
                    tvAuditLog2.visibility = View.GONE
                }
            }
    }

    private fun applySnapshotToState(snap: DocumentSnapshot) {
        val rawItems = snap.get("items") as? Map<*, *>
        val updatedAtGlobal = extractMillis(snap, "updatedAt")
        val updatedByGlobal = snap.getString("updatedByName")
            ?: snap.getString("updatedBy")
            ?: currentActorLabel

        val parsed = defaultTarifList.map { defaultItem ->
            val entry = rawItems?.get(defaultItem.key) as? Map<*, *>
            val nilai = (entry?.get("value") as? String)?.trim().takeUnless { it.isNullOrEmpty() }
                ?: defaultItem.nilai
            val aktif = (entry?.get("active") as? Boolean) ?: defaultItem.aktif
            val updatedAt = millisFromAny(entry?.get("updatedAt"), updatedAtGlobal)
            val updatedBy = (entry?.get("updatedBy") as? String)?.trim().takeUnless { it.isNullOrEmpty() }
                ?: updatedByGlobal

            Tarif(
                key = defaultItem.key,
                nama = (entry?.get("name") as? String)?.trim().takeUnless { it.isNullOrEmpty() }
                    ?: defaultItem.nama,
                kategori = (entry?.get("category") as? String)?.trim().takeUnless { it.isNullOrEmpty() }
                    ?: defaultItem.kategori,
                nilai = nilai,
                aktif = aktif,
                updatedAtMillis = updatedAt,
                updatedBy = updatedBy
            )
        }

        previousSnapshotTarif = parsed.map { it.copy() }
        if (!hasUnsavedLocalEdit) {
            tarifList.clear()
            tarifList.addAll(parsed.map { it.copy() })
        }

        val rawCustom = snap.get("customRules") as? List<*>
        customRules.clear()
        rawCustom.orEmpty().forEach { item ->
            val entry = item as? Map<*, *> ?: return@forEach
            val key = (entry["id"] as? String)?.trim().orEmpty()
            val nama = (entry["name"] as? String)?.trim().orEmpty()
            if (nama.isNotEmpty()) {
                val updatedAt = millisFromAny(entry["updatedAt"], updatedAtGlobal)
                customRules += Tarif(
                    key = key.ifEmpty { UUID.randomUUID().toString().take(8) },
                    nama = nama,
                    kategori = (entry["category"] as? String)?.trim().takeUnless { it.isNullOrEmpty() } ?: "Aturan Tambahan",
                    nilai = (entry["value"] as? String)?.trim().orEmpty(),
                    aktif = (entry["active"] as? Boolean) ?: true,
                    updatedAtMillis = updatedAt,
                    updatedBy = (entry["updatedBy"] as? String)?.trim().takeUnless { it.isNullOrEmpty() } ?: updatedByGlobal
                )
            }
        }
        render()
    }

    private fun millisFromAny(value: Any?, fallback: Long): Long {
        return when (value) {
            is Timestamp -> value.toDate().time
            is Date -> value.time
            is Long -> value
            else -> fallback
        }
    }

    private fun formatAuditEntry(doc: DocumentSnapshot): String {
        val title = doc.getString("summary") ?: doc.getString("targetName") ?: "Pembaruan Aturan"
        val detail = doc.getString("detail") ?: ""
        val actor = doc.getString("actorName") ?: "Admin"
        val millis = extractMillis(doc, "createdAt")
        val dateLabel = if (millis > 0L) dateFormat.format(Date(millis)) else "Baru saja"
        return if (detail.isNotBlank()) {
            "$title\n$detail  •  $actor  •  $dateLabel"
        } else {
            "$title  •  $actor  •  $dateLabel"
        }
    }

    private fun extractMillis(doc: DocumentSnapshot, field: String): Long {
        return millisFromAny(doc.get(field), 0L)
    }

    private fun render() {
        tarifList.forEachIndexed { index, tarif ->
            findViewById<TextView>(nilaiIds[index]).text = tarif.nilai
            findViewById<TextView>(toggleIds[index]).apply {
                text = if (tarif.aktif) "ON" else "OFF"
                setBackgroundResource(
                    if (tarif.aktif) R.drawable.bg_pill_primary else R.drawable.bg_pill_neutral
                )
                setTextColor(
                    ContextCompat.getColor(
                        this@PengaturanActivity,
                        if (tarif.aktif) R.color.white else R.color.on_surface_variant
                    )
                )
            }
            if (tarif.updatedAtMillis > 0L) {
                findViewById<TextView>(tanggalIds[index]).text =
                    "◷  ${dateFormat.format(Date(tarif.updatedAtMillis))}"
            }
            findViewById<TextView>(petugasIds[index]).text = "▣  ${tarif.updatedBy}"
        }
        renderCustomRules()
        btnSimpan.text = if (hasUnsavedLocalEdit) {
            "▣ Simpan Perubahan (Ada Draft)"
        } else {
            "▣ Simpan Perubahan"
        }
    }

    private fun renderCustomRules() {
        containerCustomRules.removeAllViews()
        if (customRules.isEmpty()) {
            containerCustomRules.visibility = View.GONE
            return
        }
        containerCustomRules.visibility = View.VISIBLE
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)

        customRules.forEach { rule ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }

            card.addView(TextView(this).apply {
                text = "${rule.kategori} • ${if (rule.aktif) "Aktif" else "Nonaktif"}"
                textSize = 11f
                typeface = regularFont
                setTextColor(ContextCompat.getColor(this@PengaturanActivity, R.color.muted))
            })
            card.addView(TextView(this).apply {
                text = rule.nama
                textSize = 13f
                typeface = boldFont
                setTextColor(ContextCompat.getColor(this@PengaturanActivity, R.color.on_surface))
            })
            card.addView(TextView(this).apply {
                text = rule.nilai
                textSize = 14f
                typeface = boldFont
                setTextColor(ContextCompat.getColor(this@PengaturanActivity, R.color.primary))
                setPadding(0, dp(4), 0, 0)
            })
            containerCustomRules.addView(card)
        }
    }

    private fun dialogCardBackground(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setColor(ContextCompat.getColor(this@PengaturanActivity, R.color.surface))
            setStroke(dp(1), ContextCompat.getColor(this@PengaturanActivity, R.color.outline_variant))
        }
    }

    private fun solidActionButton(
        label: String,
        bgColor: Int,
        textColor: Int = Color.WHITE,
        onClick: () -> Unit
    ): MaterialButton {
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        return MaterialButton(this).apply {
            text = label
            textSize = 12.5f
            typeface = boldFont
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(48)
            cornerRadius = dp(12)
            insetTop = 0
            insetBottom = 0
            setPadding(dp(10), 0, dp(10), 0)
            backgroundTintList = ColorStateList.valueOf(bgColor)
            setTextColor(textColor)
            setOnClickListener { onClick() }
        }
    }

    private fun createActionRow(
        cancelLabel: String,
        confirmLabel: String,
        confirmColor: Int,
        onCancel: () -> Unit,
        onConfirm: () -> Unit
    ): LinearLayout {
        val dangerBg = Color.parseColor("#FEE2E2")
        val dangerText = Color.parseColor("#B91C1C")

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }

            val cancelBtn = solidActionButton(
                label = cancelLabel,
                bgColor = dangerBg,
                textColor = dangerText,
                onClick = onCancel
            ).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    marginEnd = dp(6)
                }
            }

            val confirmBtn = solidActionButton(
                label = confirmLabel,
                bgColor = confirmColor,
                textColor = Color.WHITE,
                onClick = onConfirm
            ).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    marginStart = dp(6)
                }
            }

            addView(cancelBtn)
            addView(confirmBtn)
        }
    }

    private fun createOutlinedField(hintText: String, initialValue: String = ""): Pair<TextInputLayout, TextInputEditText> {
        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)
        val inputLayout = TextInputLayout(this).apply {
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            boxBackgroundColor = ContextCompat.getColor(this@PengaturanActivity, R.color.surface_container_lowest)
            setBoxCornerRadii(dp(12).toFloat(), dp(12).toFloat(), dp(12).toFloat(), dp(12).toFloat())
            boxStrokeColor = ContextCompat.getColor(this@PengaturanActivity, R.color.primary_container)
            hint = hintText
            hintTextColor = ColorStateList.valueOf(
                ContextCompat.getColor(this@PengaturanActivity, R.color.primary_container)
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val et = TextInputEditText(inputLayout.context).apply {
            setText(initialValue)
            textSize = 14f
            typeface = regularFont
            setTextColor(ContextCompat.getColor(this@PengaturanActivity, R.color.on_surface))
            maxLines = 2
        }
        inputLayout.addView(et)
        return inputLayout to et
    }

    private fun showEditDialog(index: Int) {
        if (!isAdminUser) {
            AdminUi.toast(this, "Hanya Admin yang dapat mengedit aturan")
            return
        }
        val tarif = tarifList[index]
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)
        val primaryColor = ContextCompat.getColor(this, R.color.primary_container)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        container.addView(TextView(this).apply {
            text = "Edit Aturan"
            textSize = 18f
            typeface = boldFont
            setTextColor(ContextCompat.getColor(this@PengaturanActivity, R.color.on_surface))
        })
        container.addView(TextView(this).apply {
            text = "${tarif.kategori} • ${tarif.nama}"
            textSize = 12f
            typeface = boldFont
            setTextColor(ContextCompat.getColor(this@PengaturanActivity, R.color.primary))
            setPadding(0, dp(6), 0, 0)
        })
        container.addView(TextView(this).apply {
            text = "Masukkan nominal atau keterangan aturan baru."
            textSize = 12f
            typeface = regularFont
            setTextColor(ContextCompat.getColor(this@PengaturanActivity, R.color.on_surface_variant))
            setPadding(0, dp(4), 0, dp(12))
        })

        val (inputLayout, et) = createOutlinedField("Aturan / Tarif", tarif.nilai)
        et.setSelection(et.text?.length ?: 0)
        container.addView(inputLayout)

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(container)
            .setBackground(dialogCardBackground())
            .create()

        container.addView(
            createActionRow(
                cancelLabel = "Batal",
                confirmLabel = "Terapkan",
                confirmColor = primaryColor,
                onCancel = { dialog.dismiss() },
                onConfirm = {
                    val baru = et.text?.toString()?.trim().orEmpty()
                    if (baru.isEmpty()) {
                        AdminUi.toast(this, "Aturan tidak boleh kosong")
                        return@createActionRow
                    }
                    tarif.nilai = baru
                    hasUnsavedLocalEdit = true
                    render()
                    dialog.dismiss()
                    AdminUi.toast(this, "Aturan diperbarui (tekan Simpan Perubahan)")
                }
            )
        )

        dialog.show()
    }

    private fun showAddRuleDialog() {
        if (!isAdminUser) {
            AdminUi.toast(this, "Hanya Admin yang dapat menambah aturan")
            return
        }
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val primaryColor = ContextCompat.getColor(this, R.color.primary_container)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        container.addView(TextView(this).apply {
            text = "Tambah Aturan Baru"
            textSize = 18f
            typeface = boldFont
            setTextColor(ContextCompat.getColor(this@PengaturanActivity, R.color.on_surface))
            setPadding(0, 0, 0, dp(12))
        })

        val (namaLayout, etNama) = createOutlinedField("Nama Aturan (mis. Keterlambatan E-book)")
        val (katLayout, etKategori) = createOutlinedField("Kategori", "Kebijakan")
        val (nilaiLayout, etNilai) = createOutlinedField("Tarif / Ketentuan (mis. Rp 5.000 / hari)")

        container.addView(namaLayout)
        container.addView(katLayout)
        container.addView(nilaiLayout)

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(container)
            .setBackground(dialogCardBackground())
            .create()

        container.addView(
            createActionRow(
                cancelLabel = "Batal",
                confirmLabel = "Simpan",
                confirmColor = primaryColor,
                onCancel = { dialog.dismiss() },
                onConfirm = {
                    val nama = etNama.text?.toString()?.trim().orEmpty()
                    val kat = etKategori.text?.toString()?.trim().orEmpty().ifEmpty { "Kebijakan" }
                    val nilai = etNilai.text?.toString()?.trim().orEmpty()
                    if (nama.isEmpty() || nilai.isEmpty()) {
                        AdminUi.toast(this, "Nama aturan dan ketentuan wajib diisi")
                        return@createActionRow
                    }
                    dialog.dismiss()
                    saveCustomRuleToFirestore(nama, kat, nilai)
                }
            )
        )

        dialog.show()
    }

    private fun saveCustomRuleToFirestore(nama: String, kategori: String, nilai: String) {
        val uid = auth.currentUser?.uid.orEmpty()
        val now = Timestamp.now()
        val ruleId = UUID.randomUUID().toString().take(8)

        val payloadItem = mapOf(
            "id" to ruleId,
            "name" to nama,
            "category" to kategori,
            "value" to nilai,
            "active" to true,
            "updatedAt" to now,
            "updatedBy" to currentActorLabel
        )

        val ratesDoc = firestore.collection("settings").document("fine_rates")
        ratesDoc.set(
            mapOf(
                "customRules" to FieldValue.arrayUnion(payloadItem),
                "updatedAt" to FieldValue.serverTimestamp(),
                "updatedBy" to uid,
                "updatedByName" to currentActorLabel
            ),
            SetOptions.merge()
        ).addOnSuccessListener {
            ratesDoc.collection("audit_logs").add(
                mapOf(
                    "summary" to "Tambah Aturan: $nama",
                    "detail" to "$kategori • $nilai",
                    "actorId" to uid,
                    "actorName" to currentActorLabel,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            AdminUi.toast(this, "Aturan baru tersimpan ke Firestore")
        }.addOnFailureListener { e ->
            AdminUi.toast(this, "Gagal menambah aturan: ${e.localizedMessage ?: "Cek rules"}")
        }
    }

    private fun showSaveConfirmation() {
        if (!isAdminUser) {
            AdminUi.toast(this, "Hanya Admin yang dapat menyimpan aturan")
            return
        }
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)
        val primaryColor = ContextCompat.getColor(this, R.color.primary_container)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        container.addView(TextView(this).apply {
            text = "Simpan Perubahan Aturan?"
            textSize = 18f
            typeface = boldFont
            setTextColor(ContextCompat.getColor(this@PengaturanActivity, R.color.on_surface))
        })
        container.addView(TextView(this).apply {
            text = "Konfigurasi aturan akan disimpan ke Cloud Firestore secara realtime " +
                    "dan dicatat ke Log Audit Perubahan Aturan."
            textSize = 13f
            typeface = regularFont
            setTextColor(ContextCompat.getColor(this@PengaturanActivity, R.color.on_surface_variant))
            setPadding(0, dp(8), 0, dp(4))
        })

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(container)
            .setBackground(dialogCardBackground())
            .create()

        container.addView(
            createActionRow(
                cancelLabel = "Batal",
                confirmLabel = "Ya, Simpan",
                confirmColor = primaryColor,
                onCancel = { dialog.dismiss() },
                onConfirm = {
                    dialog.dismiss()
                    saveToFirestore()
                }
            )
        )

        dialog.show()
    }

    private fun saveToFirestore() {
        btnSimpan.isEnabled = false
        val uid = auth.currentUser?.uid.orEmpty()
        val actor = currentActorLabel

        val itemsPayload = mutableMapOf<String, Any>()
        val changedSummaries = mutableListOf<String>()

        tarifList.forEachIndexed { idx, tarif ->
            val prev = previousSnapshotTarif.getOrNull(idx)
            val changed = prev == null || prev.nilai != tarif.nilai || prev.aktif != tarif.aktif
            if (changed) {
                val statusDiff = if (prev?.aktif != tarif.aktif) {
                    if (tarif.aktif) "Aktif" else "Nonaktif"
                } else {
                    tarif.nilai
                }
                changedSummaries += "${tarif.nama}: $statusDiff"
            }

            itemsPayload[tarif.key] = mapOf(
                "name" to tarif.nama,
                "category" to tarif.kategori,
                "value" to tarif.nilai,
                "active" to tarif.aktif,
                "updatedAt" to Timestamp.now(),
                "updatedBy" to actor
            )
        }

        val ratesDoc = firestore.collection("settings").document("fine_rates")
        val docPayload = mapOf(
            "items" to itemsPayload,
            "updatedAt" to FieldValue.serverTimestamp(),
            "updatedBy" to uid,
            "updatedByName" to actor
        )

        ratesDoc.set(docPayload, SetOptions.merge())
            .addOnSuccessListener {
                val summaryText = changedSummaries.firstOrNull() ?: "Sinkronisasi konfigurasi aturan"
                val detailText = if (changedSummaries.size > 1) {
                    "+${changedSummaries.size - 1} aturan lain diperbarui"
                } else {
                    tarifList.first().nilai
                }

                ratesDoc.collection("audit_logs").add(
                    mapOf(
                        "summary" to summaryText,
                        "detail" to detailText,
                        "actorId" to uid,
                        "actorName" to actor,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )

                hasUnsavedLocalEdit = false
                btnSimpan.isEnabled = isAdminUser
                render()
                AdminUi.toast(this, "Perubahan aturan tersimpan ke Firestore")
            }
            .addOnFailureListener { e ->
                btnSimpan.isEnabled = isAdminUser
                AdminUi.toast(this, "Gagal menyimpan aturan: ${e.localizedMessage ?: "Cek rules"}")
            }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}