package com.example.libspacelibrary

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.WriteBatch
import java.util.Date
import java.util.Locale

class KategoriActivity : AppCompatActivity() {

    companion object {
        private val DEFAULT_CATEGORIES = listOf(
            "Fiksi & Sastra",
            "Fiksi & Sejarah",
            "Teknologi",
            "Sains",
            "Pengembangan Diri",
            "Bisnis & Ekonomi",
            "Biografi",
            "Umum"
        )
    }

    private data class KategoriItem(
        val id: String,
        val nama: String,
        val deskripsi: String,
        val aktif: Boolean,
        val createdAtMs: Long
    )

    private data class BookRef(
        val id: String,
        val judul: String,
        val kategori: String,
        val hasLegacyKategoriField: Boolean,
        val hasPhysical: Boolean,
        val hasEbook: Boolean,
        val isArchived: Boolean
    )

    private data class KategoriStats(
        val total: Int = 0,
        val fisik: Int = 0,
        val ebook: Int = 0,
        val archived: Int = 0
    )

    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }
    private val listeners = mutableListOf<ListenerRegistration>()

    private val semuaKategori = mutableListOf<KategoriItem>()
    private val tampilKategori = mutableListOf<KategoriItem>()
    private val semuaBuku = mutableListOf<BookRef>()
    private val statsByNormName = mutableMapOf<String, KategoriStats>()
    private val unregisteredNames = mutableListOf<String>()

    private lateinit var adapter: KategoriAdapter
    private lateinit var tvCountKategori: TextView
    private lateinit var etCari: EditText
    private lateinit var layoutFilterSegmented: LinearLayout
    private lateinit var cardMissingKategori: LinearLayout
    private lateinit var tvMissingKategoriInfo: TextView
    private lateinit var btnSyncMissing: MaterialButton
    private lateinit var rvKategori: RecyclerView
    private lateinit var emptyState: LinearLayout
    private lateinit var tvEmptyTitle: TextView
    private lateinit var tvEmptyDesc: TextView
    private lateinit var btnInitKategori: MaterialButton

    private lateinit var chipSemua: TextView
    private lateinit var chipAktif: TextView
    private lateinit var chipNonaktif: TextView

    private var kataKunci = ""
    private var filterMode = "semua"
    private var isFirstResume = true
    private var hasShownSyncError = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_kategori)

        AdminUi.setup(this, "Koleksi", "koleksi")
        AdminUi.setupKoleksiSubnav(this, "kategori")

        bindViews()
        setupSearch()
        setupChips()

        findViewById<MaterialButton>(R.id.btnTambahKategori).setOnClickListener {
            showFormSheet(existing = null)
        }

        btnSyncMissing.setOnClickListener {
            syncMissingCategories(unregisteredNames.toList(), useDefaultFallback = false)
        }

        btnInitKategori.setOnClickListener {
            syncMissingCategories(unregisteredNames.toList(), useDefaultFallback = true)
        }

        adapter = KategoriAdapter(tampilKategori)
        rvKategori.layoutManager = LinearLayoutManager(this)
        rvKategori.adapter = adapter

        recalculateAndFilter()
    }

    override fun onStart() {
        super.onStart()
        attachListeners()
    }

    override fun onResume() {
        super.onResume()
        if (isFirstResume) {
            isFirstResume = false
        } else {
            AdminUi.bindHeaderProfile(this)
        }
        if (listeners.isEmpty()) {
            attachListeners()
        }
    }

    override fun onStop() {
        clearListeners()
        super.onStop()
    }

    private fun bindViews() {
        tvCountKategori = findViewById(R.id.tvCountKategori)
        etCari = findViewById(R.id.etCariKategori)
        layoutFilterSegmented = findViewById(R.id.layoutFilterSegmented)
        cardMissingKategori = findViewById(R.id.cardMissingKategori)
        tvMissingKategoriInfo = findViewById(R.id.tvMissingKategoriInfo)
        btnSyncMissing = findViewById(R.id.btnSyncMissingKategori)
        rvKategori = findViewById(R.id.rvKategori)
        emptyState = findViewById(R.id.emptyStateKategori)
        tvEmptyTitle = findViewById(R.id.tvEmptyTitleKategori)
        tvEmptyDesc = findViewById(R.id.tvEmptyKategori)
        btnInitKategori = findViewById(R.id.btnInitKategori)

        chipSemua = findViewById(R.id.chipSemuaKategori)
        chipAktif = findViewById(R.id.chipAktifKategori)
        chipNonaktif = findViewById(R.id.chipNonaktifKategori)
    }

    private fun attachListeners() {
        clearListeners()

        listeners += firestore.collection("categories")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    tvCountKategori.text = "Gagal memuat kategori"
                    if (!hasShownSyncError) {
                        hasShownSyncError = true
                        AdminUi.toast(this, "Sinkron kategori gagal: ${error.localizedMessage ?: "Cek rules"}")
                    }
                    return@addSnapshotListener
                }
                hasShownSyncError = false

                semuaKategori.clear()
                semuaKategori.addAll(
                    snapshot?.documents.orEmpty()
                        .mapNotNull { mapDocToKategori(it) }
                        .sortedBy { it.nama.lowercase(Locale.ROOT) }
                )
                recalculateAndFilter()
            }

        listeners += firestore.collection("books")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed || error != null) return@addSnapshotListener
                semuaBuku.clear()
                semuaBuku.addAll(snapshot?.documents.orEmpty().map { mapDocToBookRef(it) })
                recalculateAndFilter()
            }
    }

    private fun clearListeners() {
        listeners.forEach { it.remove() }
        listeners.clear()
    }

    private fun mapDocToKategori(doc: DocumentSnapshot): KategoriItem? {
        val nama = (doc.getString("name") ?: doc.getString("nama"))?.trim().orEmpty()
        if (nama.isBlank()) return null

        val deskripsi = (doc.getString("description") ?: doc.getString("deskripsi"))
            ?.trim()
            .orEmpty()
            .ifBlank { "Belum ada deskripsi kategori." }

        val statusRaw = (doc.getString("status") ?: "").trim().uppercase(Locale.ROOT)
        val aktif = doc.getBoolean("isActive")
            ?: doc.getBoolean("aktif")
            ?: (statusRaw != "NONAKTIF" && statusRaw != "INACTIVE" && statusRaw != "ARCHIVED")

        return KategoriItem(
            id = doc.id,
            nama = nama,
            deskripsi = deskripsi,
            aktif = aktif,
            createdAtMs = extractTimestampMs(doc, "createdAt", "updatedAt")
        )
    }

    private fun mapDocToBookRef(doc: DocumentSnapshot): BookRef {
        val kategori = (doc.getString("category") ?: doc.getString("kategori") ?: "Umum").trim()
        val total = readInt(doc, "totalStock", "total", defaultValue = 0)
        val pdfUrl = (doc.getString("pdfUrl") ?: doc.getString("ebookUrl") ?: "").trim()
        val normFormat = (doc.getString("format") ?: doc.getString("tipe") ?: "")
            .trim()
            .uppercase(Locale.ROOT)

        val isHybrid = normFormat == "FISIK_EBOOK" ||
                normFormat == "HYBRID" ||
                (normFormat.contains("FISIK") && (normFormat.contains("BOOK") || normFormat.contains("PDF"))) ||
                (normFormat.isBlank() && pdfUrl.isNotBlank() && total > 0)
        val isEbookOnly = !isHybrid && (
                normFormat == "EBOOK" ||
                        normFormat == "E-BOOK" ||
                        normFormat == "PDF" ||
                        normFormat == "DIGITAL" ||
                        (normFormat.isBlank() && pdfUrl.isNotBlank() && total == 0)
                )
        val statusRaw = (doc.getString("status") ?: "").trim()
        val isArchived = statusRaw.equals("Diarsipkan", ignoreCase = true) ||
                statusRaw.equals("ARCHIVED", ignoreCase = true)

        return BookRef(
            id = doc.id,
            judul = (doc.getString("title") ?: doc.getString("judul") ?: "Tanpa Judul").trim(),
            kategori = kategori,
            hasLegacyKategoriField = doc.contains("kategori"),
            hasPhysical = !isEbookOnly,
            hasEbook = isHybrid || isEbookOnly,
            isArchived = isArchived
        )
    }

    private fun readInt(doc: DocumentSnapshot, vararg fields: String, defaultValue: Int): Int {
        for (field in fields) {
            val value = doc.get(field) ?: continue
            when (value) {
                is Long -> return value.toInt()
                is Int -> return value
                is Double -> return value.toInt()
                is String -> value.trim().toIntOrNull()?.let { return it }
            }
        }
        return defaultValue
    }

    private fun extractTimestampMs(doc: DocumentSnapshot, vararg fields: String): Long {
        for (field in fields) {
            val value = doc.get(field) ?: continue
            when (value) {
                is Timestamp -> return value.toDate().time
                is Date -> return value.time
                is Long -> return value
            }
        }
        return 0L
    }

    private fun setupSearch() {
        etCari.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                kataKunci = s?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                recalculateAndFilter()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun setupChips() {
        layoutFilterSegmented.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(ContextCompat.getColor(this@KategoriActivity, R.color.surface_container))
            setStroke(dp(1), ContextCompat.getColor(this@KategoriActivity, R.color.border_soft))
        }
        layoutFilterSegmented.setPadding(dp(4), dp(4), dp(4), dp(4))

        chipSemua.setOnClickListener {
            filterMode = "semua"
            updateFilterChips()
            recalculateAndFilter()
        }
        chipAktif.setOnClickListener {
            filterMode = "aktif"
            updateFilterChips()
            recalculateAndFilter()
        }
        chipNonaktif.setOnClickListener {
            filterMode = "nonaktif"
            updateFilterChips()
            recalculateAndFilter()
        }
        updateFilterChips()
    }

    private fun updateFilterChips() {
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)
        val segments = listOf(
            "semua" to chipSemua,
            "aktif" to chipAktif,
            "nonaktif" to chipNonaktif
        )
        segments.forEach { (mode, view) ->
            val isActive = mode == filterMode
            if (isActive) {
                view.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(9).toFloat()
                    setColor(ContextCompat.getColor(this@KategoriActivity, R.color.surface_container_lowest))
                    setStroke(dp(1), ContextCompat.getColor(this@KategoriActivity, R.color.border_soft))
                }
                view.setTextColor(ContextCompat.getColor(this, R.color.primary))
                if (boldFont != null) view.typeface = boldFont
            } else {
                view.background = null
                view.setTextColor(ContextCompat.getColor(this, R.color.on_surface_variant))
                if (regularFont != null) view.typeface = regularFont
            }
        }
    }

    private fun normName(raw: String): String = raw.trim().lowercase(Locale.ROOT)

    private fun recalculateAndFilter() {
        statsByNormName.clear()
        val registeredNorms = semuaKategori.map { normName(it.nama) }.toSet()
        val missingMap = linkedMapOf<String, String>()

        for (book in semuaBuku) {
            val key = normName(book.kategori)
            if (key.isEmpty()) continue
            val cur = statsByNormName[key] ?: KategoriStats()
            statsByNormName[key] = KategoriStats(
                total = cur.total + 1,
                fisik = cur.fisik + if (book.hasPhysical) 1 else 0,
                ebook = cur.ebook + if (book.hasEbook) 1 else 0,
                archived = cur.archived + if (book.isArchived) 1 else 0
            )
            if (key !in registeredNorms && key !in missingMap) {
                missingMap[key] = book.kategori
            }
        }

        unregisteredNames.clear()
        unregisteredNames.addAll(missingMap.values.sortedBy { it.lowercase(Locale.ROOT) })

        if (unregisteredNames.isNotEmpty() && semuaKategori.isNotEmpty()) {
            val preview = unregisteredNames.take(2).joinToString(", ")
            val extra = if (unregisteredNames.size > 2) ", +${unregisteredNames.size - 2} lainnya" else ""
            cardMissingKategori.visibility = View.VISIBLE
            tvMissingKategoriInfo.text =
                "Ada ${unregisteredNames.size} kategori pada buku ($preview$extra) yang belum terdaftar."
        } else {
            cardMissingKategori.visibility = View.GONE
        }

        tampilKategori.clear()
        tampilKategori.addAll(
            semuaKategori.filter { item ->
                val matchSearch = kataKunci.isEmpty() ||
                        item.nama.lowercase(Locale.ROOT).contains(kataKunci) ||
                        item.deskripsi.lowercase(Locale.ROOT).contains(kataKunci)
                val matchFilter = when (filterMode) {
                    "aktif" -> item.aktif
                    "nonaktif" -> !item.aktif
                    else -> true
                }
                matchSearch && matchFilter
            }
        )

        adapter.notifyDataSetChanged()

        val activeCount = semuaKategori.count { it.aktif }
        val inactiveCount = semuaKategori.size - activeCount
        chipSemua.text = "Semua (${semuaKategori.size})"
        chipAktif.text = "Aktif ($activeCount)"
        chipNonaktif.text = "Nonaktif ($inactiveCount)"

        tvCountKategori.text = if (filterMode != "semua" || kataKunci.isNotEmpty()) {
            "${tampilKategori.size} dari ${semuaKategori.size} kategori • Terfilter"
        } else {
            "${semuaKategori.size} kategori ($activeCount aktif) • ${semuaBuku.size} judul"
        }

        if (tampilKategori.isEmpty()) {
            rvKategori.visibility = View.GONE
            emptyState.visibility = View.VISIBLE
            if (semuaKategori.isEmpty()) {
                tvEmptyTitle.text = "Belum Ada Kategori"
                if (unregisteredNames.isNotEmpty()) {
                    tvEmptyDesc.text =
                        "Ditemukan ${unregisteredNames.size} kategori pada data buku. Tekan tombol di bawah untuk langsung mendaftarkannya."
                    btnInitKategori.text = "Impor dari Katalog (${unregisteredNames.size})"
                } else {
                    tvEmptyDesc.text =
                        "Tekan tombol Tambah di atas untuk membuat kategori baru, atau muat daftar bawaan."
                    btnInitKategori.text = "Muat Kategori Default"
                }
                btnInitKategori.visibility = View.VISIBLE
            } else {
                tvEmptyTitle.text = "Kategori Tidak Ditemukan"
                tvEmptyDesc.text = "Coba ubah kata kunci pencarian atau pilih filter Semua."
                btnInitKategori.visibility = View.GONE
            }
        } else {
            rvKategori.visibility = View.VISIBLE
            emptyState.visibility = View.GONE
        }
    }

    // ==================== SINKRON / INIT KATEGORI ====================

    private fun syncMissingCategories(fromBooks: List<String>, useDefaultFallback: Boolean) {
        val existingNorms = semuaKategori.map { normName(it.nama) }.toSet()
        val sourceNames = when {
            fromBooks.isNotEmpty() -> fromBooks
            useDefaultFallback -> DEFAULT_CATEGORIES
            else -> emptyList()
        }

        val toCreate = sourceNames
            .map { it.trim() }
            .filter { it.isNotBlank() && normName(it) !in existingNorms }
            .distinctBy { normName(it) }

        if (toCreate.isEmpty()) {
            AdminUi.toast(this, "Semua kategori sudah terdaftar")
            return
        }

        val desc = if (fromBooks.isNotEmpty()) {
            "Diimpor dari data katalog buku."
        } else {
            "Kategori bawaan koleksi perpustakaan."
        }

        btnSyncMissing.isEnabled = false
        btnInitKategori.isEnabled = false

        val ops = mutableListOf<(WriteBatch) -> Unit>()
        toCreate.forEach { name ->
            ops.add { batch ->
                val ref = firestore.collection("categories").document()
                val payload = hashMapOf<String, Any>(
                    "name" to name,
                    "description" to desc,
                    "isActive" to true,
                    "iconKey" to buildMonogram(name),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                batch.set(ref, payload)
            }
        }

        commitOpsChunked(
            ops = ops,
            onSuccess = {
                if (isFinishing || isDestroyed) return@commitOpsChunked
                btnSyncMissing.isEnabled = true
                btnInitKategori.isEnabled = true
                AdminUi.toast(this, "${toCreate.size} kategori berhasil ditambahkan")
            },
            onError = { err ->
                if (isFinishing || isDestroyed) return@commitOpsChunked
                btnSyncMissing.isEnabled = true
                btnInitKategori.isEnabled = true
                AdminUi.toast(this, "Gagal sinkron kategori: ${err.localizedMessage ?: "Cek Firestore rules"}")
            }
        )
    }

    // ==================== ADAPTER ====================

    private inner class KategoriAdapter(private val items: MutableList<KategoriItem>) :
        RecyclerView.Adapter<KategoriAdapter.KategoriViewHolder>() {

        inner class KategoriViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val iconCard: MaterialCardView = view.findViewById(R.id.cardIconKategori)
            val iconText: TextView = view.findViewById(R.id.tvIconKategori)
            val nama: TextView = view.findViewById(R.id.tvNamaKategori)
            val status: TextView = view.findViewById(R.id.tvStatusKategori)
            val deskripsi: TextView = view.findViewById(R.id.tvDeskripsiKategori)
            val jenis: TextView = view.findViewById(R.id.tvJenisKategori)
            val total: TextView = view.findViewById(R.id.tvJumlahBukuKategori)
            val fisik: TextView = view.findViewById(R.id.tvJumlahFisikKategori)
            val ebook: TextView = view.findViewById(R.id.tvJumlahEbookKategori)
            val edit: MaterialButton = view.findViewById(R.id.btnEditKategori)
            val kelola: MaterialButton = view.findViewById(R.id.btnKelolaKategori)
            val toggle: MaterialButton = view.findViewById(R.id.btnToggleKategori)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): KategoriViewHolder {
            val view = layoutInflater.inflate(R.layout.item_kategori, parent, false)
            return KategoriViewHolder(view)
        }

        override fun onBindViewHolder(holder: KategoriViewHolder, position: Int) {
            val kategori = items[position]
            val stats = statsByNormName[normName(kategori.nama)] ?: KategoriStats()

            holder.iconText.text = buildMonogram(kategori.nama)
            holder.nama.text = kategori.nama
            holder.deskripsi.text = kategori.deskripsi

            holder.total.text = stats.total.toString()
            holder.fisik.text = stats.fisik.toString()
            holder.ebook.text = stats.ebook.toString()

            val formatParts = mutableListOf<String>()
            if (stats.fisik > 0) formatParts.add("${stats.fisik} Fisik")
            if (stats.ebook > 0) formatParts.add("${stats.ebook} E-book")
            val rincianFormat = formatParts.joinToString(" • ")

            holder.jenis.text = when {
                stats.total == 0 -> "Belum ada buku • Siap dihapus jika tidak dipakai"
                stats.archived > 0 && rincianFormat.isNotEmpty() -> "$rincianFormat • ${stats.archived} diarsipkan"
                rincianFormat.isNotEmpty() -> rincianFormat
                else -> "${stats.total} judul terkait"
            }

            if (kategori.aktif) {
                holder.iconCard.setCardBackgroundColor(
                    ContextCompat.getColor(this@KategoriActivity, R.color.secondary_container)
                )
                holder.iconText.setTextColor(
                    ContextCompat.getColor(this@KategoriActivity, R.color.primary)
                )
                holder.status.text = "Aktif"
                holder.status.setBackgroundResource(R.drawable.bg_pill_lime)
                holder.status.setTextColor(
                    ContextCompat.getColor(this@KategoriActivity, R.color.on_tertiary_fixed_variant)
                )
                holder.toggle.text = "Nonaktifkan"
                holder.toggle.backgroundTintList =
                    ContextCompat.getColorStateList(this@KategoriActivity, R.color.error_container)
                holder.toggle.setTextColor(
                    ContextCompat.getColor(this@KategoriActivity, R.color.error)
                )
            } else {
                holder.iconCard.setCardBackgroundColor(
                    ContextCompat.getColor(this@KategoriActivity, R.color.surface_container)
                )
                holder.iconText.setTextColor(
                    ContextCompat.getColor(this@KategoriActivity, R.color.muted)
                )
                holder.status.text = "Nonaktif"
                holder.status.setBackgroundResource(R.drawable.bg_pill_neutral)
                holder.status.setTextColor(
                    ContextCompat.getColor(this@KategoriActivity, R.color.on_surface_variant)
                )
                holder.toggle.text = "Aktifkan"
                holder.toggle.backgroundTintList =
                    ContextCompat.getColorStateList(this@KategoriActivity, R.color.secondary_container)
                holder.toggle.setTextColor(
                    ContextCompat.getColor(this@KategoriActivity, R.color.primary)
                )
            }

            holder.edit.setOnClickListener { showFormSheet(existing = kategori) }
            holder.kelola.setOnClickListener { showManageSheet(kategori) }
            holder.toggle.setOnClickListener { showToggleStatusSheet(kategori) }
        }

        override fun getItemCount(): Int = items.size
    }

    // ==================== 1. TAMBAH / EDIT KATEGORI SHEET ====================

    private fun showFormSheet(existing: KategoriItem?) {
        val isEdit = existing != null
        val relatedBooksCount = existing?.let { statsByNormName[normName(it.nama)]?.total ?: 0 } ?: 0

        lateinit var dialog: BottomSheetDialog
        val (d, root) = createBottomSheetBase(
            title = if (isEdit) "Edit Kategori" else "Tambah Kategori Baru",
            subtitle = if (isEdit) existing!!.nama else "Tambahkan klasifikasi buku baru ke katalog",
            showHeaderClose = false
        ) { dialog.dismiss() }
        dialog = d

        root.addView(buildLabel("Nama Kategori", topMarginDp = 2))
        val etNama = buildRoundedEditText(
            hint = "Contoh: Fiksi & Sastra",
            initialValue = existing?.nama.orEmpty(),
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        root.addView(etNama)

        root.addView(buildLabel("Deskripsi Cakupan"))
        val etDeskripsi = buildMultilineEditText(
            hint = "Contoh: Novel klasik, cerpen, antologi puisi, dan sastra kontemporer",
            initialValue = existing?.deskripsi
                ?.takeIf { it != "Belum ada deskripsi kategori." }
                .orEmpty()
        )
        root.addView(etDeskripsi)

        if (isEdit && relatedBooksCount > 0) {
            root.addView(
                poppinsText(
                    "Jika nama kategori diubah, $relatedBooksCount judul buku terkait ikut diperbarui otomatis.",
                    10.5f,
                    bold = false,
                    colorRes = R.color.on_secondary_fixed
                ).apply {
                    setBackgroundResource(R.drawable.bg_pill_secondary)
                    setPadding(dp(12), dp(9), dp(12), dp(9))
                    setLineSpacing(dp(2).toFloat(), 1f)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(12)
                    }
                }
            )
        }

        val footerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
            }
        }
        val btnCancel = buildActionButton(
            text = "Batal",
            bgColorRes = R.color.error_container,
            textColorRes = R.color.error
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        val btnSave = buildActionButton(
            text = if (isEdit) "Simpan Perubahan" else "Simpan Kategori",
            bgColorRes = R.color.primary,
            textColorRes = R.color.white
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.4f).apply {
                marginStart = dp(10)
            }
        }
        footerRow.addView(btnCancel)
        footerRow.addView(btnSave)
        root.addView(footerRow)

        btnSave.setOnClickListener {
            val newName = etNama.text.toString().trim()
            val newDesc = etDeskripsi.text.toString().trim().ifBlank { "Belum ada deskripsi kategori." }

            if (newName.isEmpty()) {
                etNama.error = "Nama kategori wajib diisi"
                etNama.requestFocus()
                return@setOnClickListener
            }

            val duplicate = semuaKategori.any {
                normName(it.nama) == normName(newName) && (!isEdit || it.id != existing!!.id)
            }
            if (duplicate) {
                etNama.error = "Kategori \"$newName\" sudah ada"
                etNama.requestFocus()
                return@setOnClickListener
            }

            btnSave.isEnabled = false
            btnCancel.isEnabled = false
            btnSave.text = "Menyimpan..."

            if (!isEdit) {
                val payload = hashMapOf<String, Any>(
                    "name" to newName,
                    "description" to newDesc,
                    "isActive" to true,
                    "iconKey" to buildMonogram(newName),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                firestore.collection("categories")
                    .add(payload)
                    .addOnSuccessListener(this) {
                        dialog.dismiss()
                        AdminUi.toast(this, "Kategori \"$newName\" ditambahkan")
                    }
                    .addOnFailureListener(this) { err ->
                        btnSave.isEnabled = true
                        btnCancel.isEnabled = true
                        btnSave.text = "Simpan Kategori"
                        AdminUi.toast(this, "Gagal menyimpan: ${err.localizedMessage ?: "Cek Firestore rules"}")
                    }
            } else {
                val oldName = existing!!.nama
                val renamed = oldName != newName
                val ops = mutableListOf<(WriteBatch) -> Unit>()

                ops.add { batch ->
                    val payload = hashMapOf<String, Any>(
                        "name" to newName,
                        "description" to newDesc,
                        "iconKey" to buildMonogram(newName),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    batch.update(
                        firestore.collection("categories").document(existing.id),
                        payload
                    )
                }

                val affectedBooks = if (renamed) {
                    semuaBuku.filter { normName(it.kategori) == normName(oldName) }
                } else {
                    emptyList()
                }
                affectedBooks.forEach { book ->
                    ops.add { batch ->
                        val updates = hashMapOf<String, Any>(
                            "category" to newName,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        if (book.hasLegacyKategoriField) {
                            updates["kategori"] = newName
                        }
                        batch.update(firestore.collection("books").document(book.id), updates)
                    }
                }

                commitOpsChunked(
                    ops = ops,
                    onSuccess = {
                        if (isFinishing || isDestroyed) return@commitOpsChunked
                        dialog.dismiss()
                        val extra = if (affectedBooks.isNotEmpty()) {
                            " • ${affectedBooks.size} buku ikut diperbarui"
                        } else {
                            ""
                        }
                        AdminUi.toast(this, "Kategori diperbarui$extra")
                    },
                    onError = { err ->
                        if (isFinishing || isDestroyed) return@commitOpsChunked
                        btnSave.isEnabled = true
                        btnCancel.isEnabled = true
                        btnSave.text = "Simpan Perubahan"
                        AdminUi.toast(this, "Gagal menyimpan: ${err.localizedMessage}")
                    }
                )
            }
        }

        dialog.show()
    }

    // ==================== 2. KELOLA (DETAIL + REASSIGN + HAPUS) ====================

    private fun showManageSheet(kategori: KategoriItem) {
        val relatedBooks = semuaBuku.filter { normName(it.kategori) == normName(kategori.nama) }
        val stats = statsByNormName[normName(kategori.nama)] ?: KategoriStats()

        lateinit var dialog: BottomSheetDialog
        val (d, root) = createBottomSheetBase(
            title = "Kelola Kategori",
            subtitle = "${kategori.nama} • ${if (kategori.aktif) "Aktif" else "Nonaktif"}"
        ) { dialog.dismiss() }
        dialog = d

        val statRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card_surface_soft)
            setPadding(0, dp(12), 0, dp(12))
        }
        statRow.addView(buildStatCol("Total", stats.total.toString(), R.color.on_surface))
        statRow.addView(buildVerticalDivider())
        statRow.addView(buildStatCol("Fisik", stats.fisik.toString(), R.color.primary))
        statRow.addView(buildVerticalDivider())
        statRow.addView(buildStatCol("E-book", stats.ebook.toString(), R.color.on_surface_variant))
        root.addView(statRow)

        root.addView(buildLabel("Deskripsi", topMarginDp = 12))
        root.addView(
            poppinsText(kategori.deskripsi, 12f, bold = false, colorRes = R.color.muted).apply {
                setLineSpacing(dp(2).toFloat(), 1f)
            }
        )

        if (relatedBooks.isNotEmpty()) {
            root.addView(buildLabel("Buku Terkait (${relatedBooks.size})", topMarginDp = 12))
            val previewList = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card_surface_soft)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            relatedBooks.take(5).forEachIndexed { idx, book ->
                val formatLabel = when {
                    book.hasPhysical && book.hasEbook -> "Fisik & E-book"
                    book.hasEbook -> "E-book"
                    else -> "Fisik"
                }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    if (idx > 0) setPadding(0, dp(6), 0, 0)
                }
                row.addView(
                    poppinsText(book.judul, 11.5f, bold = true, colorRes = R.color.on_surface).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginEnd = dp(8)
                        }
                    }
                )
                row.addView(poppinsText(formatLabel, 10f, bold = false, colorRes = R.color.muted))
                previewList.addView(row)
            }
            if (relatedBooks.size > 5) {
                previewList.addView(
                    poppinsText(
                        "+ ${relatedBooks.size - 5} judul lainnya",
                        10.5f,
                        bold = false,
                        colorRes = R.color.primary
                    ).apply {
                        setPadding(0, dp(7), 0, 0)
                    }
                )
            }
            root.addView(previewList)
        }

        val btnReassign = buildActionButton(
            text = if (relatedBooks.isNotEmpty()) {
                "Pindahkan ${relatedBooks.size} Buku ke Kategori Lain"
            } else {
                "Tidak Ada Buku untuk Dipindahkan"
            },
            bgColorRes = if (relatedBooks.isNotEmpty()) R.color.secondary_container else R.color.surface_container_low,
            textColorRes = if (relatedBooks.isNotEmpty()) R.color.primary else R.color.muted,
            strokeColorRes = if (relatedBooks.isNotEmpty()) null else R.color.border_soft
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply {
                topMargin = dp(16)
            }
            setOnClickListener {
                if (relatedBooks.isEmpty()) {
                    AdminUi.toast(this@KategoriActivity, "Belum ada buku pada kategori ini")
                    return@setOnClickListener
                }
                val targets = semuaKategori.filter { it.id != kategori.id }
                if (targets.isEmpty()) {
                    AdminUi.toast(this@KategoriActivity, "Buat kategori tujuan lain terlebih dahulu")
                    return@setOnClickListener
                }
                dialog.dismiss()
                showReassignSheet(kategori, relatedBooks, targets)
            }
        }
        root.addView(btnReassign)

        val canDelete = relatedBooks.isEmpty()
        val btnDelete = buildActionButton(
            text = if (canDelete) "Hapus Kategori" else "Hapus Kategori (Pindahkan Buku Dulu)",
            bgColorRes = if (canDelete) R.color.error_container else R.color.surface_container_low,
            textColorRes = if (canDelete) R.color.error else R.color.muted,
            strokeColorRes = if (canDelete) null else R.color.border_soft
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply {
                topMargin = dp(8)
            }
            setOnClickListener {
                if (!canDelete) {
                    AdminUi.toast(
                        this@KategoriActivity,
                        "Masih ada ${relatedBooks.size} buku. Pindahkan buku dulu sebelum menghapus."
                    )
                    return@setOnClickListener
                }
                dialog.dismiss()
                showDeleteConfirmSheet(kategori)
            }
        }
        root.addView(btnDelete)

        dialog.show()
    }

    // ==================== 3. PINDAHKAN BUKU (REASSIGN) SHEET ====================

    private fun showReassignSheet(
        source: KategoriItem,
        booksToMove: List<BookRef>,
        targets: List<KategoriItem>
    ) {
        lateinit var dialog: BottomSheetDialog
        val (d, root) = createBottomSheetBase(
            title = "Pindahkan Buku",
            subtitle = "Pindahkan ${booksToMove.size} judul dari \"${source.nama}\""
        ) { dialog.dismiss() }
        dialog = d

        root.addView(
            poppinsText(
                "Pilih kategori tujuan untuk seluruh buku dari \"${source.nama}\":",
                11.5f,
                bold = false,
                colorRes = R.color.muted
            ).apply {
                setPadding(0, 0, 0, dp(10))
            }
        )

        val listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        targets.forEachIndexed { idx, target ->
            val card = MaterialCardView(this).apply {
                radius = dp(12).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = ContextCompat.getColor(this@KategoriActivity, R.color.border_soft)
                setCardBackgroundColor(ContextCompat.getColor(this@KategoriActivity, R.color.surface_container_lowest))
                isClickable = true
                isFocusable = true
                val outValue = TypedValue()
                if (theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true) &&
                    outValue.resourceId != 0
                ) {
                    foreground = ContextCompat.getDrawable(this@KategoriActivity, outValue.resourceId)
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = dp(8)
                }
                setOnClickListener {
                    isEnabled = false
                    val ops = mutableListOf<(WriteBatch) -> Unit>()
                    booksToMove.forEach { book ->
                        ops.add { batch ->
                            val updates = hashMapOf<String, Any>(
                                "category" to target.nama,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                            if (book.hasLegacyKategoriField) {
                                updates["kategori"] = target.nama
                            }
                            batch.update(firestore.collection("books").document(book.id), updates)
                        }
                    }
                    commitOpsChunked(
                        ops = ops,
                        onSuccess = {
                            if (isFinishing || isDestroyed) return@commitOpsChunked
                            dialog.dismiss()
                            AdminUi.toast(
                                this@KategoriActivity,
                                "${booksToMove.size} buku dipindahkan ke \"${target.nama}\""
                            )
                        },
                        onError = { err ->
                            if (isFinishing || isDestroyed) return@commitOpsChunked
                            isEnabled = true
                            AdminUi.toast(
                                this@KategoriActivity,
                                "Gagal memindahkan buku: ${err.localizedMessage}"
                            )
                        }
                    )
                }
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            val targetStats = statsByNormName[normName(target.nama)] ?: KategoriStats()
            row.addView(
                poppinsText(target.nama, 12.5f, bold = true, colorRes = R.color.on_surface).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            row.addView(
                poppinsText("${targetStats.total} judul", 10.5f, bold = false, colorRes = R.color.muted)
            )
            card.addView(row)
            listBox.addView(card)
        }

        val maxHeight = (resources.displayMetrics.heightPixels * 0.45f).toInt()
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(listBox)
        }
        root.addView(scroll)
        scroll.post {
            if (scroll.height > maxHeight) {
                scroll.layoutParams = scroll.layoutParams.apply { height = maxHeight }
            }
        }

        dialog.show()
    }

    // ==================== 4. NONAKTIFKAN / AKTIFKAN SHEET ====================

    private fun showToggleStatusSheet(kategori: KategoriItem) {
        val activating = !kategori.aktif
        val relatedCount = statsByNormName[normName(kategori.nama)]?.total ?: 0

        lateinit var dialog: BottomSheetDialog
        val (d, root) = createBottomSheetBase(
            title = if (activating) "Aktifkan Kategori" else "Nonaktifkan Kategori",
            subtitle = kategori.nama
        ) { dialog.dismiss() }
        dialog = d

        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }

        val badgeCard = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
            radius = dp(27).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            setCardBackgroundColor(
                ContextCompat.getColor(
                    this@KategoriActivity,
                    if (activating) R.color.secondary_container else R.color.error_container
                )
            )
        }
        badgeCard.addView(ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
            setImageResource(R.drawable.ic_stat_book)
            ImageViewCompat.setImageTintList(
                this,
                ContextCompat.getColorStateList(
                    this@KategoriActivity,
                    if (activating) R.color.primary else R.color.error
                )
            )
        })
        centerCol.addView(badgeCard)

        centerCol.addView(
            poppinsText(
                if (activating) "Aktifkan kembali \"${kategori.nama}\"?"
                else "Nonaktifkan \"${kategori.nama}\"?",
                14f,
                bold = true,
                colorRes = R.color.on_surface
            ).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(6))
            }
        )

        centerCol.addView(
            poppinsText(
                if (activating) {
                    "Kategori akan kembali berstatus aktif pada katalog perpustakaan."
                } else {
                    if (relatedCount > 0) {
                        "Kategori ini memiliki $relatedCount judul buku. Buku tidak ikut terhapus dan status kategori bisa diaktifkan kembali kapan saja."
                    } else {
                        "Status kategori akan dipindahkan ke Nonaktif dan dapat diaktifkan kembali kapan saja."
                    }
                },
                12f,
                bold = false,
                colorRes = R.color.muted
            ).apply {
                gravity = Gravity.CENTER
                setLineSpacing(dp(3).toFloat(), 1f)
            }
        )
        root.addView(centerCol)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(18)
            }
        }
        val btnCancel = buildActionButton(
            text = "Batal",
            bgColorRes = if (activating) R.color.error_container else R.color.surface_container_low,
            textColorRes = if (activating) R.color.error else R.color.on_surface_variant,
            strokeColorRes = if (activating) null else R.color.border_soft
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        val btnConfirm = buildActionButton(
            text = if (activating) "Ya, Aktifkan" else "Ya, Nonaktifkan",
            bgColorRes = if (activating) R.color.primary else R.color.error,
            textColorRes = R.color.white
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.3f).apply {
                marginStart = dp(10)
            }
        }
        btnRow.addView(btnCancel)
        btnRow.addView(btnConfirm)
        root.addView(btnRow)

        btnConfirm.setOnClickListener {
            btnConfirm.isEnabled = false
            btnCancel.isEnabled = false
            btnConfirm.text = "Memproses..."

            val updates = hashMapOf<String, Any>(
                "isActive" to activating,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection("categories")
                .document(kategori.id)
                .update(updates)
                .addOnSuccessListener(this) {
                    dialog.dismiss()
                    AdminUi.toast(
                        this,
                        if (activating) "Kategori \"${kategori.nama}\" diaktifkan"
                        else "Kategori \"${kategori.nama}\" dinonaktifkan"
                    )
                }
                .addOnFailureListener(this) { err ->
                    btnConfirm.isEnabled = true
                    btnCancel.isEnabled = true
                    btnConfirm.text = if (activating) "Ya, Aktifkan" else "Ya, Nonaktifkan"
                    AdminUi.toast(this, "Gagal mengubah status: ${err.localizedMessage}")
                }
        }

        dialog.show()
    }

    // ==================== 5. KONFIRMASI HAPUS SHEET ====================

    private fun showDeleteConfirmSheet(kategori: KategoriItem) {
        lateinit var dialog: BottomSheetDialog
        val (d, root) = createBottomSheetBase(
            title = "Hapus Kategori",
            subtitle = kategori.nama
        ) { dialog.dismiss() }
        dialog = d

        root.addView(
            poppinsText(
                "Hapus kategori \"${kategori.nama}\" secara permanen? Tidak ada buku yang terkait dengan kategori ini.",
                12f,
                bold = false,
                colorRes = R.color.muted
            ).apply {
                setLineSpacing(dp(3).toFloat(), 1f)
            }
        )

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
            }
        }
        val btnCancel = buildActionButton(
            text = "Batal",
            bgColorRes = R.color.surface_container_low,
            textColorRes = R.color.on_surface_variant,
            strokeColorRes = R.color.border_soft
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        val btnDelete = buildActionButton(
            text = "Ya, Hapus",
            bgColorRes = R.color.error,
            textColorRes = R.color.white
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.25f).apply {
                marginStart = dp(10)
            }
        }
        btnRow.addView(btnCancel)
        btnRow.addView(btnDelete)
        root.addView(btnRow)

        btnDelete.setOnClickListener {
            btnDelete.isEnabled = false
            btnCancel.isEnabled = false
            btnDelete.text = "Menghapus..."

            firestore.collection("categories")
                .document(kategori.id)
                .delete()
                .addOnSuccessListener(this) {
                    dialog.dismiss()
                    AdminUi.toast(this, "Kategori \"${kategori.nama}\" dihapus")
                }
                .addOnFailureListener(this) { err ->
                    btnDelete.isEnabled = true
                    btnCancel.isEnabled = true
                    btnDelete.text = "Ya, Hapus"
                    AdminUi.toast(this, "Gagal menghapus: ${err.localizedMessage}")
                }
        }

        dialog.show()
    }

    // ==================== FIRESTORE BATCH HELPER ====================

    private fun commitOpsChunked(
        ops: List<(WriteBatch) -> Unit>,
        onSuccess: () -> Unit,
        onError: (Exception) -> Unit
    ) {
        if (ops.isEmpty()) {
            onSuccess()
            return
        }
        val chunks = ops.chunked(450)
        fun runChunk(index: Int) {
            if (index >= chunks.size) {
                onSuccess()
                return
            }
            val batch = firestore.batch()
            chunks[index].forEach { it(batch) }
            batch.commit()
                .addOnSuccessListener(this) { runChunk(index + 1) }
                .addOnFailureListener(this) { err -> onError(err) }
        }
        runChunk(0)
    }

    // ==================== UI HELPERS ====================

    private fun createBottomSheetBase(
        title: String,
        subtitle: String?,
        showHeaderClose: Boolean = true,
        onClose: () -> Unit
    ): Pair<BottomSheetDialog, LinearLayout> {
        val dialog = BottomSheetDialog(this)
        val radiusTop = dp(22).toFloat()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(ContextCompat.getColor(this@KategoriActivity, R.color.surface_container_lowest))
                cornerRadii = floatArrayOf(radiusTop, radiusTop, radiusTop, radiusTop, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(18), dp(12), dp(18), dp(18))
        }

        root.addView(View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(ContextCompat.getColor(this@KategoriActivity, R.color.border))
            }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
        })

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (showHeaderClose) marginEnd = dp(10)
            }
        }
        titleCol.addView(poppinsText(title, 16f, bold = true, colorRes = R.color.on_surface).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (!subtitle.isNullOrBlank()) {
            titleCol.addView(poppinsText(subtitle, 11.5f, bold = false, colorRes = R.color.muted).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            })
        }

        headerRow.addView(titleCol)
        if (showHeaderClose) {
            val btnClose = poppinsText("Tutup", 12f, bold = true, colorRes = R.color.primary).apply {
                setPadding(dp(10), dp(6), dp(4), dp(6))
                isClickable = true
                isFocusable = true
                setOnClickListener { onClose() }
            }
            headerRow.addView(btnClose)
        }
        root.addView(headerRow)

        root.addView(View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@KategoriActivity, R.color.border_soft))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(12)
            }
        })

        dialog.setOnShowListener {
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
            sheet?.setBackgroundColor(Color.TRANSPARENT)
            sheet?.let {
                val behavior = BottomSheetBehavior.from(it)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
            }
        }

        dialog.setContentView(root)
        return dialog to root
    }

    private fun poppinsText(
        text: String,
        sizeSp: Float,
        bold: Boolean,
        colorRes: Int
    ): TextView {
        val font = ResourcesCompat.getFont(
            this,
            if (bold) R.font.poppins_bold else R.font.poppins_regular
        )
        return TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(ContextCompat.getColor(this@KategoriActivity, colorRes))
            includeFontPadding = false
            if (font != null) typeface = font
        }
    }

    private fun buildLabel(text: String, topMarginDp: Int = 10): TextView {
        return poppinsText(text, 12f, bold = true, colorRes = R.color.on_surface).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(topMarginDp)
                bottomMargin = dp(5)
            }
        }
    }

    private fun buildRoundedEditText(
        hint: String,
        initialValue: String,
        inputType: Int
    ): EditText {
        val font = ResourcesCompat.getFont(this, R.font.poppins_regular)
        return EditText(this).apply {
            this.hint = hint
            this.inputType = inputType
            setText(initialValue)
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@KategoriActivity, R.color.on_surface))
            setHintTextColor(ContextCompat.getColor(this@KategoriActivity, R.color.outline))
            includeFontPadding = false
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(12), 0, dp(12), 0)
            maxLines = 1
            isSingleLine = true
            if (font != null) typeface = font
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46)
            )
        }
    }

    private fun buildMultilineEditText(hint: String, initialValue: String): EditText {
        val font = ResourcesCompat.getFont(this, R.font.poppins_regular)
        return EditText(this).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                    InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setText(initialValue)
            textSize = 12.5f
            gravity = Gravity.TOP or Gravity.START
            minLines = 3
            maxLines = 4
            setTextColor(ContextCompat.getColor(this@KategoriActivity, R.color.on_surface))
            setHintTextColor(ContextCompat.getColor(this@KategoriActivity, R.color.outline))
            includeFontPadding = false
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            if (font != null) typeface = font
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(88)
            )
        }
    }

    private fun buildActionButton(
        text: String,
        bgColorRes: Int,
        textColorRes: Int,
        strokeColorRes: Int? = null,
        heightDp: Int = 44
    ): MaterialButton {
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        return MaterialButton(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 12f
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(10), 0, dp(10), 0)
            includeFontPadding = false
            gravity = Gravity.CENTER
            cornerRadius = dp(12)
            backgroundTintList = ContextCompat.getColorStateList(this@KategoriActivity, bgColorRes)
            setTextColor(ContextCompat.getColor(this@KategoriActivity, textColorRes))
            if (strokeColorRes != null) {
                strokeWidth = dp(1)
                strokeColor = ColorStateList.valueOf(
                    ContextCompat.getColor(this@KategoriActivity, strokeColorRes)
                )
            } else {
                strokeWidth = 0
            }
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(heightDp)
            )
        }
    }

    private fun buildStatCol(label: String, value: String, valueColorRes: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(poppinsText(label, 10f, bold = false, colorRes = R.color.muted).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            })
            addView(poppinsText(value, 14.5f, bold = true, colorRes = valueColorRes).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(3)
                }
            })
        }
    }

    private fun buildVerticalDivider(): View {
        return View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@KategoriActivity, R.color.border))
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(30)).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
        }
    }

    private fun buildMonogram(raw: String): String {
        val parts = raw.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> "${parts[0].first()}${parts[1].first()}".uppercase(Locale.ROOT)
            parts.size == 1 -> parts[0].take(2).uppercase(Locale.ROOT)
            else -> "KT"
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}