package com.example.libspacelibrary

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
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
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class EbookActivity : AppCompatActivity() {

    companion object {
        private const val MAX_PDF_BYTES = 45L * 1024L * 1024L
        private const val STATUS_TERSEDIA = "Tersedia"
        private const val STATUS_DIPINJAM_PENUH = "Dipinjam Penuh"
        private const val STATUS_DIARSIPKAN = "Diarsipkan"
        private const val FORMAT_EBOOK = "EBOOK"
        private const val FORMAT_FISIK_EBOOK = "FISIK_EBOOK"
    }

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

    private data class EbookItem(
        val id: String,
        val title: String,
        val author: String,
        val isbn: String,
        val year: Int,
        val publisher: String,
        val category: String,
        val hasLegacyKategori: Boolean,
        val format: String,
        val hasPhysical: Boolean,
        val hasEbook: Boolean,
        val condition: String,
        val pdfUrl: String,
        val pdfName: String,
        val pdfSizeBytes: Long,
        val totalStock: Int,
        val availableStock: Int,
        val borrowedStock: Int,
        val borrowCount: Int,
        val status: String,
        val coverKey: String,
        val coverUrl: String,
        val synopsis: String,
        val pages: Int,
        val language: String,
        val updatedAtMillis: Long
    )

    private data class SheetParts(
        val dialog: BottomSheetDialog,
        val content: LinearLayout,
        val footer: LinearLayout,
        val btnClose: MaterialButton?
    )

    private val db: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }
    private var booksListener: ListenerRegistration? = null
    private var categoriesListener: ListenerRegistration? = null

    private val allEbooks = mutableListOf<EbookItem>()
    private val displayedEbooks = mutableListOf<EbookItem>()
    private val activeCategoryNames = mutableListOf<String>()
    private val allCategoryLower = mutableSetOf<String>()

    private lateinit var bookFormSheet: BookFormSheet
    private lateinit var adapter: EbookAdapter
    private lateinit var progressLoading: ProgressBar
    private lateinit var layoutEmpty: View
    private lateinit var tvEmptyTitle: TextView
    private lateinit var tvEmptyDesc: TextView
    private lateinit var btnEmptyAction: MaterialButton
    private lateinit var tvJumlahEbook: TextView
    private lateinit var tvStatTotalEbook: TextView
    private lateinit var tvStatPdfAktif: TextView
    private lateinit var tvStatTotalUkuran: TextView

    private lateinit var chipSemua: TextView
    private lateinit var chipKategori: TextView
    private lateinit var chipStatus: TextView
    private lateinit var chipTahun: TextView

    // Filter state
    private var searchQuery = ""
    private var filterKategori = ""
    private var filterTahun = 0
    private var filterStatus = "" // "", Tersedia, Dipinjam Penuh, Diarsipkan, TANPA_PDF
    private var activeSegmentedId = R.id.chipSemuaEbook

    private var pendingReplaceEbook: EbookItem? = null
    private var uploadProgressDialog: BottomSheetDialog? = null
    private var isUploading = false
    private var isInitialLoadDone = false

    private val poppinsTypeface: Typeface? by lazy {
        runCatching { ResourcesCompat.getFont(this, R.font.poppins) }.getOrNull()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val imageExecutor = Executors.newFixedThreadPool(2)
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
    private val coverCache = object : LruCache<String, Bitmap>(4 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private val replacePdfLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            handleReplacePdf(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ebook)

        AdminUi.setup(this, "Koleksi", "koleksi")
        AdminUi.setupKoleksiSubnav(this, "ebook")

        bookFormSheet = BookFormSheet(this)

        bindViews()
        setupSearchAndChips()
        listenCategories()
        listenBooks()

        if (intent.getBooleanExtra("focus_form", false)) {
            openCreateEbookSheet()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        booksListener?.remove()
        categoriesListener?.remove()
        uploadProgressDialog?.dismiss()
        uploadProgressDialog = null
        imageExecutor.shutdownNow()
    }

    private fun bindViews() {
        progressLoading = findViewById(R.id.progressLoadingEbook)
        layoutEmpty = findViewById(R.id.layoutEmptyEbook)
        tvEmptyTitle = findViewById(R.id.tvEmptyTitleEbook)
        tvEmptyDesc = findViewById(R.id.tvEmptyDescEbook)
        btnEmptyAction = findViewById(R.id.btnEmptyActionEbook)
        tvJumlahEbook = findViewById(R.id.tvJumlahEbook)
        tvStatTotalEbook = findViewById(R.id.tvStatTotalEbook)
        tvStatPdfAktif = findViewById(R.id.tvStatPdfAktif)
        tvStatTotalUkuran = findViewById(R.id.tvStatTotalUkuran)

        chipSemua = findViewById(R.id.chipSemuaEbook)
        chipKategori = findViewById(R.id.chipKategoriEbook)
        chipStatus = findViewById(R.id.chipKetersediaanEbook)
        chipTahun = findViewById(R.id.chipTahunEbook)

        findViewById<View>(R.id.cardFormUploadEbook)?.visibility = View.GONE

        adapter = EbookAdapter(displayedEbooks)
        findViewById<RecyclerView>(R.id.rvEbook).apply {
            layoutManager = LinearLayoutManager(this@EbookActivity)
            this.adapter = this@EbookActivity.adapter
            itemAnimator = null
        }

        findViewById<View>(R.id.btnScrollToUpload).setOnClickListener {
            openCreateEbookSheet()
        }

        btnEmptyAction.setOnClickListener {
            resetAllFilters()
        }
    }

    private fun openCreateEbookSheet() {
        bookFormSheet.show(
            existing = null,
            defaultFormat = BookFormSheet.BookFormat.EBOOK,
            categories = allAvailableCategories(),
            existingCategoryLower = allCategoryLower
        )
    }

    private fun openEditEbookSheet(item: EbookItem) {
        val draft = BookFormSheet.BookDraft(
            id = item.id,
            title = item.title,
            author = item.author,
            isbn = item.isbn,
            year = if (item.year > 0) item.year.toString() else "",
            publisher = item.publisher,
            category = item.category.takeUnless { it == "Tanpa Kategori" }.orEmpty(),
            hasLegacyKategori = item.hasLegacyKategori,
            format = if (item.format == FORMAT_FISIK_EBOOK) {
                BookFormSheet.BookFormat.FISIK_EBOOK
            } else {
                BookFormSheet.BookFormat.EBOOK
            },
            condition = item.condition.ifBlank { "Baik" },
            totalStock = item.totalStock,
            availableStock = item.availableStock,
            borrowedStock = item.borrowedStock,
            status = item.status,
            coverKey = item.coverKey,
            coverUrl = item.coverUrl,
            pdfUrl = item.pdfUrl,
            pdfName = item.pdfName,
            pdfSizeBytes = item.pdfSizeBytes,
            synopsis = item.synopsis,
            pages = item.pages,
            language = item.language
        )
        bookFormSheet.show(
            existing = draft,
            defaultFormat = draft.format,
            categories = allAvailableCategories(),
            existingCategoryLower = allCategoryLower
        )
    }

    private fun setupSearchAndChips() {
        val etCari = findViewById<EditText>(R.id.etCariEbook)
        val btnClear = findViewById<View>(R.id.btnClearSearchEbook)

        etCari.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                btnClear.visibility = if (searchQuery.isNotEmpty()) View.VISIBLE else View.GONE
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnClear.setOnClickListener {
            etCari.text.clear()
        }

        findViewById<View>(R.id.btnFilterEbook).setOnClickListener {
            showAdvancedFilterSheet()
        }

        chipSemua.setOnClickListener {
            activeSegmentedId = R.id.chipSemuaEbook
            resetAllFilters()
        }

        chipKategori.setOnClickListener {
            activeSegmentedId = R.id.chipKategoriEbook
            showCategoryFilterSheet()
        }

        chipStatus.setOnClickListener {
            activeSegmentedId = R.id.chipKetersediaanEbook
            showStatusFilterSheet()
        }

        chipTahun.setOnClickListener {
            activeSegmentedId = R.id.chipTahunEbook
            showYearFilterSheet()
        }

        updateChipVisuals()
    }

    private fun listenCategories() {
        categoriesListener?.remove()
        categoriesListener = db.collection("categories")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                val list = mutableListOf<String>()
                val allLower = mutableSetOf<String>()
                for (doc in snapshot.documents) {
                    val name = (doc.getString("name") ?: doc.getString("nama"))?.trim().orEmpty()
                    if (name.isEmpty()) continue
                    allLower += name.lowercase(Locale.ROOT)
                    val isActive = doc.getBoolean("isActive") ?: true
                    if (isActive) {
                        list.add(name)
                    }
                }
                allCategoryLower.clear()
                allCategoryLower.addAll(allLower)
                activeCategoryNames.clear()
                activeCategoryNames.addAll(list.distinctBy { it.lowercase(Locale.ROOT) }.sortedBy { it.lowercase(Locale.ROOT) })
            }
    }

    private fun listenBooks() {
        progressLoading.visibility = View.VISIBLE
        booksListener?.remove()
        booksListener = db.collection("books")
            .addSnapshotListener { snapshot, error ->
                isInitialLoadDone = true
                progressLoading.visibility = View.GONE

                if (error != null) {
                    tvJumlahEbook.text = "Gagal memuat data"
                    AdminUi.toast(this, "Gagal memuat koleksi E-book: ${error.localizedMessage ?: "cek aturan Firestore"}")
                    return@addSnapshotListener
                }

                val loaded = mutableListOf<EbookItem>()
                if (snapshot != null) {
                    for (doc in snapshot.documents) {
                        val rawFormat = doc.getString("format")?.trim()?.uppercase(Locale.ROOT).orEmpty()
                        val hasEbookField = doc.getBoolean("hasEbook")
                        val pdfUrl = doc.getString("pdfUrl")?.trim().orEmpty()
                        val hasPhysicalField = doc.getBoolean("hasPhysical")

                        val isEbookRecord =
                            hasEbookField == true ||
                                    rawFormat == FORMAT_EBOOK ||
                                    rawFormat == FORMAT_FISIK_EBOOK ||
                                    pdfUrl.isNotEmpty()

                        if (!isEbookRecord) continue

                        val resolvedFormat = when {
                            rawFormat == FORMAT_FISIK_EBOOK -> FORMAT_FISIK_EBOOK
                            rawFormat == FORMAT_EBOOK -> FORMAT_EBOOK
                            hasPhysicalField == true -> FORMAT_FISIK_EBOOK
                            else -> FORMAT_EBOOK
                        }
                        val resolvedHasPhysical = hasPhysicalField ?: (resolvedFormat == FORMAT_FISIK_EBOOK)

                        val primaryCategory = doc.getString("category")?.trim().orEmpty()
                        val legacyKategori = doc.getString("kategori")?.trim().orEmpty()
                        val hasLegacyKategori = doc.contains("kategori")
                        val resolvedCategory = primaryCategory.ifEmpty { legacyKategori }

                        val totalStock = (doc.get("totalStock") as? Number)?.toInt() ?: 0
                        val borrowedStock = (doc.get("borrowedStock") as? Number)?.toInt() ?: 0
                        val availableStock = (doc.get("availableStock") as? Number)?.toInt()
                            ?: (totalStock - borrowedStock).coerceAtLeast(0)
                        val borrowCount = (doc.get("borrowCount") as? Number)?.toInt() ?: 0
                        val year = when (val y = doc.get("year")) {
                            is Number -> y.toInt()
                            is String -> y.trim().toIntOrNull() ?: 0
                            else -> 0
                        }
                        val pages = when (val p = doc.get("pages") ?: doc.get("halaman")) {
                            is Number -> p.toInt().coerceAtLeast(0)
                            is String -> p.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
                            else -> 0
                        }
                        val language = (doc.getString("language") ?: doc.getString("bahasa"))?.trim().orEmpty()
                        val synopsis = (doc.getString("synopsis") ?: doc.getString("sinopsis") ?: doc.getString("description"))?.trim().orEmpty()
                        val pdfSizeBytes = (doc.get("pdfSizeBytes") as? Number)?.toLong() ?: 0L
                        val updatedAtMillis = doc.getTimestamp("updatedAt")?.toDate()?.time
                            ?: doc.getTimestamp("createdAt")?.toDate()?.time
                            ?: 0L

                        val rawStatus = doc.getString("status")?.trim().orEmpty()
                        val resolvedStatus = rawStatus.ifEmpty {
                            if (resolvedFormat == FORMAT_FISIK_EBOOK && availableStock <= 0) {
                                STATUS_DIPINJAM_PENUH
                            } else {
                                STATUS_TERSEDIA
                            }
                        }

                        loaded.add(
                            EbookItem(
                                id = doc.id,
                                title = doc.getString("title")?.trim().orEmpty().ifEmpty { "Tanpa Judul" },
                                author = doc.getString("author")?.trim().orEmpty().ifEmpty { "Penulis tidak diketahui" },
                                isbn = doc.getString("isbn")?.trim().orEmpty(),
                                year = year,
                                publisher = doc.getString("publisher")?.trim().orEmpty(),
                                category = resolvedCategory.ifEmpty { "Tanpa Kategori" },
                                hasLegacyKategori = hasLegacyKategori,
                                format = resolvedFormat,
                                hasPhysical = resolvedHasPhysical,
                                hasEbook = true,
                                condition = doc.getString("condition")?.trim().orEmpty(),
                                pdfUrl = pdfUrl,
                                pdfName = doc.getString("pdfName")?.trim().orEmpty(),
                                pdfSizeBytes = pdfSizeBytes,
                                totalStock = totalStock,
                                availableStock = availableStock,
                                borrowedStock = borrowedStock,
                                borrowCount = borrowCount,
                                status = resolvedStatus,
                                coverKey = doc.getString("coverKey")?.trim().orEmpty(),
                                coverUrl = doc.getString("coverUrl")?.trim().orEmpty(),
                                synopsis = synopsis,
                                pages = pages,
                                language = language,
                                updatedAtMillis = updatedAtMillis
                            )
                        )
                    }
                }

                loaded.sortWith(
                    compareByDescending<EbookItem> { it.updatedAtMillis }
                        .thenBy { it.title.lowercase(Locale.ROOT) }
                )

                allEbooks.clear()
                allEbooks.addAll(loaded)
                updateStatistics()
                applyFilters()
            }
    }

    private fun updateStatistics() {
        val totalEbook = allEbooks.size
        val pdfAktif = allEbooks.count { it.status != STATUS_DIARSIPKAN && it.pdfUrl.isNotEmpty() }
        val totalBytes = allEbooks.sumOf { it.pdfSizeBytes.coerceAtLeast(0L) }

        tvStatTotalEbook.text = totalEbook.toString()
        tvStatPdfAktif.text = pdfAktif.toString()
        tvStatTotalUkuran.text = when {
            totalBytes > 0L -> formatFileSize(totalBytes)
            pdfAktif > 0 -> "—"
            else -> "0 MB"
        }
    }

    private fun applyFilters() {
        val filtered = allEbooks.filter { item ->
            val matchQuery = searchQuery.isEmpty() ||
                    item.title.lowercase(Locale.ROOT).contains(searchQuery) ||
                    item.author.lowercase(Locale.ROOT).contains(searchQuery) ||
                    item.isbn.lowercase(Locale.ROOT).contains(searchQuery) ||
                    item.publisher.lowercase(Locale.ROOT).contains(searchQuery) ||
                    item.category.lowercase(Locale.ROOT).contains(searchQuery) ||
                    item.pdfName.lowercase(Locale.ROOT).contains(searchQuery)

            val matchKategori = filterKategori.isEmpty() ||
                    item.category.equals(filterKategori, ignoreCase = true)

            val matchTahun = filterTahun == 0 || item.year == filterTahun

            val matchStatus = when (filterStatus) {
                "" -> true
                "TANPA_PDF" -> item.pdfUrl.isEmpty()
                else -> item.status.equals(filterStatus, ignoreCase = true)
            }

            matchQuery && matchKategori && matchTahun && matchStatus
        }

        displayedEbooks.clear()
        displayedEbooks.addAll(filtered)
        adapter.notifyDataSetChanged()

        val hasFilter = searchQuery.isNotEmpty() || filterKategori.isNotEmpty() || filterTahun != 0 || filterStatus.isNotEmpty()
        tvJumlahEbook.text = if (isInitialLoadDone) {
            "${displayedEbooks.size} ditampilkan dari ${allEbooks.size}"
        } else {
            "Memuat data..."
        }

        if (isInitialLoadDone && displayedEbooks.isEmpty()) {
            layoutEmpty.visibility = View.VISIBLE
            if (hasFilter && allEbooks.isNotEmpty()) {
                tvEmptyTitle.text = "Tidak ada hasil yang cocok"
                tvEmptyDesc.text = "Coba ubah kata kunci pencarian atau filter yang aktif."
                btnEmptyAction.visibility = View.VISIBLE
            } else {
                tvEmptyTitle.text = "Belum ada E-book terdaftar"
                tvEmptyDesc.text = "Tekan tombol + Upload Baru di atas untuk menambahkan E-book."
                btnEmptyAction.visibility = View.GONE
            }
        } else {
            layoutEmpty.visibility = View.GONE
        }

        updateChipVisuals()
    }

    private fun updateChipVisuals() {
        val noFilter = filterKategori.isEmpty() && filterTahun == 0 && filterStatus.isEmpty()

        chipSemua.text = "Semua"
        chipKategori.text = if (filterKategori.isEmpty()) "Kategori" else ellipsizeShort(filterKategori, 12)
        chipStatus.text = when (filterStatus) {
            "" -> "Status"
            "TANPA_PDF" -> "No PDF"
            else -> ellipsizeShort(filterStatus, 12)
        }
        chipTahun.text = if (filterTahun == 0) "Tahun" else filterTahun.toString()

        val activeId = when {
            noFilter -> R.id.chipSemuaEbook
            activeSegmentedId == R.id.chipKategoriEbook && filterKategori.isNotEmpty() -> R.id.chipKategoriEbook
            activeSegmentedId == R.id.chipKetersediaanEbook && filterStatus.isNotEmpty() -> R.id.chipKetersediaanEbook
            activeSegmentedId == R.id.chipTahunEbook && filterTahun != 0 -> R.id.chipTahunEbook
            filterKategori.isNotEmpty() -> R.id.chipKategoriEbook
            filterStatus.isNotEmpty() -> R.id.chipKetersediaanEbook
            else -> R.id.chipTahunEbook
        }
        activeSegmentedId = activeId

        AdminUi.setActiveSegmentedTab(
            this,
            listOf(
                R.id.chipSemuaEbook,
                R.id.chipKategoriEbook,
                R.id.chipKetersediaanEbook,
                R.id.chipTahunEbook
            ),
            activeId
        )
    }

    private fun resetAllFilters() {
        filterKategori = ""
        filterTahun = 0
        filterStatus = ""
        searchQuery = ""
        activeSegmentedId = R.id.chipSemuaEbook
        findViewById<EditText>(R.id.etCariEbook).text.clear()
        applyFilters()
    }

    private fun allAvailableCategories(): List<String> {
        val merged = mutableListOf<String>()
        merged.addAll(activeCategoryNames)
        allEbooks.forEach { item ->
            if (item.category.isNotEmpty() && !item.category.equals("Tanpa Kategori", ignoreCase = true)) {
                merged.add(item.category)
            }
        }
        return merged.distinctBy { it.lowercase(Locale.ROOT) }.sortedBy { it.lowercase(Locale.ROOT) }
    }

    private fun allAvailableYears(): List<Int> {
        return allEbooks.map { it.year }.filter { it > 0 }.distinct().sortedDescending()
    }

    // ==================== Ganti PDF Cepat dari Kartu ====================

    private fun handleReplacePdf(uri: Uri?) {
        val target = pendingReplaceEbook
        pendingReplaceEbook = null
        if (uri == null || target == null) return

        val name = queryFileName(uri, "ebook.pdf")
        val size = queryFileSize(uri)
        val mime = contentResolver.getType(uri).orEmpty()
        val looksPdf = name.lowercase(Locale.ROOT).endsWith(".pdf") ||
                mime.equals("application/pdf", ignoreCase = true)
        if (!looksPdf) {
            AdminUi.toast(this, "Format tidak valid: hanya berkas .pdf yang diizinkan.")
            return
        }
        if (size > MAX_PDF_BYTES) {
            AdminUi.toast(this, "Ukuran PDF melebihi batas maksimal 45 MB (${formatFileSize(size)}).")
            return
        }

        val finalName = if (name.lowercase(Locale.ROOT).endsWith(".pdf")) name else "$name.pdf"
        val storageFileName = buildStoragePdfName(target.title)

        val parts = createSheet(
            title = "Mengunggah PDF",
            subtitle = target.title,
            cancelable = false,
            lockDrag = true,
            showHeaderClose = false
        )
        parts.content.addView(makeBodyText("$finalName${if (size > 0L) " (${formatFileSize(size)})" else ""}"))
        val statusTv = makeStatusText("1/2 Mengunggah berkas ke Supabase Storage (ebooks)...").apply {
            setPadding(0, dp(10), 0, dp(6))
        }
        parts.content.addView(statusTv)
        parts.content.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(color(R.color.primary))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(8)
            )
        })
        uploadProgressDialog = parts.dialog
        parts.dialog.show()
        isUploading = true

        SupabaseStorageHelper.uploadEbookPdf(
            this,
            uri,
            storageFileName,
            { publicUrl ->
                statusTv.text = "2/2 Memperbarui referensi di Cloud Firestore..."
                val nextFormat = if (target.hasPhysical) FORMAT_FISIK_EBOOK else FORMAT_EBOOK
                val updates = hashMapOf<String, Any>(
                    "pdfUrl" to publicUrl,
                    "pdfName" to finalName,
                    "pdfSizeBytes" to size,
                    "hasEbook" to true,
                    "format" to nextFormat,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                db.collection("books").document(target.id)
                    .update(updates)
                    .addOnSuccessListener {
                        isUploading = false
                        safeDismissUploadDialog()
                        AdminUi.toast(this, "PDF \"${target.title}\" berhasil diperbarui")
                    }
                    .addOnFailureListener { e ->
                        isUploading = false
                        safeDismissUploadDialog()
                        AdminUi.toast(this, "PDF terunggah, tapi gagal simpan ke Firestore: ${e.localizedMessage}")
                    }
            },
            { errorMsg ->
                isUploading = false
                safeDismissUploadDialog()
                AdminUi.toast(this, "Gagal upload PDF: $errorMsg")
            }
        )
    }

    private fun safeDismissUploadDialog() {
        if (!isFinishing && !isDestroyed) {
            uploadProgressDialog?.dismiss()
        }
        uploadProgressDialog = null
    }

    // ==================== BottomSheet Dialogs ====================

    private fun createSheet(
        title: String,
        subtitle: String = "",
        cancelable: Boolean = true,
        lockDrag: Boolean = false,
        showHeaderClose: Boolean = true,
        keepFontPadding: Boolean = true,
        maxHeightRatio: Float = 0.58f
    ): SheetParts {
        val dialog = BottomSheetDialog(this)
        dialog.setCancelable(cancelable)
        dialog.setCanceledOnTouchOutside(cancelable)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(color(R.color.surface_container_lowest))
                cornerRadii = floatArrayOf(
                    dp(22).toFloat(), dp(22).toFloat(),
                    dp(22).toFloat(), dp(22).toFloat(),
                    0f, 0f, 0f, 0f
                )
            }
            setPadding(dp(18), dp(12), dp(18), dp(18))
        }

        root.addView(View(this).apply {
            background = GradientDrawable().apply {
                setColor(color(R.color.border))
                cornerRadius = dp(4).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
        })

        val header = LinearLayout(this).apply {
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
        titleCol.addView(TextView(this).apply {
            text = title
            textSize = 16f
            setTextColor(color(R.color.on_surface))
            includeFontPadding = keepFontPadding
            applyPoppins(bold = true)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (subtitle.isNotEmpty()) {
            titleCol.addView(TextView(this).apply {
                text = subtitle
                textSize = 11.5f
                setTextColor(color(R.color.muted))
                includeFontPadding = keepFontPadding
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
                applyPoppins(bold = false)
            })
        }
        header.addView(titleCol)

        val btnClose = if (showHeaderClose) {
            MaterialButton(this).apply {
                text = "Tutup"
                textSize = 12f
                isAllCaps = false
                insetTop = 0
                insetBottom = 0
                minWidth = 0
                minimumWidth = 0
                minHeight = 0
                minimumHeight = 0
                stateListAnimator = null
                elevation = 0f
                backgroundTintList = ColorStateList.valueOf(color(android.R.color.transparent))
                setTextColor(color(R.color.primary))
                setPadding(dp(10), dp(6), dp(4), dp(6))
                applyPoppins(bold = true)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener { dialog.dismiss() }
            }.also { header.addView(it) }
        } else {
            null
        }
        root.addView(header)

        root.addView(View(this).apply {
            setBackgroundColor(color(R.color.border_soft))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(12)
            }
        })

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val maxHeight = (resources.displayMetrics.heightPixels * maxHeightRatio).toInt()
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
            addView(content)
        }
        root.addView(scroll)

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(footer)

        dialog.setContentView(root)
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
        return SheetParts(dialog, content, footer, btnClose)
    }

    private fun showCategoryFilterSheet() {
        val parts = createSheet(
            title = "Filter Kategori",
            subtitle = "Pilih kategori koleksi E-book",
            lockDrag = true,
            maxHeightRatio = 0.45f
        )
        val categories = allAvailableCategories()

        parts.content.addView(makeOptionRow("Semua Kategori", filterKategori.isEmpty()) {
            filterKategori = ""
            activeSegmentedId = if (filterStatus.isEmpty() && filterTahun == 0) {
                R.id.chipSemuaEbook
            } else {
                activeSegmentedId
            }
            applyFilters()
            parts.dialog.dismiss()
        })

        categories.forEach { cat ->
            val count = allEbooks.count { it.category.equals(cat, ignoreCase = true) }
            parts.content.addView(
                makeOptionRow("$cat ($count)", filterKategori.equals(cat, ignoreCase = true)) {
                    filterKategori = cat
                    activeSegmentedId = R.id.chipKategoriEbook
                    applyFilters()
                    parts.dialog.dismiss()
                }
            )
        }

        if (categories.isEmpty()) {
            parts.content.addView(makeBodyText("Belum ada kategori di Firestore."))
        }

        parts.dialog.show()
    }

    private fun showYearFilterSheet() {
        val parts = createSheet(
            title = "Filter Tahun Terbit",
            subtitle = "Berdasarkan data E-book terdaftar",
            lockDrag = true,
            maxHeightRatio = 0.45f
        )
        val years = allAvailableYears()

        parts.content.addView(makeOptionRow("Semua Tahun", filterTahun == 0) {
            filterTahun = 0
            activeSegmentedId = if (filterKategori.isEmpty() && filterStatus.isEmpty()) {
                R.id.chipSemuaEbook
            } else {
                activeSegmentedId
            }
            applyFilters()
            parts.dialog.dismiss()
        })

        years.forEach { yr ->
            val count = allEbooks.count { it.year == yr }
            parts.content.addView(makeOptionRow("$yr ($count)", filterTahun == yr) {
                filterTahun = yr
                activeSegmentedId = R.id.chipTahunEbook
                applyFilters()
                parts.dialog.dismiss()
            })
        }

        if (years.isEmpty()) {
            parts.content.addView(makeBodyText("Belum ada tahun terbit yang tercatat."))
        }

        parts.dialog.show()
    }

    private fun showStatusFilterSheet() {
        val parts = createSheet(
            title = "Filter Status",
            subtitle = "Saring status publikasi atau kelengkapan PDF",
            lockDrag = true,
            maxHeightRatio = 0.45f
        )
        val options = listOf(
            "" to "Semua Status",
            STATUS_TERSEDIA to "Tersedia",
            STATUS_DIPINJAM_PENUH to "Dipinjam Penuh",
            STATUS_DIARSIPKAN to "Diarsipkan",
            "TANPA_PDF" to "Belum Ada PDF"
        )
        options.forEach { (value, label) ->
            parts.content.addView(makeOptionRow(label, filterStatus == value) {
                filterStatus = value
                activeSegmentedId = if (value.isEmpty() && filterKategori.isEmpty() && filterTahun == 0) {
                    R.id.chipSemuaEbook
                } else if (value.isNotEmpty()) {
                    R.id.chipKetersediaanEbook
                } else {
                    activeSegmentedId
                }
                applyFilters()
                parts.dialog.dismiss()
            })
        }
        parts.dialog.show()
    }

    private fun showAdvancedFilterSheet() {
        val parts = createSheet(
            title = "Filter Lanjutan",
            subtitle = "Atur beberapa filter sekaligus",
            lockDrag = true
        )

        val btnKat = makeButton(
            label = "Kategori: ${filterKategori.ifEmpty { "Semua" }}",
            bgColor = R.color.surface_container,
            textColor = R.color.on_surface
        ).apply {
            setOnClickListener {
                parts.dialog.dismiss()
                activeSegmentedId = R.id.chipKategoriEbook
                showCategoryFilterSheet()
            }
        }
        val btnThn = makeButton(
            label = "Tahun: ${if (filterTahun == 0) "Semua" else filterTahun.toString()}",
            bgColor = R.color.surface_container,
            textColor = R.color.on_surface
        ).apply {
            setOnClickListener {
                parts.dialog.dismiss()
                activeSegmentedId = R.id.chipTahunEbook
                showYearFilterSheet()
            }
        }
        val btnSts = makeButton(
            label = "Status: ${
                when (filterStatus) {
                    "" -> "Semua"
                    "TANPA_PDF" -> "Belum Ada PDF"
                    else -> filterStatus
                }
            }",
            bgColor = R.color.surface_container,
            textColor = R.color.on_surface
        ).apply {
            setOnClickListener {
                parts.dialog.dismiss()
                activeSegmentedId = R.id.chipKetersediaanEbook
                showStatusFilterSheet()
            }
        }
        val btnReset = makeButton(
            label = "Reset Semua Filter",
            bgColor = R.color.error_container,
            textColor = R.color.error
        ).apply {
            setOnClickListener {
                resetAllFilters()
                parts.dialog.dismiss()
            }
        }

        listOf(btnKat, btnThn, btnSts, btnReset).forEachIndexed { idx, btn ->
            btn.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply {
                if (idx > 0) topMargin = dp(8)
            }
            parts.content.addView(btn)
        }
        parts.dialog.show()
    }

    private fun showDetailSheet(ebook: EbookItem) {
        val hasPdf = ebook.pdfUrl.isNotEmpty()
        val formatLabel = if (ebook.format == FORMAT_FISIK_EBOOK) "Fisik & E-book" else "E-book"
        val parts = createSheet(
            title = "Detail E-book",
            subtitle = "${ebook.category} • $formatLabel",
            showHeaderClose = false,
            maxHeightRatio = 0.58f
        )

        // Hero sampul + judul
        val heroRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val coverCard = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(108))
            radius = dp(12).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = color(R.color.surface_container_high)
            setCardBackgroundColor(color(R.color.surface_container))
        }
        val coverFrame = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val tvMonogram = TextView(this).apply {
            textSize = 20f
            setTextColor(color(R.color.primary))
            includeFontPadding = false
            applyPoppins(bold = true)
        }
        val fallbackBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_card_tinted)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            addView(tvMonogram)
            addView(TextView(this@EbookActivity).apply {
                text = "E-BOOK"
                textSize = 9f
                setTextColor(color(R.color.muted))
                includeFontPadding = false
                setPadding(0, dp(2), 0, 0)
                applyPoppins(bold = true)
            })
        }
        val ivCover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            contentDescription = "Sampul ${ebook.title}"
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val tvBadgePdf = TextView(this).apply {
            text = if (hasPdf) "PDF" else "NO PDF"
            textSize = 8.5f
            includeFontPadding = false
            setPadding(dp(6), dp(2), dp(6), dp(2))
            setBackgroundResource(if (hasPdf) R.drawable.bg_pill_primary else R.drawable.bg_pill_neutral)
            setTextColor(color(if (hasPdf) R.color.on_primary else R.color.on_surface_variant))
            applyPoppins(bold = true)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                setMargins(dp(5), dp(5), 0, 0)
            }
        }
        coverFrame.addView(fallbackBox)
        coverFrame.addView(ivCover)
        coverFrame.addView(tvBadgePdf)
        coverCard.addView(coverFrame)
        bindCover(ivCover, fallbackBox, tvMonogram, ebook)

        val heroText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(14)
            }
        }
        heroText.addView(TextView(this).apply {
            text = ebook.title
            textSize = 15.5f
            setTextColor(color(R.color.on_surface))
            includeFontPadding = false
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            applyPoppins(bold = true)
        })
        heroText.addView(TextView(this).apply {
            text = ebook.author
            textSize = 12.5f
            setTextColor(color(R.color.on_surface_variant))
            includeFontPadding = false
            setPadding(0, dp(4), 0, dp(8))
            applyPoppins(bold = false)
        })

        val badgeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val statusPill = TextView(this).apply {
            text = ebook.status
            textSize = 10f
            includeFontPadding = false
            setPadding(dp(10), dp(4), dp(10), dp(4))
            applyPoppins(bold = true)
        }
        applyStatusBadge(statusPill, ebook.status)

        val formatPill = TextView(this).apply {
            text = if (ebook.format == FORMAT_FISIK_EBOOK) "FISIK & E-BOOK" else "E-BOOK"
            textSize = 10f
            includeFontPadding = false
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setBackgroundResource(if (ebook.format == FORMAT_FISIK_EBOOK) R.drawable.bg_pill_lime else R.drawable.bg_pill_neutral)
            setTextColor(color(if (ebook.format == FORMAT_FISIK_EBOOK) R.color.on_tertiary_fixed else R.color.on_surface_variant))
            applyPoppins(bold = true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        }
        badgeRow.addView(statusPill)
        badgeRow.addView(formatPill)
        heroText.addView(badgeRow)

        heroRow.addView(coverCard)
        heroRow.addView(heroText)
        parts.content.addView(heroRow)

        // Ringkasan cepat
        val statCard = MaterialCardView(this).apply {
            radius = dp(12).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            setCardBackgroundColor(color(R.color.surface_container))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        val statRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(12))
        }
        val pdfSizeShort = when {
            hasPdf && ebook.pdfSizeBytes > 0L -> formatFileSize(ebook.pdfSizeBytes)
            hasPdf -> "Siap"
            else -> "Belum"
        }
        if (ebook.format == FORMAT_FISIK_EBOOK) {
            statRow.addView(buildStatCol("Stok Fisik", "${ebook.availableStock}/${ebook.totalStock}", R.color.primary))
            statRow.addView(buildVerticalDivider())
            statRow.addView(buildStatCol("Ukuran PDF", pdfSizeShort, if (hasPdf) R.color.on_surface else R.color.error))
            statRow.addView(buildVerticalDivider())
            statRow.addView(buildStatCol("Dipinjam", "${ebook.borrowCount}×", R.color.on_surface_variant))
        } else {
            statRow.addView(buildStatCol("Akses", "Digital", R.color.on_surface))
            statRow.addView(buildVerticalDivider())
            statRow.addView(buildStatCol("Ukuran PDF", pdfSizeShort, if (hasPdf) R.color.primary else R.color.error))
            statRow.addView(buildVerticalDivider())
            statRow.addView(buildStatCol("Dipinjam", "${ebook.borrowCount}×", R.color.on_surface_variant))
        }
        statCard.addView(statRow)
        parts.content.addView(statCard)

        // Kartu metadata lengkap
        val infoCard = MaterialCardView(this).apply {
            radius = dp(14).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = color(R.color.border_soft)
            setCardBackgroundColor(color(R.color.surface_container_lowest))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        val rows = mutableListOf(
            "Format" to if (ebook.format == FORMAT_FISIK_EBOOK) "Fisik & E-book" else "E-book Saja",
            "ISBN" to ebook.isbn.ifEmpty { "Belum tersedia" },
            "Penerbit" to ebook.publisher.ifEmpty { "Belum tersedia" },
            "Tahun Terbit" to if (ebook.year > 0) ebook.year.toString() else "Belum tersedia",
            "Kategori" to ebook.category,
            "Jumlah Halaman" to if (ebook.pages > 0) "${ebook.pages} halaman" else "Belum tersedia",
            "Bahasa" to ebook.language.ifEmpty { "Belum tersedia" }
        )
        if (ebook.format == FORMAT_FISIK_EBOOK) {
            rows += "Kondisi Fisik" to ebook.condition.ifEmpty { "Baik" }
            rows += "Stok Dipinjam" to "${ebook.borrowedStock} eksemplar"
        }
        rows += "Total Dipinjam" to "${ebook.borrowCount}×"

        rows.forEachIndexed { idx, (label, value) ->
            infoCol.addView(buildInfoRow(label, value))
            if (idx < rows.lastIndex) {
                infoCol.addView(View(this).apply {
                    setBackgroundColor(color(R.color.border_soft))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                })
            }
        }
        infoCard.addView(infoCol)
        parts.content.addView(infoCard)

        // Kartu berkas PDF & referensi storage
        val fileCard = MaterialCardView(this).apply {
            radius = dp(14).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = color(R.color.border_soft)
            setCardBackgroundColor(color(R.color.surface_container_lowest))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        val fileCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val fileHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fileHeader.addView(TextView(this).apply {
            text = "Berkas PDF"
            textSize = 12f
            setTextColor(color(R.color.on_surface))
            includeFontPadding = false
            applyPoppins(bold = true)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        fileHeader.addView(TextView(this).apply {
            text = if (hasPdf) "PDF Siap" else "Belum Ada"
            textSize = 10f
            includeFontPadding = false
            setPadding(dp(8), dp(3), dp(8), dp(3))
            if (hasPdf) {
                setBackgroundResource(R.drawable.bg_pill_secondary)
                setTextColor(color(R.color.primary))
            } else {
                background = GradientDrawable().apply {
                    setColor(color(R.color.error_container))
                    cornerRadius = dp(20).toFloat()
                }
                setTextColor(color(R.color.error))
            }
            applyPoppins(bold = true)
        })
        fileCol.addView(fileHeader)

        if (hasPdf) {
            val fileRows = listOf(
                "Nama File" to ebook.pdfName.ifEmpty {
                    Uri.parse(ebook.pdfUrl.substringBefore("?")).lastPathSegment ?: "ebook.pdf"
                },
                "Ukuran" to if (ebook.pdfSizeBytes > 0L) formatFileSize(ebook.pdfSizeBytes) else "Belum tercatat",
                "Lokasi Storage" to "Supabase • ${formatStorageRef(ebook)}"
            )
            fileRows.forEachIndexed { idx, (label, value) ->
                fileCol.addView(buildInfoRow(label, value).apply {
                    if (idx == 0) setPadding(0, dp(10), 0, dp(7))
                })
                if (idx < fileRows.lastIndex) {
                    fileCol.addView(View(this).apply {
                        setBackgroundColor(color(R.color.border_soft))
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                    })
                }
            }
            fileCol.addView(
                makeButton("Salin Tautan PDF", R.color.surface_container, R.color.on_surface, 38).apply {
                    textSize = 11.5f
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(38)
                    ).apply { topMargin = dp(8) }
                    setOnClickListener {
                        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("PDF URL", ebook.pdfUrl))
                        AdminUi.toast(this@EbookActivity, "Tautan PDF disalin")
                    }
                }
            )
        } else {
            fileCol.addView(TextView(this).apply {
                text = "Belum ada berkas PDF yang diunggah pada buku ini. Gunakan tombol Upload PDF di bawah untuk menambahkan file."
                textSize = 11.5f
                setTextColor(color(R.color.muted))
                setPadding(0, dp(8), 0, 0)
                setLineSpacing(dp(2).toFloat(), 1f)
                applyPoppins(bold = false)
            })
        }
        fileCard.addView(fileCol)
        parts.content.addView(fileCard)

        // Kartu sinopsis
        val synopsisCard = MaterialCardView(this).apply {
            radius = dp(14).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = color(R.color.border_soft)
            setCardBackgroundColor(color(R.color.surface_container_lowest))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        val synopsisCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        synopsisCol.addView(TextView(this).apply {
            text = "Sinopsis Buku"
            textSize = 12f
            setTextColor(color(R.color.on_surface))
            includeFontPadding = false
            applyPoppins(bold = true)
        })
        synopsisCol.addView(TextView(this).apply {
            text = ebook.synopsis.ifEmpty { "Sinopsis belum tersedia." }
            textSize = 11.5f
            setTextColor(color(if (ebook.synopsis.isNotEmpty()) R.color.on_surface_variant else R.color.muted))
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(dp(3).toFloat(), 1f)
            applyPoppins(bold = false)
        })
        synopsisCard.addView(synopsisCol)
        parts.content.addView(synopsisCard)

        // Footer tombol tetap di bawah
        parts.footer.visibility = View.VISIBLE
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        val btnEdit = makeButton("Edit Data", R.color.surface_container, R.color.on_surface, 44).apply {
            setOnClickListener {
                parts.dialog.dismiss()
                openEditEbookSheet(ebook)
            }
        }
        val btnPrimary = if (hasPdf) {
            makeButton("Pratinjau PDF", R.color.primary_container, R.color.white, 44).apply {
                setOnClickListener { openPdfExternally(ebook.pdfUrl) }
            }
        } else {
            makeButton("Upload PDF", R.color.primary_fixed, R.color.on_primary_fixed, 44).apply {
                setOnClickListener {
                    if (isUploading) {
                        AdminUi.toast(this@EbookActivity, "Tunggu unggahan sebelumnya selesai")
                        return@setOnClickListener
                    }
                    parts.dialog.dismiss()
                    pendingReplaceEbook = ebook
                    replacePdfLauncher.launch("application/pdf")
                }
            }
        }
        btnRow.addView(btnEdit, LinearLayout.LayoutParams(0, dp(44), 1f))
        btnRow.addView(btnPrimary, LinearLayout.LayoutParams(0, dp(44), 1.15f).apply { marginStart = dp(10) })
        parts.footer.addView(btnRow)

        parts.dialog.show()
    }

    private fun openPdfExternally(url: String) {
        val uri = Uri.parse(url)
        val pdfIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            startActivity(pdfIntent)
            true
        }.getOrElse {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
                true
            }.getOrDefault(false)
        }
        if (!opened) {
            AdminUi.toast(this, "Tidak ada aplikasi pembuka PDF atau browser yang tersedia")
        }
    }

    private fun showArchiveConfirmSheet(ebook: EbookItem) {
        val isArchived = ebook.status == STATUS_DIARSIPKAN
        val targetStatus = when {
            isArchived && ebook.format == FORMAT_FISIK_EBOOK && ebook.availableStock <= 0 -> STATUS_DIPINJAM_PENUH
            isArchived -> STATUS_TERSEDIA
            else -> STATUS_DIARSIPKAN
        }

        val parts = createSheet(
            title = if (isArchived) "Pulihkan E-book" else "Arsipkan E-book",
            subtitle = ebook.title,
            showHeaderClose = false
        )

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
                color(if (isArchived) R.color.secondary_container else R.color.error_container)
            )
        }
        badgeCard.addView(ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
            setImageResource(R.drawable.ic_stat_book)
            ImageViewCompat.setImageTintList(
                this,
                ContextCompat.getColorStateList(
                    this@EbookActivity,
                    if (isArchived) R.color.primary else R.color.error
                )
            )
        })
        centerCol.addView(badgeCard)

        centerCol.addView(
            TextView(this).apply {
                text = if (isArchived) "Kembalikan \"${ebook.title}\" ke katalog aktif?"
                else "Arsipkan \"${ebook.title}\"?"
                textSize = 14f
                setTextColor(color(R.color.on_surface))
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(6))
                applyPoppins(bold = true)
            }
        )

        centerCol.addView(
            TextView(this).apply {
                text = if (isArchived) {
                    "E-book ini akan diaktifkan kembali di katalog dengan status \"$targetStatus\"."
                } else {
                    "E-book ini akan disembunyikan dari katalog aktif dengan status \"Diarsipkan\". Berkas PDF tetap aman."
                }
                textSize = 12f
                setTextColor(color(R.color.muted))
                gravity = Gravity.CENTER
                setLineSpacing(dp(3).toFloat(), 1f)
                applyPoppins(bold = false)
            }
        )

        parts.content.addView(centerCol)

        parts.footer.visibility = View.VISIBLE
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }

        val btnBatal = makeButton("Batal", R.color.surface_container, R.color.on_surface, 44).apply {
            setOnClickListener { parts.dialog.dismiss() }
        }
        val btnConfirm = makeButton(
            label = if (isArchived) "Ya, Pulihkan" else "Ya, Arsipkan",
            bgColor = if (isArchived) R.color.primary else R.color.error,
            textColor = R.color.white,
            heightDp = 44
        ).apply {
            setOnClickListener {
                isEnabled = false
                btnBatal.isEnabled = false
                text = "Memproses..."
                db.collection("books").document(ebook.id)
                    .update(
                        mapOf(
                            "status" to targetStatus,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .addOnSuccessListener {
                        parts.dialog.dismiss()
                        AdminUi.toast(
                            this@EbookActivity,
                            if (isArchived) "E-book dipulihkan" else "E-book diarsipkan"
                        )
                    }
                    .addOnFailureListener { e ->
                        isEnabled = true
                        btnBatal.isEnabled = true
                        text = if (isArchived) "Ya, Pulihkan" else "Ya, Arsipkan"
                        AdminUi.toast(this@EbookActivity, "Gagal memperbarui status: ${e.localizedMessage}")
                    }
            }
        }
        row.addView(btnBatal, LinearLayout.LayoutParams(0, dp(44), 1f))
        row.addView(btnConfirm, LinearLayout.LayoutParams(0, dp(44), 1.25f).apply { marginStart = dp(10) })
        parts.footer.addView(row)
        parts.dialog.show()
    }

    // ==================== Adapter ====================

    private inner class EbookAdapter(private val items: MutableList<EbookItem>) :
        RecyclerView.Adapter<EbookAdapter.EbookViewHolder>() {

        inner class EbookViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val layoutHeader: View = view.findViewById(R.id.layoutHeaderEbook)
            val ivCover: ImageView = view.findViewById(R.id.ivCoverEbook)
            val fallbackLayout: View = view.findViewById(R.id.layoutCoverFallback)
            val tvCoverMonogram: TextView = view.findViewById(R.id.tvCoverEbook)
            val tvBadgePdf: TextView = view.findViewById(R.id.tvBadgePdf)
            val tvJudul: TextView = view.findViewById(R.id.tvJudulEbook)
            val tvStatus: TextView = view.findViewById(R.id.tvStatusEbook)
            val tvPenulis: TextView = view.findViewById(R.id.tvPenulisEbook)
            val tvMeta: TextView = view.findViewById(R.id.tvMetaEbook)
            val tvKategori: TextView = view.findViewById(R.id.tvKategoriEbook)
            val tvFormat: TextView = view.findViewById(R.id.tvFormatEbook)
            val tvUkuran: TextView = view.findViewById(R.id.tvUkuranEbook)
            val btnEdit: MaterialButton = view.findViewById(R.id.btnEditEbook)
            val btnReplace: MaterialButton = view.findViewById(R.id.btnReplacePdf)
            val btnDetail: MaterialButton = view.findViewById(R.id.btnDetailEbook)
            val btnArchive: MaterialButton = view.findViewById(R.id.btnArchiveEbook)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EbookViewHolder =
            EbookViewHolder(layoutInflater.inflate(R.layout.item_ebook, parent, false))

        override fun onBindViewHolder(holder: EbookViewHolder, position: Int) {
            val item = items[position]
            holder.tvJudul.text = item.title
            holder.tvPenulis.text = item.author

            val metaParts = mutableListOf<String>()
            if (item.publisher.isNotEmpty()) metaParts.add(item.publisher)
            if (item.year > 0) metaParts.add(item.year.toString())
            if (item.isbn.isNotEmpty()) metaParts.add("ISBN ${item.isbn}")
            holder.tvMeta.text = metaParts.joinToString(" • ").ifEmpty { "Metadata penerbit belum dilengkapi" }

            holder.tvKategori.text = item.category
            holder.tvFormat.text = if (item.format == FORMAT_FISIK_EBOOK) "FISIK & E-BOOK" else "E-BOOK"

            val hasPdf = item.pdfUrl.isNotEmpty()
            holder.tvBadgePdf.text = if (hasPdf) "PDF" else "NO PDF"
            holder.tvBadgePdf.setBackgroundResource(
                if (hasPdf) R.drawable.bg_pill_primary else R.drawable.bg_pill_neutral
            )
            holder.tvBadgePdf.setTextColor(
                color(if (hasPdf) R.color.on_primary else R.color.on_surface_variant)
            )

            holder.tvUkuran.text = when {
                hasPdf && item.pdfSizeBytes > 0L -> "✓ PDF siap • ${formatFileSize(item.pdfSizeBytes)}"
                hasPdf -> "✓ PDF siap"
                else -> "⚠ Belum ada berkas PDF"
            }
            holder.tvUkuran.setTextColor(color(if (hasPdf) R.color.primary else R.color.error))

            applyStatusBadge(holder.tvStatus, item.status)

            holder.btnReplace.text = if (hasPdf) "Ganti PDF" else "Upload PDF"

            val isArchived = item.status == STATUS_DIARSIPKAN
            holder.btnArchive.text = if (isArchived) "Pulihkan" else "Arsipkan"
            holder.btnArchive.backgroundTintList = ColorStateList.valueOf(
                color(if (isArchived) R.color.primary_fixed else R.color.error_container)
            )
            holder.btnArchive.setTextColor(
                color(if (isArchived) R.color.on_primary_fixed else R.color.error)
            )

            bindCover(holder.ivCover, holder.fallbackLayout, holder.tvCoverMonogram, item)

            val openDetail = View.OnClickListener { showDetailSheet(item) }
            holder.layoutHeader.setOnClickListener(openDetail)
            holder.btnDetail.setOnClickListener(openDetail)

            holder.btnEdit.setOnClickListener { openEditEbookSheet(item) }
            holder.btnReplace.setOnClickListener {
                if (isUploading) {
                    AdminUi.toast(this@EbookActivity, "Tunggu unggahan sebelumnya selesai")
                    return@setOnClickListener
                }
                pendingReplaceEbook = item
                replacePdfLauncher.launch("application/pdf")
            }
            holder.btnArchive.setOnClickListener { showArchiveConfirmSheet(item) }
        }

        override fun getItemCount(): Int = items.size
    }

    // ==================== Cover Loader (OkHttp + LruCache) ====================

    private fun bindCover(
        imageView: ImageView,
        fallback: View,
        monogram: TextView,
        item: EbookItem
    ) {
        monogram.text = buildMonogram(item.title)

        if (item.coverUrl.startsWith("http://") || item.coverUrl.startsWith("https://")) {
            val cacheKey = item.coverUrl
            imageView.tag = cacheKey
            val cached = coverCache.get(cacheKey)
            if (cached != null) {
                imageView.setImageBitmap(cached)
                imageView.visibility = View.VISIBLE
                fallback.visibility = View.GONE
                return
            }

            imageView.setImageDrawable(null)
            imageView.visibility = View.GONE
            fallback.visibility = View.VISIBLE

            imageExecutor.execute {
                val bmp = fetchRemoteBitmap(cacheKey, 200, 280)
                if (bmp != null) {
                    coverCache.put(cacheKey, bmp)
                    mainHandler.post {
                        if (!isFinishing && !isDestroyed && imageView.tag == cacheKey) {
                            imageView.setImageBitmap(bmp)
                            imageView.visibility = View.VISIBLE
                            fallback.visibility = View.GONE
                        }
                    }
                }
            }
            return
        }

        imageView.tag = null
        if (item.coverKey.isNotEmpty()) {
            val cleanKey = item.coverKey.substringBeforeLast('.')
            val resId = resources.getIdentifier(cleanKey, "drawable", packageName)
            if (resId != 0) {
                imageView.setImageResource(resId)
                imageView.visibility = View.VISIBLE
                fallback.visibility = View.GONE
                return
            }
        }

        imageView.setImageDrawable(null)
        imageView.visibility = View.GONE
        fallback.visibility = View.VISIBLE
    }

    private fun fetchRemoteBitmap(url: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        return runCatching {
            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                decodeSampledBitmapFromBytes(bytes, reqWidth, reqHeight)
            }
        }.getOrNull()
    }

    private fun decodeSampledBitmapFromBytes(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds, reqWidth, reqHeight)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    // ==================== Utilities & View Helpers ====================

    private fun applyStatusBadge(view: TextView, status: String) {
        view.text = status
        when (status) {
            STATUS_DIARSIPKAN -> {
                view.setBackgroundResource(R.drawable.bg_pill_neutral)
                view.setTextColor(color(R.color.on_surface_variant))
            }
            STATUS_DIPINJAM_PENUH -> {
                view.background = GradientDrawable().apply {
                    setColor(color(R.color.error_container))
                    cornerRadius = dp(20).toFloat()
                }
                view.setTextColor(color(R.color.error))
            }
            else -> {
                view.setBackgroundResource(R.drawable.bg_pill_lime)
                view.setTextColor(color(R.color.on_tertiary_fixed))
            }
        }
    }

    private fun buildStatCol(label: String, value: String, valueColorRes: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@EbookActivity).apply {
                text = label
                textSize = 10f
                setTextColor(color(R.color.muted))
                gravity = Gravity.CENTER
                includeFontPadding = false
                applyPoppins(bold = false)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            })
            addView(TextView(this@EbookActivity).apply {
                text = value
                textSize = 14.5f
                setTextColor(color(valueColorRes))
                gravity = Gravity.CENTER
                includeFontPadding = false
                applyPoppins(bold = true)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(3) }
            })
        }
    }

    private fun buildVerticalDivider(): View {
        return View(this).apply {
            setBackgroundColor(color(R.color.border))
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(30)).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
        }
    }

    private fun buildInfoRow(label: String, value: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, dp(9), 0, dp(9))
            addView(TextView(this@EbookActivity).apply {
                text = label
                textSize = 11.5f
                setTextColor(color(R.color.muted))
                includeFontPadding = false
                applyPoppins(bold = false)
                layoutParams = LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            addView(TextView(this@EbookActivity).apply {
                text = value
                textSize = 11.5f
                setTextColor(color(R.color.on_surface))
                gravity = Gravity.END
                includeFontPadding = false
                applyPoppins(bold = true)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(8)
                }
            })
        }
    }

    private fun makeOptionRow(label: String, selected: Boolean, onClick: () -> Unit): View {
        val outValue = TypedValue()
        val card = MaterialCardView(this).apply {
            radius = dp(12).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = color(if (selected) R.color.primary else R.color.border_soft)
            setCardBackgroundColor(color(R.color.surface_container_lowest))
            isClickable = true
            isFocusable = true
            if (theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true) &&
                outValue.resourceId != 0
            ) {
                foreground = ContextCompat.getDrawable(this@EbookActivity, outValue.resourceId)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { onClick() }
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        row.addView(
            TextView(this).apply {
                text = label
                textSize = 12.5f
                setTextColor(color(if (selected) R.color.primary else R.color.on_surface))
                applyPoppins(bold = selected)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        if (selected) {
            row.addView(
                TextView(this).apply {
                    text = "Aktif"
                    textSize = 10.5f
                    setTextColor(color(R.color.primary))
                    applyPoppins(bold = true)
                }
            )
        }
        card.addView(row)
        return card
    }

    private fun makeBodyText(textValue: String): TextView {
        return TextView(this).apply {
            text = textValue
            textSize = 12f
            setTextColor(color(R.color.on_surface_variant))
            applyPoppins(bold = false)
            setPadding(0, dp(2), 0, dp(2))
        }
    }

    private fun makeStatusText(textValue: String): TextView {
        return TextView(this).apply {
            text = textValue
            textSize = 11f
            setTextColor(color(R.color.primary))
            applyPoppins(bold = true)
        }
    }

    private fun makeButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        heightDp: Int = 42
    ): MaterialButton {
        return MaterialButton(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            insetTop = 0
            insetBottom = 0
            stateListAnimator = null
            elevation = 0f
            cornerRadius = dp(12)
            backgroundTintList = ColorStateList.valueOf(color(bgColor))
            setTextColor(color(textColor))
            applyPoppins(bold = true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(heightDp)
            )
        }
    }

    private fun TextView.applyPoppins(bold: Boolean) {
        val style = if (bold) Typeface.BOLD else Typeface.NORMAL
        val base = poppinsTypeface
        if (base != null) {
            setTypeface(base, style)
        } else {
            setTypeface(typeface, style)
        }
    }

    private fun queryFileName(uri: Uri, fallback: String): String {
        var name = fallback
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst() && !c.isNull(idx)) {
                    name = c.getString(idx).orEmpty().ifEmpty { fallback }
                }
            }
        }
        return name
    }

    private fun queryFileSize(uri: Uri): Long {
        var size = 0L
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && c.moveToFirst() && !c.isNull(idx)) {
                    size = c.getLong(idx)
                }
            }
        }
        return size.coerceAtLeast(0L)
    }

    private fun formatFileSize(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
            bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }

    private fun formatStorageRef(item: EbookItem): String {
        val cleanUrl = item.pdfUrl.substringBefore("?")
        val afterPublic = cleanUrl.substringAfter("/object/public/", "")
        if (afterPublic.isNotEmpty()) return afterPublic
        val afterBucket = cleanUrl.substringAfter("/ebooks/", "")
        if (afterBucket.isNotEmpty()) return "ebooks/$afterBucket"
        if (item.pdfName.isNotEmpty()) return "ebooks/${item.pdfName}"
        return Uri.parse(cleanUrl).lastPathSegment?.takeIf { it.isNotEmpty() } ?: "ebooks/file.pdf"
    }

    private fun buildStoragePdfName(title: String): String {
        val slug = slugify(title).ifEmpty { "ebook" }
        return "ebook_${System.currentTimeMillis()}_$slug.pdf"
    }

    private fun slugify(raw: String): String {
        val normalized = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return normalized
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(36)
    }

    private fun buildMonogram(title: String): String {
        val words = title.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            words.size >= 2 -> "${words[0].first()}${words[1].first()}".uppercase(Locale.ROOT)
            words.size == 1 -> words[0].take(2).uppercase(Locale.ROOT)
            else -> "EB"
        }
    }

    private fun ellipsizeShort(text: String, maxLen: Int): String {
        return if (text.length <= maxLen) text else text.take(maxLen - 1) + "…"
    }

    private fun color(resId: Int): Int = ContextCompat.getColor(this, resId)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}