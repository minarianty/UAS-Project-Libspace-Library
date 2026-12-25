package com.example.libspacelibrary

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

class BukuFisikActivity : AppCompatActivity() {

    private class MaxHeightNestedScrollView(
        context: Context,
        private val maxHeightPx: Int
    ) : NestedScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val mode = MeasureSpec.getMode(heightMeasureSpec)
            val size = MeasureSpec.getSize(heightMeasureSpec)
            val cappedSpec = if (mode == MeasureSpec.UNSPECIFIED || size > maxHeightPx) {
                MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST)
            } else {
                heightMeasureSpec
            }
            super.onMeasure(widthMeasureSpec, cappedSpec)
        }
    }

    private data class Buku(
        val id: String,
        val judul: String,
        val penulis: String,
        val isbn: String,
        val tahun: String,
        val penerbit: String,
        val kategori: String,
        val hasLegacyKategori: Boolean,
        val format: BookFormSheet.BookFormat,
        val kondisi: String,
        val total: Int,
        val tersedia: Int,
        val dipinjam: Int,
        val borrowCount: Long,
        val status: String,
        val coverKey: String,
        val coverUrl: String,
        val pdfUrl: String,
        val pdfName: String,
        val pdfSizeBytes: Long,
        val synopsis: String,
        val pages: Int,
        val language: String,
        val createdAtMs: Long
    )

    private data class CoverOption(
        val key: String,
        val label: String,
        val resId: Int
    )

    private data class FilterOptionItem(
        val value: String,
        val label: String,
        val isReset: Boolean = false
    )

    private val localCoverOptions: List<CoverOption> by lazy {
        listOf(
            CoverOption("", "Tanpa Cover Lokal (default)", 0),
            CoverOption("cantik_itu_luka", "Cantik Itu Luka", R.drawable.cover_cantik_itu_luka),
            CoverOption("janji", "Janji", R.drawable.cover_janji),
            CoverOption("laut_bercerita", "Laut Bercerita", R.drawable.cover_laut_bercerita),
            CoverOption("lemon_tree", "Lemon Tree", R.drawable.cover_lemon_tree),
            CoverOption("namaku_alam", "Namaku Alam", R.drawable.cover_namaku_alam),
            CoverOption("perempuan_nol", "Perempuan di Titik Nol", R.drawable.cover_perempuan_nol),
            CoverOption("pulang", "Pulang", R.drawable.cover_pulang)
        )
    }

    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }
    private val listeners = mutableListOf<ListenerRegistration>()
    private val httpClient = OkHttpClient()
    private val coverCache = LruCache<String, Bitmap>(24)
    private val numberFormat: NumberFormat by lazy {
        NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID"))
    }

    private val semuaBuku = mutableListOf<Buku>()
    private val tampilBuku = mutableListOf<Buku>()

    private val defaultKategoriList = mutableListOf<String>()
    private val remoteCategoryNames = mutableListOf<String>()
    private val allRemoteCategoryLower = mutableSetOf<String>()
    private val inactiveRemoteCategoryLower = mutableSetOf<String>()
    private val kategoriList = mutableListOf<String>()

    private lateinit var etCari: EditText
    private lateinit var tvCountBuku: TextView
    private lateinit var tvSummaryTotalJudul: TextView
    private lateinit var tvSummaryStokTersedia: TextView
    private lateinit var tvSummaryDipinjam: TextView
    private lateinit var emptyStateBuku: LinearLayout
    private lateinit var tvEmptyTitleBuku: TextView
    private lateinit var tvEmptyBuku: TextView
    private lateinit var btnResetFilterBuku: MaterialButton
    private lateinit var containerBukuFisik: LinearLayout
    private lateinit var btnTambahBuku: MaterialButton

    private lateinit var chipSemua: TextView
    private lateinit var chipKategori: TextView
    private lateinit var chipKetersediaan: TextView
    private lateinit var chipTahun: TextView

    private lateinit var bookFormSheet: BookFormSheet

    private var kataKunci = ""
    private var filterKategori = ""
    private var filterStatus = ""
    private var filterTahun = ""
    private var activeSegmentedId = R.id.chipSemuaBuku
    private var isFirstResume = true
    private var hasShownSyncError = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Wajib diinisialisasi sebelum STARTED karena registerForActivityResult di BookFormSheet
        bookFormSheet = BookFormSheet(this) {
            applyFilters()
        }

        setContentView(R.layout.activity_buku_fisik)

        AdminUi.setup(this, "Koleksi", "koleksi")
        AdminUi.setupKoleksiSubnav(this, "buku")

        val defaults = runCatching {
            resources.getStringArray(R.array.kategori_buku_array).toList()
        }.getOrDefault(emptyList())
        val fallbackDefaults = listOf(
            "Fiksi & Sastra",
            "Non-Fiksi",
            "Sejarah & Sastra",
            "Sains & Teknologi",
            "Pengembangan Diri",
            "Biografi",
            "Pendidikan",
            "Bisnis & Ekonomi"
        )
        val seedList = if (defaults.isNotEmpty()) defaults else fallbackDefaults
        defaultKategoriList.clear()
        defaultKategoriList.addAll(
            seedList.map { it.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.ROOT) }
        )
        rebuildKategoriList()

        bindViews()
        setupSearch()
        setupChips()

        btnTambahBuku.setOnClickListener {
            showBookFormSheet(existing = null)
        }

        btnResetFilterBuku.setOnClickListener {
            resetAllFilters()
        }

        applyFilters()

        if (intent.getBooleanExtra("focus_form", false)) {
            btnTambahBuku.post { showBookFormSheet(existing = null) }
        }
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
        etCari = findViewById(R.id.etCariBuku)
        tvCountBuku = findViewById(R.id.tvCountBuku)
        tvSummaryTotalJudul = findViewById(R.id.tvSummaryTotalJudul)
        tvSummaryStokTersedia = findViewById(R.id.tvSummaryStokTersedia)
        tvSummaryDipinjam = findViewById(R.id.tvSummaryDipinjam)
        emptyStateBuku = findViewById(R.id.emptyStateBuku)
        tvEmptyTitleBuku = findViewById(R.id.tvEmptyTitleBuku)
        tvEmptyBuku = findViewById(R.id.tvEmptyBuku)
        btnResetFilterBuku = findViewById(R.id.btnResetFilterBuku)
        containerBukuFisik = findViewById(R.id.containerBukuFisik)
        btnTambahBuku = findViewById(R.id.btnTambahBuku)

        chipSemua = findViewById(R.id.chipSemuaBuku)
        chipKategori = findViewById(R.id.chipKategoriBuku)
        chipKetersediaan = findViewById(R.id.chipKetersediaanBuku)
        chipTahun = findViewById(R.id.chipTahunBuku)
    }

    private fun hasActiveFilter(): Boolean =
        kataKunci.isNotEmpty() || filterKategori.isNotEmpty() || filterStatus.isNotEmpty() || filterTahun.isNotEmpty()

    private fun resetAllFilters() {
        filterKategori = ""
        filterStatus = ""
        filterTahun = ""
        kataKunci = ""
        activeSegmentedId = R.id.chipSemuaBuku
        if (etCari.text.isNotEmpty()) {
            etCari.text.clear()
        } else {
            syncFilterChips()
            applyFilters()
        }
    }

    private fun isDeletedDoc(doc: DocumentSnapshot): Boolean {
        val status = (doc.getString("status") ?: "").trim().uppercase(Locale.ROOT)
        return status == "DELETED" || status == "NONAKTIF"
    }

    private fun attachListeners() {
        clearListeners()

        listeners += firestore.collection("books")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    tvCountBuku.text = "Gagal memuat katalog"
                    if (!hasShownSyncError) {
                        hasShownSyncError = true
                        AdminUi.toast(this, "Sinkron buku gagal: ${error.localizedMessage ?: "Cek rules"}")
                    }
                    return@addSnapshotListener
                }

                hasShownSyncError = false
                val docs = snapshot?.documents.orEmpty()
                val mappedAll = mutableListOf<Buku>()

                docs.forEach { doc ->
                    if (isDeletedDoc(doc)) {
                        Log.d("BukuFisik", "SKIP[deleted/nonaktif] id=${doc.id} title='${doc.getString("title")}'")
                        return@forEach
                    }
                    val buku = mapDocToBuku(doc)
                    if (buku.format == BookFormSheet.BookFormat.EBOOK) {
                        Log.d("BukuFisik", "SKIP[ebook-only] id=${buku.id} title='${buku.judul}'")
                        return@forEach
                    }
                    mappedAll += buku
                }

                semuaBuku.clear()
                semuaBuku.addAll(
                    mappedAll.sortedWith(
                        compareByDescending<Buku> { it.createdAtMs }.thenBy { it.judul.lowercase(Locale.ROOT) }
                    )
                )

                Log.d("BukuFisik", "Firestore books=${docs.size}, fisikLoaded=${semuaBuku.size}")
                rebuildKategoriList()
                applyFilters()
            }

        listeners += firestore.collection("categories")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed || error != null) return@addSnapshotListener

                val activeRemote = mutableListOf<String>()
                val allLower = mutableSetOf<String>()
                val inactiveLower = mutableSetOf<String>()

                snapshot?.documents.orEmpty().forEach { doc ->
                    val name = (doc.getString("name") ?: doc.getString("nama"))
                        ?.trim()
                        .orEmpty()
                    if (name.isBlank()) return@forEach
                    val key = name.lowercase(Locale.ROOT)
                    allLower += key
                    val statusText = doc.getString("status")?.trim().orEmpty()
                    val isActive = doc.getBoolean("isActive") ?: !(
                            statusText.equals("Nonaktif", ignoreCase = true) ||
                                    statusText.equals("INACTIVE", ignoreCase = true)
                            )
                    if (isActive) {
                        activeRemote += name
                    } else {
                        inactiveLower += key
                    }
                }

                remoteCategoryNames.clear()
                remoteCategoryNames.addAll(activeRemote.distinctBy { it.lowercase(Locale.ROOT) })
                allRemoteCategoryLower.clear()
                allRemoteCategoryLower.addAll(allLower)
                inactiveRemoteCategoryLower.clear()
                inactiveRemoteCategoryLower.addAll(inactiveLower)

                rebuildKategoriList()
            }
    }

    private fun rebuildKategoriList() {
        val merged = linkedMapOf<String, String>()

        remoteCategoryNames.forEach { name ->
            merged.putIfAbsent(name.lowercase(Locale.ROOT), name)
        }
        defaultKategoriList.forEach { name ->
            val key = name.lowercase(Locale.ROOT)
            if (key !in inactiveRemoteCategoryLower) {
                merged.putIfAbsent(key, name)
            }
        }
        semuaBuku.forEach { buku ->
            val name = buku.kategori.trim()
            val key = name.lowercase(Locale.ROOT)
            if (name.isNotBlank() && key !in inactiveRemoteCategoryLower) {
                merged.putIfAbsent(key, name)
            }
        }

        val sorted = merged.values.sortedBy { it.lowercase(Locale.ROOT) }
        kategoriList.clear()
        kategoriList.addAll(sorted)
    }

    private fun clearListeners() {
        listeners.forEach { it.remove() }
        listeners.clear()
    }

    private fun resolveBookFormat(
        rawFormat: String,
        pdfUrl: String,
        totalStock: Int
    ): BookFormSheet.BookFormat {
        val norm = rawFormat.trim().uppercase(Locale.ROOT)
        return when {
            norm == "FISIK_EBOOK" || (norm.contains("FISIK") && norm.contains("BOOK")) ->
                BookFormSheet.BookFormat.FISIK_EBOOK
            norm == "EBOOK" || norm == "E-BOOK" || norm == "PDF" || norm == "DIGITAL" ->
                BookFormSheet.BookFormat.EBOOK
            norm == "FISIK" || norm == "CETAK" ->
                BookFormSheet.BookFormat.FISIK
            pdfUrl.isNotBlank() && totalStock > 0 ->
                BookFormSheet.BookFormat.FISIK_EBOOK
            pdfUrl.isNotBlank() && totalStock == 0 ->
                BookFormSheet.BookFormat.EBOOK
            else ->
                BookFormSheet.BookFormat.FISIK
        }
    }

    private fun mapDocToBuku(doc: DocumentSnapshot): Buku {
        val total = readInt(doc, "totalStock", "total", defaultValue = 0)
        val rawBorrowed = readInt(doc, "borrowedStock", "dipinjam", defaultValue = 0)
        val rawAvailable = if (doc.contains("availableStock") || doc.contains("tersedia")) {
            readInt(doc, "availableStock", "tersedia", defaultValue = (total - rawBorrowed).coerceAtLeast(0))
        } else {
            (total - rawBorrowed).coerceAtLeast(0)
        }
        val available = rawAvailable.coerceIn(0, total.coerceAtLeast(rawAvailable))
        val borrowed = (total - available).coerceAtLeast(0)

        val pdfUrl = (doc.getString("pdfUrl") ?: doc.getString("ebookUrl") ?: "").trim()
        val formatRaw = (doc.getString("format") ?: doc.getString("tipe") ?: "").trim()
        val format = resolveBookFormat(formatRaw, pdfUrl, total)

        val isArchivedFlag = doc.getBoolean("archived") == true || doc.getBoolean("isArchived") == true
        val statusRaw = (doc.getString("status") ?: "").trim()
        val status = when {
            isArchivedFlag ||
                    statusRaw.equals("Diarsipkan", ignoreCase = true) ||
                    statusRaw.equals("ARCHIVED", ignoreCase = true) ||
                    statusRaw.equals("ARSIP", ignoreCase = true) -> "Diarsipkan"
            format == BookFormSheet.BookFormat.EBOOK -> "Tersedia"
            statusRaw.equals("Dipinjam Penuh", ignoreCase = true) ||
                    (total > 0 && available == 0) -> "Dipinjam Penuh"
            else -> "Tersedia"
        }

        val conditionRaw = (doc.getString("condition") ?: doc.getString("kondisi") ?: "Baik").trim()
        val conditionClean = conditionRaw.removePrefix("Kondisi:").trim().ifBlank {
            if (format == BookFormSheet.BookFormat.EBOOK) "-" else "Baik"
        }
        val createdAtMs = extractTimestampMs(doc, "createdAt", "updatedAt")

        return Buku(
            id = doc.id,
            judul = (doc.getString("title") ?: doc.getString("judul") ?: "").trim().ifBlank { "Tanpa Judul" },
            penulis = (doc.getString("author") ?: doc.getString("penulis") ?: "").trim().ifBlank { "-" },
            isbn = (doc.getString("isbn") ?: "").trim().ifBlank { "-" },
            tahun = readStringValue(doc, "year", "tahun").ifBlank { "-" },
            penerbit = (doc.getString("publisher") ?: doc.getString("penerbit") ?: "").trim().ifBlank { "-" },
            kategori = (doc.getString("category") ?: doc.getString("kategori") ?: "").trim().ifBlank { "Umum" },
            hasLegacyKategori = doc.contains("kategori"),
            format = format,
            kondisi = conditionClean,
            total = total,
            tersedia = available,
            dipinjam = borrowed,
            borrowCount = doc.getLong("borrowCount") ?: doc.getLong("loanCount") ?: 0L,
            status = status,
            coverKey = (doc.getString("coverKey") ?: doc.getString("coverRes") ?: "").trim(),
            coverUrl = (doc.getString("coverUrl") ?: "").trim(),
            pdfUrl = pdfUrl,
            pdfName = (doc.getString("pdfName") ?: "").trim(),
            pdfSizeBytes = doc.getLong("pdfSizeBytes") ?: 0L,
            synopsis = (doc.getString("synopsis") ?: doc.getString("sinopsis") ?: doc.getString("description") ?: "").trim(),
            pages = readInt(doc, "pages", "halaman", defaultValue = 0).coerceAtLeast(0),
            language = (doc.getString("language") ?: doc.getString("bahasa") ?: "").trim(),
            createdAtMs = createdAtMs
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

    private fun readStringValue(doc: DocumentSnapshot, vararg fields: String): String {
        for (field in fields) {
            val value = doc.get(field) ?: continue
            when (value) {
                is String -> if (value.isNotBlank()) return value.trim()
                is Long -> return value.toString()
                is Int -> return value.toString()
                is Double -> return value.toInt().toString()
            }
        }
        return ""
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
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun chipIds(): List<Int> = listOf(
        R.id.chipSemuaBuku,
        R.id.chipKategoriBuku,
        R.id.chipKetersediaanBuku,
        R.id.chipTahunBuku
    )

    private fun syncFilterChips() {
        val noFacetFilter = filterKategori.isEmpty() && filterStatus.isEmpty() && filterTahun.isEmpty()

        chipSemua.text = "Semua"
        chipKategori.text = if (filterKategori.isEmpty()) "Kategori" else ellipsizeShort(filterKategori, 12)
        chipKetersediaan.text = if (filterStatus.isEmpty()) "Ketersediaan" else ellipsizeShort(filterStatus, 12)
        chipTahun.text = if (filterTahun.isEmpty()) "Tahun" else filterTahun

        val resolvedActiveId = when {
            noFacetFilter -> R.id.chipSemuaBuku
            activeSegmentedId == R.id.chipKategoriBuku && filterKategori.isNotEmpty() -> R.id.chipKategoriBuku
            activeSegmentedId == R.id.chipKetersediaanBuku && filterStatus.isNotEmpty() -> R.id.chipKetersediaanBuku
            activeSegmentedId == R.id.chipTahunBuku && filterTahun.isNotEmpty() -> R.id.chipTahunBuku
            filterKategori.isNotEmpty() -> R.id.chipKategoriBuku
            filterStatus.isNotEmpty() -> R.id.chipKetersediaanBuku
            else -> R.id.chipTahunBuku
        }
        activeSegmentedId = resolvedActiveId

        AdminUi.setActiveSegmentedTab(this, chipIds(), activeSegmentedId)
    }

    private fun setupChips() {
        syncFilterChips()

        chipSemua.setOnClickListener {
            resetAllFilters()
        }

        chipKategori.setOnClickListener {
            val categories = semuaBuku.map { it.kategori }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .sortedBy { it.lowercase(Locale.ROOT) }
            if (categories.isEmpty()) {
                AdminUi.toast(this, "Belum ada kategori pada data buku")
                return@setOnClickListener
            }
            val options = buildList {
                add(FilterOptionItem(value = "", label = "Semua Kategori (${semuaBuku.size})", isReset = true))
                categories.forEach { cat ->
                    val count = semuaBuku.count { it.kategori.equals(cat, ignoreCase = true) }
                    add(FilterOptionItem(value = cat, label = "$cat ($count)"))
                }
            }
            showSelectionSheet(
                title = "Filter Kategori",
                subtitle = "Pilih kategori koleksi buku fisik",
                options = options,
                selectedValue = filterKategori
            ) { chosen ->
                filterKategori = if (chosen.isReset) "" else chosen.value
                activeSegmentedId = if (filterKategori.isNotEmpty()) {
                    R.id.chipKategoriBuku
                } else if (filterStatus.isEmpty() && filterTahun.isEmpty()) {
                    R.id.chipSemuaBuku
                } else {
                    activeSegmentedId
                }
                syncFilterChips()
                applyFilters()
            }
        }

        chipKetersediaan.setOnClickListener {
            val statuses = listOf("Tersedia", "Dipinjam Penuh", "Diarsipkan")
            val options = buildList {
                add(FilterOptionItem(value = "", label = "Semua Ketersediaan (${semuaBuku.size})", isReset = true))
                statuses.forEach { st ->
                    val count = semuaBuku.count { it.status.equals(st, ignoreCase = true) }
                    add(FilterOptionItem(value = st, label = "$st ($count)"))
                }
            }
            showSelectionSheet(
                title = "Filter Ketersediaan",
                subtitle = "Pilih status stok buku fisik",
                options = options,
                selectedValue = filterStatus
            ) { chosen ->
                filterStatus = if (chosen.isReset) "" else chosen.value
                activeSegmentedId = if (filterStatus.isNotEmpty()) {
                    R.id.chipKetersediaanBuku
                } else if (filterKategori.isEmpty() && filterTahun.isEmpty()) {
                    R.id.chipSemuaBuku
                } else {
                    activeSegmentedId
                }
                syncFilterChips()
                applyFilters()
            }
        }

        chipTahun.setOnClickListener {
            val years = semuaBuku.map { it.tahun }
                .filter { it.isNotBlank() && it != "-" }
                .distinct()
                .sortedDescending()
            if (years.isEmpty()) {
                AdminUi.toast(this, "Belum ada data tahun terbit")
                return@setOnClickListener
            }
            val options = buildList {
                add(FilterOptionItem(value = "", label = "Semua Tahun (${semuaBuku.size})", isReset = true))
                years.forEach { yr ->
                    val count = semuaBuku.count { it.tahun == yr }
                    add(FilterOptionItem(value = yr, label = "$yr ($count)"))
                }
            }
            showSelectionSheet(
                title = "Filter Tahun Terbit",
                subtitle = "Pilih tahun terbit koleksi buku fisik",
                options = options,
                selectedValue = filterTahun
            ) { chosen ->
                filterTahun = if (chosen.isReset) "" else chosen.value
                activeSegmentedId = if (filterTahun.isNotEmpty()) {
                    R.id.chipTahunBuku
                } else if (filterKategori.isEmpty() && filterStatus.isEmpty()) {
                    R.id.chipSemuaBuku
                } else {
                    activeSegmentedId
                }
                syncFilterChips()
                applyFilters()
            }
        }
    }

    private fun updateSummaryStats() {
        val activeBooks = semuaBuku.filter { it.status != "Diarsipkan" }
        val totalJudul = activeBooks.size
        val stokTersedia = activeBooks.sumOf { it.tersedia }
        val sedangDipinjam = activeBooks.sumOf { it.dipinjam }

        tvSummaryTotalJudul.text = numberFormat.format(totalJudul)
        tvSummaryStokTersedia.text = numberFormat.format(stokTersedia)
        tvSummaryDipinjam.text = numberFormat.format(sedangDipinjam)
    }

    private fun applyFilters() {
        updateSummaryStats()

        tampilBuku.clear()
        tampilBuku.addAll(
            semuaBuku.filter { buku ->
                val cocokKata = kataKunci.isEmpty() ||
                        buku.judul.lowercase(Locale.ROOT).contains(kataKunci) ||
                        buku.penulis.lowercase(Locale.ROOT).contains(kataKunci) ||
                        buku.isbn.lowercase(Locale.ROOT).contains(kataKunci) ||
                        buku.penerbit.lowercase(Locale.ROOT).contains(kataKunci) ||
                        buku.kategori.lowercase(Locale.ROOT).contains(kataKunci) ||
                        buku.format.label.lowercase(Locale.ROOT).contains(kataKunci)

                val cocokKategori = filterKategori.isEmpty() ||
                        buku.kategori.equals(filterKategori, ignoreCase = true)
                val cocokStatus = filterStatus.isEmpty() ||
                        buku.status.equals(filterStatus, ignoreCase = true)
                val cocokTahun = filterTahun.isEmpty() || buku.tahun == filterTahun

                cocokKata && cocokKategori && cocokStatus && cocokTahun
            }
        )

        renderBukuList()
        syncFilterChips()

        val activeFilter = hasActiveFilter()
        val activeCount = semuaBuku.count { it.status != "Diarsipkan" }
        val archivedCount = semuaBuku.size - activeCount

        tvCountBuku.text = when {
            activeFilter -> "${tampilBuku.size} dari ${semuaBuku.size} judul • Terfilter"
            archivedCount > 0 -> "$activeCount aktif • $archivedCount arsip"
            else -> "${semuaBuku.size} judul • Katalog Aktif"
        }

        if (tampilBuku.isEmpty()) {
            containerBukuFisik.visibility = View.GONE
            emptyStateBuku.visibility = View.VISIBLE
            if (semuaBuku.isEmpty()) {
                tvEmptyTitleBuku.text = "Belum Ada Buku Fisik"
                tvEmptyBuku.text = "Tekan tombol Tambah di atas untuk mulai mengisi katalog."
                btnResetFilterBuku.visibility = View.GONE
            } else {
                tvEmptyTitleBuku.text = "Buku Tidak Ditemukan"
                tvEmptyBuku.text = "Coba ubah kata kunci pencarian atau reset filter yang aktif."
                btnResetFilterBuku.visibility = if (activeFilter) View.VISIBLE else View.GONE
            }
        } else {
            containerBukuFisik.visibility = View.VISIBLE
            emptyStateBuku.visibility = View.GONE
            btnResetFilterBuku.visibility = View.GONE
        }
    }

    private fun renderBukuList() {
        containerBukuFisik.orientation = LinearLayout.VERTICAL
        containerBukuFisik.removeAllViews()

        tampilBuku.forEach { buku ->
            val view = layoutInflater.inflate(R.layout.item_book_fisik, containerBukuFisik, false)
            val params = (view.layoutParams as? LinearLayout.LayoutParams)
                ?: LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            params.width = ViewGroup.LayoutParams.MATCH_PARENT
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT
            params.bottomMargin = dp(12)
            view.layoutParams = params

            val cover = view.findViewById<ImageView>(R.id.ivCoverBuku)
            val fallbackCover = view.findViewById<View?>(R.id.layoutCoverBukuFallback)
            val judul = view.findViewById<TextView>(R.id.tvJudulBuku)
            val penulis = view.findViewById<TextView>(R.id.tvPenulisBuku)
            val status = view.findViewById<TextView>(R.id.tvStatusBuku)
            val kategori = view.findViewById<TextView>(R.id.tvKategoriBuku)
            val format = view.findViewById<TextView>(R.id.tvFormatBuku)
            val kondisi = view.findViewById<TextView>(R.id.tvKondisiBuku)
            val meta = view.findViewById<TextView>(R.id.tvMetaBuku)
            val total = view.findViewById<TextView>(R.id.tvStokTotalBuku)
            val tersedia = view.findViewById<TextView>(R.id.tvStokTersediaBuku)
            val dipinjam = view.findViewById<TextView>(R.id.tvStokDipinjamBuku)
            val edit = view.findViewById<MaterialButton>(R.id.btnEditBuku)
            val detail = view.findViewById<MaterialButton>(R.id.btnDetailBuku)
            val stok = view.findViewById<MaterialButton>(R.id.btnUpdateStokBuku)
            val arsip = view.findViewById<MaterialButton>(R.id.btnArsipBuku)

            bindBookCover(cover, buku.coverKey, buku.coverUrl)
            val hasDrawableCover = cover.drawable != null && cover.drawable !is ColorDrawable
            cover.visibility = if (hasDrawableCover) View.VISIBLE else View.GONE
            fallbackCover?.visibility = if (hasDrawableCover) View.GONE else View.VISIBLE

            judul.text = buku.judul
            penulis.text = buku.penulis
            kategori.text = buku.kategori
            applyStatusBadge(status, buku.status)
            applyFormatBadge(format, buku.format)

            if (buku.format == BookFormSheet.BookFormat.EBOOK) {
                kondisi.visibility = View.GONE
                total.text = "Digital"
                tersedia.text = if (buku.pdfUrl.isNotBlank()) "Ada PDF" else "Belum"
                dipinjam.text = "${buku.borrowCount}×"

                stok.text = "Stok Digital"
                stok.backgroundTintList = ContextCompat.getColorStateList(this, R.color.surface_container_low)
                stok.setTextColor(ContextCompat.getColor(this, R.color.muted))
                stok.setOnClickListener {
                    AdminUi.toast(
                        this,
                        "Format E-book tidak memakai eksemplar fisik. Ubah ke Fisik di Edit Buku jika ada eksemplar rak."
                    )
                }
            } else {
                kondisi.visibility = View.VISIBLE
                kondisi.text = "Kondisi: ${buku.kondisi}"
                total.text = buku.total.toString()
                tersedia.text = buku.tersedia.toString()
                dipinjam.text = buku.dipinjam.toString()

                stok.text = "Atur Eksemplar"
                stok.backgroundTintList = ContextCompat.getColorStateList(this, R.color.surface_container)
                stok.setTextColor(ContextCompat.getColor(this, R.color.on_surface))
                stok.setOnClickListener { showStockSheet(buku) }
            }

            val metaParts = buildList {
                if (buku.isbn.isNotBlank() && buku.isbn != "-") add("ISBN: ${buku.isbn}")
                if (buku.penerbit.isNotBlank() && buku.penerbit != "-") add(buku.penerbit)
                if (buku.tahun.isNotBlank() && buku.tahun != "-") add(buku.tahun)
            }
            if (metaParts.isNotEmpty()) {
                meta.visibility = View.VISIBLE
                meta.text = metaParts.joinToString(" • ")
            } else {
                meta.visibility = View.GONE
            }

            if (buku.status == "Diarsipkan") {
                arsip.text = "Pulihkan"
                arsip.backgroundTintList = ContextCompat.getColorStateList(this, R.color.secondary_container)
                arsip.setTextColor(ContextCompat.getColor(this, R.color.primary))
            } else {
                arsip.text = "Arsipkan"
                arsip.backgroundTintList = ContextCompat.getColorStateList(this, R.color.error_container)
                arsip.setTextColor(ContextCompat.getColor(this, R.color.error))
            }

            edit.setOnClickListener { showBookFormSheet(existing = buku) }
            detail.setOnClickListener { showDetailSheet(buku) }
            arsip.setOnClickListener { showArchiveSheet(buku) }

            containerBukuFisik.addView(view)
        }

        containerBukuFisik.requestLayout()
        Log.d("BukuFisik", "renderBukuList -> rendered=${containerBukuFisik.childCount} dari tampil=${tampilBuku.size}")
    }

    private fun ellipsizeShort(text: String, maxLen: Int): String =
        if (text.length <= maxLen) text else text.take(maxLen - 1) + "…"

    private fun showBookFormSheet(existing: Buku?) {
        val draft = existing?.let { b ->
            BookFormSheet.BookDraft(
                id = b.id,
                title = b.judul,
                author = b.penulis,
                isbn = b.isbn,
                year = b.tahun,
                publisher = b.penerbit,
                category = b.kategori,
                hasLegacyKategori = b.hasLegacyKategori,
                format = b.format,
                condition = b.kondisi.takeIf { it != "-" } ?: "Baik",
                totalStock = b.total,
                availableStock = b.tersedia,
                borrowedStock = b.dipinjam,
                status = b.status,
                coverKey = b.coverKey,
                coverUrl = b.coverUrl,
                pdfUrl = b.pdfUrl,
                pdfName = b.pdfName,
                pdfSizeBytes = b.pdfSizeBytes,
                synopsis = b.synopsis,
                pages = b.pages,
                language = b.language
            )
        }
        bookFormSheet.show(
            existing = draft,
            defaultFormat = BookFormSheet.BookFormat.FISIK,
            categories = kategoriList,
            existingCategoryLower = allRemoteCategoryLower
        )
    }

    private fun createBottomSheetBase(
        title: String,
        subtitle: String?,
        lockDrag: Boolean = false,
        canceledOnTouchOutside: Boolean = true,
        showHeaderClose: Boolean = true,
        onClose: () -> Unit
    ): Pair<BottomSheetDialog, LinearLayout> {
        val dialog = BottomSheetDialog(this)
        dialog.setCanceledOnTouchOutside(canceledOnTouchOutside)
        val radiusTop = dp(22).toFloat()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(ContextCompat.getColor(this@BukuFisikActivity, R.color.surface_container_lowest))
                cornerRadii = floatArrayOf(radiusTop, radiusTop, radiusTop, radiusTop, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(18), dp(12), dp(18), dp(18))
        }

        root.addView(View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(ContextCompat.getColor(this@BukuFisikActivity, R.color.border))
            }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
        })

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (showHeaderClose) marginEnd = dp(10)
            }
        }
        titleCol.addView(poppinsText(title, 16f, bold = true, colorRes = R.color.on_surface, keepFontPadding = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (!subtitle.isNullOrBlank()) {
            titleCol.addView(poppinsText(subtitle, 11.5f, bold = false, colorRes = R.color.muted, keepFontPadding = true).apply {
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
            setBackgroundColor(ContextCompat.getColor(this@BukuFisikActivity, R.color.border_soft))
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
                behavior.isFitToContents = true
                behavior.skipCollapsed = true
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                if (lockDrag) {
                    behavior.isDraggable = false
                    behavior.isHideable = false
                }
                it.requestLayout()
            }
        }

        dialog.setContentView(root)
        return dialog to root
    }

    private fun poppinsText(
        text: String,
        sizeSp: Float,
        bold: Boolean,
        colorRes: Int,
        keepFontPadding: Boolean = false
    ): TextView {
        val font = ResourcesCompat.getFont(
            this,
            if (bold) R.font.poppins_bold else R.font.poppins_regular
        )
        return TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(ContextCompat.getColor(this@BukuFisikActivity, colorRes))
            includeFontPadding = keepFontPadding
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
        inputType: Int = InputType.TYPE_CLASS_TEXT
    ): EditText {
        val font = ResourcesCompat.getFont(this, R.font.poppins_regular)
        return EditText(this).apply {
            this.hint = hint
            this.inputType = inputType
            setText(initialValue)
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@BukuFisikActivity, R.color.on_surface))
            setHintTextColor(ContextCompat.getColor(this@BukuFisikActivity, R.color.outline))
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
            setPadding(dp(8), 0, dp(8), 0)
            includeFontPadding = false
            gravity = Gravity.CENTER
            cornerRadius = dp(12)
            backgroundTintList = ContextCompat.getColorStateList(this@BukuFisikActivity, bgColorRes)
            setTextColor(ContextCompat.getColor(this@BukuFisikActivity, textColorRes))
            if (strokeColorRes != null) {
                strokeWidth = dp(1)
                strokeColor = ColorStateList.valueOf(
                    ContextCompat.getColor(this@BukuFisikActivity, strokeColorRes)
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

    private fun applyStatusBadge(view: TextView, status: String) {
        view.text = status
        when (status) {
            "Dipinjam Penuh" -> {
                view.setBackgroundResource(R.drawable.bg_pill_error)
                view.setTextColor(ContextCompat.getColor(this, R.color.error))
            }
            "Diarsipkan" -> {
                view.setBackgroundResource(R.drawable.bg_pill_neutral)
                view.setTextColor(ContextCompat.getColor(this, R.color.on_surface_variant))
            }
            else -> {
                view.setBackgroundResource(R.drawable.bg_pill_lime)
                view.setTextColor(ContextCompat.getColor(this, R.color.on_tertiary_fixed_variant))
            }
        }
    }

    private fun applyFormatBadge(view: TextView, format: BookFormSheet.BookFormat) {
        view.text = format.label
        when (format) {
            BookFormSheet.BookFormat.FISIK -> {
                view.setBackgroundResource(R.drawable.bg_pill_neutral)
                view.setTextColor(ContextCompat.getColor(this, R.color.on_surface_variant))
            }
            BookFormSheet.BookFormat.EBOOK -> {
                view.setBackgroundResource(R.drawable.bg_pill_secondary)
                view.setTextColor(ContextCompat.getColor(this, R.color.primary))
            }
            BookFormSheet.BookFormat.FISIK_EBOOK -> {
                view.setBackgroundResource(R.drawable.bg_pill_lime)
                view.setTextColor(ContextCompat.getColor(this, R.color.on_tertiary_fixed_variant))
            }
        }
    }

    private fun showSelectionSheet(
        title: String,
        subtitle: String,
        options: List<FilterOptionItem>,
        selectedValue: String,
        onSelect: (FilterOptionItem) -> Unit
    ) {
        lateinit var dialog: BottomSheetDialog
        val (d, root) = createBottomSheetBase(
            title = title,
            subtitle = subtitle,
            lockDrag = true
        ) { dialog.dismiss() }
        dialog = d

        val listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        options.forEachIndexed { idx, opt ->
            val isSelected = if (opt.isReset) {
                selectedValue.isBlank()
            } else {
                selectedValue.equals(opt.value, ignoreCase = true)
            }
            val itemCard = MaterialCardView(this).apply {
                radius = dp(12).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = ContextCompat.getColor(
                    this@BukuFisikActivity,
                    if (isSelected) R.color.primary else R.color.border_soft
                )
                setCardBackgroundColor(
                    ContextCompat.getColor(
                        this@BukuFisikActivity,
                        R.color.surface_container_lowest
                    )
                )
                isClickable = true
                isFocusable = true
                val outValue = TypedValue()
                if (theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true) &&
                    outValue.resourceId != 0
                ) {
                    foreground = ContextCompat.getDrawable(this@BukuFisikActivity, outValue.resourceId)
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = dp(8)
                }
                setOnClickListener {
                    dialog.dismiss()
                    onSelect(opt)
                }
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            row.addView(
                poppinsText(
                    opt.label,
                    12.5f,
                    bold = isSelected || opt.isReset,
                    colorRes = if (isSelected) R.color.primary else R.color.on_surface
                ).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            if (isSelected) {
                row.addView(poppinsText("Aktif", 10.5f, bold = true, colorRes = R.color.primary))
            }
            itemCard.addView(row)
            listBox.addView(itemCard)
        }

        val maxHeight = (resources.displayMetrics.heightPixels * 0.45f).toInt()
        val scroll = MaxHeightNestedScrollView(this, maxHeight).apply {
            isNestedScrollingEnabled = true
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = true
            scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(listBox)
        }
        root.addView(scroll)

        dialog.show()
    }

    private fun showDetailSheet(buku: Buku) {
        lateinit var dialog: BottomSheetDialog
        val (d, root) = createBottomSheetBase(
            title = "Detail Buku",
            subtitle = "${buku.kategori} • ${buku.format.label}",
            showHeaderClose = false
        ) { dialog.dismiss() }
        dialog = d

        val detailContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val heroRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val coverCard = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(108))
            radius = dp(12).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = ContextCompat.getColor(this@BukuFisikActivity, R.color.border_soft)
            setCardBackgroundColor(ContextCompat.getColor(this@BukuFisikActivity, R.color.surface_container))
        }
        val ivCover = ImageView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            contentDescription = "Sampul ${buku.judul}"
        }
        coverCard.addView(ivCover)
        bindBookCover(ivCover, buku.coverKey, buku.coverUrl)

        val heroText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(14)
            }
        }
        heroText.addView(poppinsText(buku.judul, 15.5f, bold = true, colorRes = R.color.on_surface).apply {
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        })
        heroText.addView(poppinsText(buku.penulis, 12.5f, bold = false, colorRes = R.color.on_surface_variant).apply {
            setPadding(0, dp(4), 0, dp(8))
        })

        val badgeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val statusBadge = poppinsText(buku.status, 10f, bold = true, colorRes = R.color.on_tertiary_fixed_variant).apply {
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        applyStatusBadge(statusBadge, buku.status)

        val formatBadge = poppinsText(buku.format.label, 10f, bold = true, colorRes = R.color.on_surface_variant).apply {
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(6)
            }
        }
        applyFormatBadge(formatBadge, buku.format)

        badgeRow.addView(statusBadge)
        badgeRow.addView(formatBadge)
        heroText.addView(badgeRow)

        heroRow.addView(coverCard)
        heroRow.addView(heroText)
        detailContent.addView(heroRow)

        val stockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card_surface_soft)
            setPadding(0, dp(12), 0, dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
            }
        }
        if (buku.format == BookFormSheet.BookFormat.EBOOK) {
            stockRow.addView(buildStatCol("Akses", "Digital", R.color.on_surface))
            stockRow.addView(buildVerticalDivider())
            stockRow.addView(buildStatCol("File PDF", if (buku.pdfUrl.isNotBlank()) "Tersedia" else "Belum", R.color.primary))
            stockRow.addView(buildVerticalDivider())
            stockRow.addView(buildStatCol("Dipinjam", "${buku.borrowCount}×", R.color.on_surface_variant))
        } else {
            stockRow.addView(buildStatCol("Total", buku.total.toString(), R.color.on_surface))
            stockRow.addView(buildVerticalDivider())
            stockRow.addView(buildStatCol("Tersedia", buku.tersedia.toString(), R.color.primary))
            stockRow.addView(buildVerticalDivider())
            stockRow.addView(buildStatCol("Dipinjam", buku.dipinjam.toString(), R.color.on_surface_variant))
        }
        detailContent.addView(stockRow)

        val infoCard = MaterialCardView(this).apply {
            radius = dp(14).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = ContextCompat.getColor(this@BukuFisikActivity, R.color.border_soft)
            setCardBackgroundColor(ContextCompat.getColor(this@BukuFisikActivity, R.color.surface_container_lowest))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }
        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        val rows = mutableListOf(
            "Format" to buku.format.label,
            "ISBN" to buku.isbn,
            "Penerbit" to buku.penerbit,
            "Tahun Terbit" to buku.tahun,
            "Kategori" to buku.kategori,
            "Jumlah Halaman" to if (buku.pages > 0) "${buku.pages} halaman" else "Belum tersedia",
            "Bahasa" to buku.language.ifBlank { "Belum tersedia" }
        )
        if (buku.format != BookFormSheet.BookFormat.EBOOK) {
            rows += "Kondisi Fisik" to buku.kondisi
        }
        if (buku.format != BookFormSheet.BookFormat.FISIK) {
            rows += "File PDF" to if (buku.pdfUrl.isNotBlank()) "Tersedia" else "Belum diunggah"
        }
        rows += "Total Dipinjam" to "${buku.borrowCount}×"

        rows.forEachIndexed { idx, (label, value) ->
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(9), 0, dp(9))
            }
            r.addView(poppinsText(label, 11.5f, bold = false, colorRes = R.color.muted).apply {
                layoutParams = LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            r.addView(poppinsText(value, 11.5f, bold = true, colorRes = R.color.on_surface).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            infoCol.addView(r)
            if (idx < rows.lastIndex) {
                infoCol.addView(View(this).apply {
                    setBackgroundColor(ContextCompat.getColor(this@BukuFisikActivity, R.color.border_soft))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                })
            }
        }
        infoCard.addView(infoCol)
        detailContent.addView(infoCard)

        val synopsisCard = MaterialCardView(this).apply {
            radius = dp(14).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = ContextCompat.getColor(this@BukuFisikActivity, R.color.border_soft)
            setCardBackgroundColor(ContextCompat.getColor(this@BukuFisikActivity, R.color.surface_container_lowest))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }
        val synopsisCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        synopsisCol.addView(poppinsText("Sinopsis Buku", 12f, bold = true, colorRes = R.color.on_surface))
        synopsisCol.addView(
            poppinsText(
                buku.synopsis.ifBlank { "Sinopsis belum tersedia." },
                11.5f,
                bold = false,
                colorRes = if (buku.synopsis.isNotBlank()) R.color.on_surface_variant else R.color.muted
            ).apply {
                setPadding(0, dp(6), 0, 0)
                setLineSpacing(dp(3).toFloat(), 1f)
            }
        )
        synopsisCard.addView(synopsisCol)
        detailContent.addView(synopsisCard)

        val maxHeight = (resources.displayMetrics.heightPixels * 0.58f).toInt()
        val detailScroll = MaxHeightNestedScrollView(this, maxHeight).apply {
            isNestedScrollingEnabled = true
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = true
            scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(detailContent)
        }
        root.addView(detailScroll)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
            }
        }
        val btnEdit = buildActionButton(
            text = "Edit Buku",
            bgColorRes = R.color.secondary_container,
            textColorRes = R.color.primary
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener {
                dialog.dismiss()
                showBookFormSheet(existing = buku)
            }
        }
        val btnDone = buildActionButton(
            text = "Tutup",
            bgColorRes = R.color.primary,
            textColorRes = R.color.white
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                marginStart = dp(10)
            }
            setOnClickListener { dialog.dismiss() }
        }
        btnRow.addView(btnEdit)
        btnRow.addView(btnDone)
        root.addView(btnRow)

        dialog.show()
    }

    private fun showStockSheet(buku: Buku) {
        lateinit var dialog: BottomSheetDialog
        val (d, root) = createBottomSheetBase(
            title = "Atur Eksemplar",
            subtitle = buku.judul,
            showHeaderClose = false
        ) { dialog.dismiss() }
        dialog = d

        fun buildStepper(label: String, initialValue: Int): Pair<EditText, Pair<MaterialButton, MaterialButton>> {
            root.addView(buildLabel(label, topMarginDp = 6))
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(48)
                )
            }
            val btnMinus = buildActionButton(
                text = "−",
                bgColorRes = R.color.surface_container_low,
                textColorRes = R.color.on_surface,
                strokeColorRes = R.color.border_soft,
                heightDp = 46
            ).apply {
                textSize = 20f
                setPadding(0, 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(46))
            }
            val etVal = buildRoundedEditText("0", initialValue.toString(), InputType.TYPE_CLASS_NUMBER).apply {
                gravity = Gravity.CENTER
                textSize = 16f
                setPadding(dp(8), 0, dp(8), 0)
                typeface = ResourcesCompat.getFont(this@BukuFisikActivity, R.font.poppins_bold)
                layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                    marginStart = dp(10)
                    marginEnd = dp(10)
                }
            }
            val btnPlus = buildActionButton(
                text = "+",
                bgColorRes = R.color.secondary_container,
                textColorRes = R.color.primary,
                heightDp = 46
            ).apply {
                textSize = 20f
                setPadding(0, 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(46))
            }
            row.addView(btnMinus)
            row.addView(etVal)
            row.addView(btnPlus)
            root.addView(row)
            return etVal to (btnMinus to btnPlus)
        }

        val (etTotal, totalBtns) = buildStepper("Total Eksemplar", buku.total)
        val (etTersedia, tersediaBtns) = buildStepper("Tersedia di Rak", buku.tersedia)

        val summaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card_surface_soft)
            setPadding(0, dp(12), 0, dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
            }
        }
        val tvPrevTotal = poppinsText(buku.total.toString(), 15f, bold = true, colorRes = R.color.on_surface)
        val tvPrevTersedia = poppinsText(buku.tersedia.toString(), 15f, bold = true, colorRes = R.color.primary)
        val tvPrevDipinjam = poppinsText(buku.dipinjam.toString(), 15f, bold = true, colorRes = R.color.on_surface_variant)

        summaryRow.addView(buildLiveStatCol("Total", tvPrevTotal))
        summaryRow.addView(buildVerticalDivider())
        summaryRow.addView(buildLiveStatCol("Tersedia", tvPrevTersedia))
        summaryRow.addView(buildVerticalDivider())
        summaryRow.addView(buildLiveStatCol("Dipinjam", tvPrevDipinjam))
        root.addView(summaryRow)

        val tvWarning = poppinsText("", 11f, bold = false, colorRes = R.color.error).apply {
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }
        root.addView(tvWarning)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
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
            text = "Simpan Eksemplar",
            bgColorRes = R.color.primary,
            textColorRes = R.color.white
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.35f).apply {
                marginStart = dp(10)
            }
        }
        btnRow.addView(btnCancel)
        btnRow.addView(btnSave)
        root.addView(btnRow)

        fun refreshPreview() {
            val t = etTotal.text.toString().trim().toIntOrNull()
            val a = etTersedia.text.toString().trim().toIntOrNull()
            if (t == null || a == null || t < 0 || a < 0 || a > t) {
                tvPrevTotal.text = t?.toString() ?: "-"
                tvPrevTersedia.text = a?.toString() ?: "-"
                tvPrevDipinjam.text = "-"
                tvWarning.text = "Pastikan jumlah Tersedia tidak melebihi Total eksemplar."
                tvWarning.visibility = View.VISIBLE
                btnSave.isEnabled = false
            } else {
                tvPrevTotal.text = t.toString()
                tvPrevTersedia.text = a.toString()
                tvPrevDipinjam.text = (t - a).toString()
                tvWarning.visibility = View.GONE
                btnSave.isEnabled = true
            }
        }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshPreview()
            override fun afterTextChanged(s: Editable?) = Unit
        }
        etTotal.addTextChangedListener(watcher)
        etTersedia.addTextChangedListener(watcher)

        totalBtns.first.setOnClickListener {
            val curT = etTotal.text.toString().trim().toIntOrNull() ?: 0
            val nextT = (curT - 1).coerceAtLeast(0)
            etTotal.setText(nextT.toString())
            val curA = etTersedia.text.toString().trim().toIntOrNull() ?: 0
            if (curA > nextT) etTersedia.setText(nextT.toString())
        }
        totalBtns.second.setOnClickListener {
            val curT = etTotal.text.toString().trim().toIntOrNull() ?: 0
            etTotal.setText((curT + 1).toString())
        }
        tersediaBtns.first.setOnClickListener {
            val curA = etTersedia.text.toString().trim().toIntOrNull() ?: 0
            etTersedia.setText((curA - 1).coerceAtLeast(0).toString())
        }
        tersediaBtns.second.setOnClickListener {
            val curT = etTotal.text.toString().trim().toIntOrNull() ?: 0
            val curA = etTersedia.text.toString().trim().toIntOrNull() ?: 0
            if (curA < curT) etTersedia.setText((curA + 1).toString())
        }

        btnSave.setOnClickListener {
            val newTotal = etTotal.text.toString().trim().toIntOrNull() ?: return@setOnClickListener
            val newTersedia = etTersedia.text.toString().trim().toIntOrNull() ?: return@setOnClickListener
            if (newTotal < 0 || newTersedia < 0 || newTersedia > newTotal) return@setOnClickListener

            val newDipinjam = newTotal - newTersedia
            val newStatus = when {
                buku.status == "Diarsipkan" -> "Diarsipkan"
                newTotal > 0 && newTersedia == 0 -> "Dipinjam Penuh"
                else -> "Tersedia"
            }

            btnSave.isEnabled = false
            btnCancel.isEnabled = false
            btnSave.text = "Menyimpan..."

            firestore.collection("books")
                .document(buku.id)
                .update(
                    mapOf(
                        "totalStock" to newTotal,
                        "availableStock" to newTersedia,
                        "borrowedStock" to newDipinjam,
                        "status" to newStatus,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .addOnSuccessListener(this) {
                    dialog.dismiss()
                    AdminUi.toast(this, "Eksemplar ${buku.judul} diperbarui")
                }
                .addOnFailureListener(this) { error ->
                    btnSave.isEnabled = true
                    btnCancel.isEnabled = true
                    btnSave.text = "Simpan Eksemplar"
                    AdminUi.toast(this, "Gagal mengatur eksemplar: ${error.localizedMessage}")
                }
        }

        dialog.show()
    }

    private fun showArchiveSheet(buku: Buku) {
        val restoring = buku.status == "Diarsipkan"
        val newStatus = if (restoring) {
            if (buku.format != BookFormSheet.BookFormat.EBOOK && buku.total > 0 && buku.tersedia == 0) {
                "Dipinjam Penuh"
            } else {
                "Tersedia"
            }
        } else {
            "Diarsipkan"
        }

        lateinit var dialog: BottomSheetDialog
        val (d, root) = createBottomSheetBase(
            title = if (restoring) "Pulihkan Buku" else "Arsipkan Buku",
            subtitle = buku.judul,
            showHeaderClose = false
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
                    this@BukuFisikActivity,
                    if (restoring) R.color.secondary_container else R.color.error_container
                )
            )
        }
        badgeCard.addView(ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
            setImageResource(R.drawable.ic_stat_book)
            ImageViewCompat.setImageTintList(
                this,
                ContextCompat.getColorStateList(
                    this@BukuFisikActivity,
                    if (restoring) R.color.primary else R.color.error
                )
            )
        })
        centerCol.addView(badgeCard)

        centerCol.addView(
            poppinsText(
                if (restoring) "Kembalikan \"${buku.judul}\" ke katalog aktif?"
                else "Arsipkan \"${buku.judul}\"?",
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
                if (restoring) {
                    "Buku akan kembali tampil sebagai koleksi yang bisa dipinjam anggota."
                } else {
                    "Buku dengan transaksi aktif tidak dihapus; statusnya dipindahkan ke Arsip dan bisa dipulihkan kapan saja."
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
            bgColorRes = R.color.surface_container,
            textColorRes = R.color.on_surface
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        val btnConfirm = buildActionButton(
            text = if (restoring) "Ya, Pulihkan" else "Ya, Arsipkan",
            bgColorRes = if (restoring) R.color.primary else R.color.error,
            textColorRes = R.color.white
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.25f).apply {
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

            firestore.collection("books")
                .document(buku.id)
                .update(
                    mapOf(
                        "status" to newStatus,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .addOnSuccessListener(this) {
                    dialog.dismiss()
                    AdminUi.toast(
                        this,
                        if (restoring) "Buku dipulihkan ke katalog aktif" else "Buku berhasil diarsipkan"
                    )
                }
                .addOnFailureListener(this) { error ->
                    btnConfirm.isEnabled = true
                    btnCancel.isEnabled = true
                    btnConfirm.text = if (restoring) "Ya, Pulihkan" else "Ya, Arsipkan"
                    AdminUi.toast(this, "Gagal mengubah status: ${error.localizedMessage}")
                }
        }

        dialog.show()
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

    private fun buildLiveStatCol(label: String, valueView: TextView): LinearLayout {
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
            valueView.gravity = Gravity.CENTER
            valueView.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(3)
            }
            addView(valueView)
        }
    }

    private fun buildVerticalDivider(): View {
        return View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@BukuFisikActivity, R.color.border))
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(30)).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
        }
    }

    private fun resolveLocalCover(raw: String): Int? {
        if (raw.isBlank()) return null
        val normalized = raw.lowercase(Locale.ROOT)
            .removePrefix("cover_")
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        return localCoverOptions.firstOrNull { it.key.isNotBlank() && normalized.contains(it.key) }?.resId
    }

    private fun showBitmapCover(iv: ImageView, bitmap: Bitmap) {
        iv.setPadding(0, 0, 0, 0)
        iv.imageTintList = null
        ImageViewCompat.setImageTintList(iv, null)
        iv.clearColorFilter()
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.setImageBitmap(bitmap)
    }

    private fun showRealCoverResource(iv: ImageView, resId: Int) {
        iv.setPadding(0, 0, 0, 0)
        iv.imageTintList = null
        ImageViewCompat.setImageTintList(iv, null)
        iv.clearColorFilter()
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.setImageResource(resId)
    }

    private fun showPlaceholderCover(iv: ImageView, paddingDp: Int = 20) {
        val p = dp(paddingDp)
        iv.setPadding(p, p, p, p)
        ImageViewCompat.setImageTintList(iv, ContextCompat.getColorStateList(this, R.color.primary))
        iv.scaleType = ImageView.ScaleType.CENTER_INSIDE
        iv.setImageResource(R.drawable.ic_stat_book)
    }

    private fun bindBookCover(iv: ImageView, coverKey: String, coverUrl: String) {
        val localRes = resolveLocalCover(coverKey)
        val trimmedUrl = coverUrl.trim()

        if (trimmedUrl.startsWith("http://") || trimmedUrl.startsWith("https://")) {
            val cached = coverCache.get(trimmedUrl)
            if (cached != null) {
                iv.tag = trimmedUrl
                showBitmapCover(iv, cached)
                return
            }

            if (localRes != null) showRealCoverResource(iv, localRes) else showPlaceholderCover(iv)
            loadCoverFromUrl(trimmedUrl, iv)
            return
        }

        iv.tag = null
        if (localRes != null) {
            showRealCoverResource(iv, localRes)
        } else {
            showPlaceholderCover(iv)
        }
    }

    private fun loadCoverFromUrl(url: String, iv: ImageView) {
        if (iv.tag == url) return
        val request = runCatching { Request.Builder().url(url).build() }.getOrNull() ?: return
        iv.tag = url
        val targetW = dp(148)
        val targetH = dp(208)

        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val bytes = if (res.isSuccessful) runCatching { res.body?.bytes() }.getOrNull() else null
                    val bitmap = bytes?.takeIf { it.isNotEmpty() }?.let { decodeSampledBitmap(it, targetW, targetH) } ?: return
                    coverCache.put(url, bitmap)
                    runOnUiThread {
                        if (isFinishing || isDestroyed || iv.tag != url) return@runOnUiThread
                        showBitmapCover(iv, bitmap)
                    }
                }
            }
        })
    }

    private fun decodeSampledBitmap(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        val halfHeight = bounds.outHeight / 2
        val halfWidth = bounds.outWidth / 2
        while ((halfHeight / sampleSize) >= reqHeight && (halfWidth / sampleSize) >= reqWidth) {
            sampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sampleSize }
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}