package com.example.libspacelibrary.catalog

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.libspacelibrary.LocalLibraryStore
import com.example.libspacelibrary.R
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.UserSession
import com.example.libspacelibrary.auth.LoginActivity
import com.example.libspacelibrary.detail.BookDetailActivity
import com.example.libspacelibrary.notification.NotificationsActivity
import com.example.libspacelibrary.profile.ProfileActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import java.util.Locale

class CatalogActivity : AppCompatActivity() {

    private data class LiveCatalogItem(
        val id: String,
        val title: String,
        val author: String,
        val isbn: String,
        val category: String,
        val hasPhysical: Boolean,
        val hasEbook: Boolean,
        val totalStock: Long,
        val availableStock: Long,
        val borrowCount: Long,
        val rating: Double,
        val reviewCount: Int,
        val coverUrl: String,
        val pdfUrl: String,
        val addedAt: Long,
        val updatedAt: Long,
        val fallbackCoverResId: Int
    ) {
        fun toBook(physicalAvailableLocal: Boolean): Book {
            val formats = mutableListOf<String>()
            val availableFormats = mutableListOf<String>()

            if (hasPhysical) {
                formats.add("Fisik")
                val stockOk = availableStock > 0L || totalStock <= 0L
                if (stockOk && physicalAvailableLocal) {
                    availableFormats.add("Fisik")
                }
            }
            if (hasEbook) {
                formats.add("E-book")
                availableFormats.add("E-book")
            }
            if (formats.isEmpty()) {
                formats.add("Fisik")
            }

            return Book(
                id = id,
                title = title,
                author = author,
                isbn = isbn,
                category = category.ifBlank { "Lainnya" },
                formats = formats,
                availableFormats = availableFormats,
                coverResId = fallbackCoverResId,
                addedAt = addedAt,
                rating = rating,
                reviewCount = reviewCount,
                borrowCount = borrowCount.toInt(),
                coverUrl = coverUrl,
                pdfUrl = pdfUrl
            )
        }
    }

    private lateinit var bookAdapter: BookAdapter
    private lateinit var rvBooks: RecyclerView
    private lateinit var etSearch: EditText

    private lateinit var tvResultCount: TextView

    private lateinit var btnSort: MaterialButton
    private lateinit var btnFilter: MaterialButton
    private lateinit var btnCategoryDropdown: MaterialButton
    private lateinit var btnStatusDropdown: MaterialButton

    private lateinit var tabFormatAll: MaterialButton
    private lateinit var tabFormatPhysical: MaterialButton
    private lateinit var tabFormatEbook: MaterialButton

    private lateinit var scrollCatalog: NestedScrollView

    private lateinit var categoryGroup: ChipGroup
    private lateinit var formatGroup: ChipGroup
    private lateinit var statusGroup: ChipGroup

    private val firestore by lazy { FirebaseFirestore.getInstance() }
    private var booksListener: ListenerRegistration? = null
    private var ebooksListener: ListenerRegistration? = null
    private var reviewsListener: ListenerRegistration? = null

    private var rawBooksDocs: List<DocumentSnapshot> = emptyList()
    private var rawEbooksDocs: List<DocumentSnapshot> = emptyList()
    private var reviewStatsByBookId: Map<String, Pair<Double, Int>> = emptyMap()
    private var booksLoaded = false
    private var ebooksLoaded = false
    private var booksPermissionDenied = false

    private var allBooks: List<Book> = emptyList()
    private var currentSort = "Terbaru"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_catalog)

        setupViews()
        setupRecyclerView()
        setupSearch()
        setupFilterChips()
        setupFormatTabs()
        setupDropdownFilters()
        setupSorting()
        setupFilterButton()
        setupHeaderActions()
        setupBottomNavigation()

        tvResultCount.text = "Memuat koleksi dari database..."
    }

    override fun onStart() {
        super.onStart()
        startRealtimeListeners()
    }

    override fun onStop() {
        stopRealtimeListeners()
        bookAdapter.clearPendingCalls()
        super.onStop()
    }

    override fun onDestroy() {
        stopRealtimeListeners()
        bookAdapter.clearPendingCalls()
        super.onDestroy()
    }

    private fun setupViews() {
        rvBooks = findViewById(R.id.rvBooks)
        etSearch = findViewById(R.id.etSearch)
        tvResultCount = findViewById(R.id.tvResultCount)
        btnSort = findViewById(R.id.btnSort)
        btnFilter = findViewById(R.id.btnFilter)
        btnCategoryDropdown = findViewById(R.id.btnCategoryDropdown)
        btnStatusDropdown = findViewById(R.id.btnStatusDropdown)
        tabFormatAll = findViewById(R.id.tabFormatAll)
        tabFormatPhysical = findViewById(R.id.tabFormatPhysical)
        tabFormatEbook = findViewById(R.id.tabFormatEbook)
        scrollCatalog = findViewById(R.id.scrollCatalog)
        categoryGroup = findViewById(R.id.chipGroupCategory)
        formatGroup = findViewById(R.id.chipGroupFormat)
        statusGroup = findViewById(R.id.chipGroupStatus)
    }

    private fun setupRecyclerView() {
        bookAdapter = BookAdapter { book ->
            val intent = Intent(this, BookDetailActivity::class.java).apply {
                putExtra(BookDetailActivity.EXTRA_BOOK_ID, book.id)
                putExtra(BookDetailActivity.EXTRA_TITLE, book.title)
                putExtra(BookDetailActivity.EXTRA_AUTHOR, book.author)
                putExtra(BookDetailActivity.EXTRA_ISBN, book.isbn)
                putExtra(BookDetailActivity.EXTRA_CATEGORY, book.category)
                putStringArrayListExtra(BookDetailActivity.EXTRA_FORMATS, ArrayList(book.formats))
                putStringArrayListExtra(
                    BookDetailActivity.EXTRA_AVAILABLE_FORMATS,
                    ArrayList(book.availableFormats)
                )
                putExtra(BookDetailActivity.EXTRA_COVER, book.coverResId)
                putExtra(BookDetailActivity.EXTRA_RATING, book.rating)
                putExtra(BookDetailActivity.EXTRA_REVIEW_COUNT, book.reviewCount)
            }
            startActivity(intent)
        }

        rvBooks.apply {
            layoutManager = GridLayoutManager(this@CatalogActivity, 2)
            adapter = bookAdapter
            setHasFixedSize(false)
        }
    }

    // ================= REALTIME FIRESTORE =================

    private fun startRealtimeListeners() {
        stopRealtimeListeners()

        booksListener = firestore.collection("books")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener

                if (error != null) {
                    val denied = error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    booksPermissionDenied = denied
                    booksLoaded = true
                    if (denied) rawBooksDocs = emptyList()
                    rebuildCatalogFromFirestore()
                    return@addSnapshotListener
                }

                booksPermissionDenied = false
                rawBooksDocs = snapshot?.documents.orEmpty()
                booksLoaded = true
                rebuildCatalogFromFirestore()
            }

        ebooksListener = firestore.collection("ebooks")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener

                if (error != null) {
                    if (error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        rawEbooksDocs = emptyList()
                    }
                    ebooksLoaded = true
                    rebuildCatalogFromFirestore()
                    return@addSnapshotListener
                }

                rawEbooksDocs = snapshot?.documents.orEmpty()
                ebooksLoaded = true
                rebuildCatalogFromFirestore()
            }

        reviewsListener = firestore.collection("reviews")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) return@addSnapshotListener

                val grouped = snapshot?.documents.orEmpty()
                    .mapNotNull { doc ->
                        val bookId = doc.getString("bookId")?.trim().orEmpty()
                        val rating = (doc.get("rating") as? Number)?.toDouble()
                        if (bookId.isBlank() || rating == null) null else bookId to rating
                    }
                    .groupBy({ it.first }, { it.second })

                reviewStatsByBookId = grouped.mapValues { (_, ratings) ->
                    ratings.average() to ratings.size
                }
                rebuildCatalogFromFirestore()
            }
    }

    private fun stopRealtimeListeners() {
        booksListener?.remove()
        booksListener = null
        ebooksListener?.remove()
        ebooksListener = null
        reviewsListener?.remove()
        reviewsListener = null
    }

    private fun rebuildCatalogFromFirestore() {
        val byId = LinkedHashMap<String, LiveCatalogItem>()

        rawBooksDocs.forEach { doc ->
            val item = parseBookDoc(doc, fromEbooksCollection = false) ?: return@forEach
            byId[item.id] = item
        }

        rawEbooksDocs.forEach { doc ->
            val ebookItem = parseBookDoc(doc, fromEbooksCollection = true) ?: return@forEach
            val linkedId = readString(doc, "bookId", "book_id").ifBlank { ebookItem.id }
            val existing = byId[linkedId]

            if (existing != null) {
                byId[linkedId] = existing.copy(
                    hasEbook = true,
                    pdfUrl = existing.pdfUrl.ifBlank { ebookItem.pdfUrl },
                    coverUrl = existing.coverUrl.ifBlank { ebookItem.coverUrl },
                    borrowCount = maxOf(existing.borrowCount, ebookItem.borrowCount),
                    rating = if (existing.rating > 0.0) existing.rating else ebookItem.rating,
                    reviewCount = maxOf(existing.reviewCount, ebookItem.reviewCount),
                    updatedAt = maxOf(existing.updatedAt, ebookItem.updatedAt)
                )
            } else {
                byId[ebookItem.id] = ebookItem
            }
        }

        allBooks = byId.values.map { item ->
            val localOk = LocalLibraryStore.isPhysicalAvailable(this, item.id)
            val reviewStats = reviewStatsByBookId[item.id]
            val mergedItem = if (reviewStats != null && reviewStats.second > 0) {
                item.copy(rating = reviewStats.first, reviewCount = reviewStats.second)
            } else {
                item
            }
            mergedItem.toBook(physicalAvailableLocal = localOk)
        }

        applyFilters()
    }

    private fun parseBookDoc(
        doc: DocumentSnapshot,
        fromEbooksCollection: Boolean
    ): LiveCatalogItem? {
        val status = readString(doc, "status").uppercase(Locale.ROOT)
        if (isHiddenStatus(status)) return null

        val title = readString(doc, "title", "judul").trim()
        if (title.isBlank()) return null

        val author = readString(doc, "author", "penulis").ifBlank { "Penulis tidak diketahui" }
        val isbn = readString(doc, "isbn")
        val category = readString(doc, "category", "kategori").trim()
        val rawFormat = readString(doc, "format", "tipe", "type").uppercase(Locale.ROOT)
        val pdfUrl = readString(doc, "pdfUrl", "ebookUrl", "fileUrl")
        val coverUrl = readString(doc, "coverUrl", "cover_url", "imageUrl", "thumbnailUrl")

        val hasEbook = fromEbooksCollection ||
                readBoolean(doc, "hasEbook") ||
                rawFormat.contains("EBOOK") ||
                rawFormat.contains("E-BOOK") ||
                rawFormat.contains("DIGITAL") ||
                pdfUrl.isNotBlank()

        val hasPhysical = if (fromEbooksCollection) {
            readBoolean(doc, "hasPhysical") || rawFormat.contains("FISIK")
        } else {
            readBoolean(doc, "hasPhysical") ||
                    rawFormat.contains("FISIK") ||
                    (!hasEbook && rawFormat.isBlank())
        }

        val totalStock = readOptionalLong(doc, "totalStock", "stock", "stok") ?: 0L
        val availableStock = readOptionalLong(doc, "availableStock", "available", "stokTersedia")
            ?: totalStock
        val borrowCount = readOptionalLong(doc, "borrowCount", "totalBorrowed", "pinjamCount") ?: 0L
        val rating = readDouble(doc, "rating", "avgRating", "averageRating")
        val reviewCount = (readOptionalLong(doc, "reviewCount", "totalReviews", "ratingCount") ?: 0L)
            .toInt()

        val addedAt = readTimestampMillis(doc, "createdAt", "addedAt")
        val updatedAt = readTimestampMillis(doc, "updatedAt").takeIf { it > 0L } ?: addedAt

        return LiveCatalogItem(
            id = doc.id,
            title = title,
            author = author,
            isbn = isbn,
            category = category,
            hasPhysical = hasPhysical,
            hasEbook = hasEbook,
            totalStock = totalStock.coerceAtLeast(0L),
            availableStock = availableStock.coerceAtLeast(0L),
            borrowCount = borrowCount.coerceAtLeast(0L),
            rating = rating.coerceIn(0.0, 5.0),
            reviewCount = reviewCount.coerceAtLeast(0),
            coverUrl = coverUrl,
            pdfUrl = pdfUrl,
            addedAt = addedAt,
            updatedAt = updatedAt,
            fallbackCoverResId = resolveFallbackCover(title)
        )
    }

    private fun isHiddenStatus(status: String): Boolean {
        return status == "ARCHIVED" ||
                status == "DIARSIPKAN" ||
                status == "DELETED" ||
                status == "DIHAPUS" ||
                status == "HIDDEN" ||
                status == "NONAKTIF" ||
                status == "INACTIVE" ||
                status == "DRAFT"
    }

    private fun resolveFallbackCover(title: String): Int {
        val normalized = title.lowercase(Locale.ROOT)
        return when {
            normalized.contains("cantik itu luka") -> R.drawable.cover_cantik_itu_luka
            normalized.contains("laut bercerita") -> R.drawable.cover_laut_bercerita
            normalized.contains("pulang") -> R.drawable.cover_pulang
            normalized.contains("ronggeng") -> R.drawable.cover_ronggeng_dukuh_paruk
            else -> R.drawable.ic_catalog
        }
    }

    private fun readString(doc: DocumentSnapshot, vararg keys: String): String {
        for (key in keys) {
            val value = doc.get(key)
            if (value != null) {
                val text = value.toString().trim()
                if (text.isNotEmpty() && text != "null") return text
            }
        }
        return ""
    }

    private fun readBoolean(doc: DocumentSnapshot, key: String): Boolean {
        return when (val value = doc.get(key)) {
            is Boolean -> value
            is String -> value.equals("true", ignoreCase = true)
            is Number -> value.toInt() != 0
            else -> false
        }
    }

    private fun readOptionalLong(doc: DocumentSnapshot, vararg keys: String): Long? {
        for (key in keys) {
            when (val value = doc.get(key)) {
                is Number -> return value.toLong()
                is String -> value.trim().toLongOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun readDouble(doc: DocumentSnapshot, vararg keys: String): Double {
        for (key in keys) {
            when (val value = doc.get(key)) {
                is Number -> return value.toDouble()
                is String -> value.trim().replace(",", ".").toDoubleOrNull()?.let { return it }
            }
        }
        return 0.0
    }

    private fun readTimestampMillis(doc: DocumentSnapshot, vararg keys: String): Long {
        for (key in keys) {
            when (val value = doc.get(key)) {
                is Timestamp -> return value.toDate().time
                is Number -> return value.toLong()
                is String -> value.trim().toLongOrNull()?.let { return it }
            }
        }
        return 0L
    }

    // ================= SEARCH & FILTER =================

    private fun setupSearch() {
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun setupFilterChips() {
        configureChipGroup(categoryGroup)
        configureChipGroup(formatGroup)
        configureChipGroup(statusGroup)
    }

    private fun setupFormatTabs() {
        val tabs = listOf(
            tabFormatAll to R.id.chipFormatAll,
            tabFormatPhysical to R.id.chipPhysical,
            tabFormatEbook to R.id.chipEbook
        )

        fun renderActiveTab(activeButton: MaterialButton) {
            val primary = getColor(R.color.primary_container)
            val muted = getColor(R.color.muted)
            val surfaceLowest = getColor(R.color.surface_container_lowest)

            tabs.forEach { (button, _) ->
                if (button == activeButton) {
                    button.backgroundTintList = ColorStateList.valueOf(surfaceLowest)
                    button.setTextColor(primary)
                } else {
                    button.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
                    button.setTextColor(muted)
                }
            }
        }

        tabs.forEach { (button, chipId) ->
            button.setOnClickListener {
                formatGroup.check(chipId)
                renderActiveTab(button)
            }
        }

        renderActiveTab(tabFormatAll)
    }

    private fun setupDropdownFilters() {
        val categories = listOf(
            "Semua" to R.id.chipAll,
            "Pendidikan" to R.id.chipEducation,
            "Teknologi" to R.id.chipTechnology,
            "Fiksi" to R.id.chipFiction,
            "Sejarah" to R.id.chipHistory,
            "Sains" to R.id.chipScience,
            "Lainnya" to R.id.chipOthers
        )

        btnCategoryDropdown.setOnClickListener {
            val popup = PopupMenu(this, btnCategoryDropdown)
            categories.forEach { (label, _) -> popup.menu.add(label) }
            popup.setOnMenuItemClickListener { item ->
                val match = categories.firstOrNull { it.first == item.title.toString() }
                if (match != null) {
                    categoryGroup.check(match.second)
                    btnCategoryDropdown.text = "Kategori: ${match.first}  ▾"
                }
                true
            }
            popup.show()
        }

        val statuses = listOf(
            "Semua" to R.id.chipStatusAll,
            "Tersedia" to R.id.chipAvailable,
            "Sedang Dipinjam" to R.id.chipBorrowed
        )

        btnStatusDropdown.setOnClickListener {
            val popup = PopupMenu(this, btnStatusDropdown)
            statuses.forEach { (label, _) -> popup.menu.add(label) }
            popup.setOnMenuItemClickListener { item ->
                val match = statuses.firstOrNull { it.first == item.title.toString() }
                if (match != null) {
                    statusGroup.check(match.second)
                    btnStatusDropdown.text = "Status: ${match.first}  ▾"
                }
                true
            }
            popup.show()
        }
    }

    private fun configureChipGroup(group: ChipGroup) {
        group.setOnCheckedChangeListener { changedGroup, _ ->
            updateChipAppearance(changedGroup)
            applyFilters()
        }
        updateChipAppearance(group)
    }

    private fun updateChipAppearance(group: ChipGroup) {
        val primary = getColor(R.color.primary_container)
        val surfaceLowest = getColor(R.color.surface_container_lowest)
        val borderSoft = getColor(R.color.border_soft)

        for (i in 0 until group.childCount) {
            val chip = group.getChildAt(i) as? Chip ?: continue
            if (chip.isChecked) {
                chip.chipBackgroundColor = ColorStateList.valueOf(primary)
                chip.setTextColor(surfaceLowest)
                chip.chipStrokeColor = ColorStateList.valueOf(primary)
                chip.chipStrokeWidth = 0f
            } else {
                chip.chipBackgroundColor = ColorStateList.valueOf(surfaceLowest)
                chip.setTextColor(primary)
                chip.chipStrokeColor = ColorStateList.valueOf(borderSoft)
                chip.chipStrokeWidth = dp(1f)
            }
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun applyFilters() {
        val keyword = etSearch.text.toString().trim()
        val selectedCategory = getSelectedChipText(categoryGroup)
        val selectedFormat = getSelectedChipText(formatGroup)
        val selectedStatus = getSelectedChipText(statusGroup)

        val filteredBooks = allBooks.filter { book ->
            val matchesSearch =
                keyword.isEmpty() ||
                        book.title.contains(keyword, true) ||
                        book.author.contains(keyword, true) ||
                        book.isbn.contains(keyword, true)

            val matchesCategory =
                selectedCategory == "Semua" ||
                        book.category.equals(selectedCategory, ignoreCase = true)

            val matchesFormat =
                selectedFormat == "Semua" ||
                        book.formats.any { it.equals(selectedFormat, ignoreCase = true) }

            val matchesStatus = when (selectedStatus) {
                "Tersedia" -> book.availableFormats.isNotEmpty()
                "Sedang Dipinjam" -> book.availableFormats.isEmpty()
                else -> true
            }

            matchesSearch && matchesCategory && matchesFormat && matchesStatus
        }

        val sortedBooks = when (currentSort) {
            "Terbaru" -> filteredBooks.sortedWith(
                compareByDescending<Book> { it.addedAt }
                    .thenBy { it.title.lowercase(Locale.getDefault()) }
            )
            "Terpopuler" -> filteredBooks.sortedWith(
                compareByDescending<Book> { it.borrowCount }
                    .thenBy { it.title.lowercase(Locale.getDefault()) }
            )
            "Judul A–Z" -> filteredBooks.sortedBy { it.title.lowercase(Locale.getDefault()) }
            "Judul Z–A" -> filteredBooks.sortedByDescending { it.title.lowercase(Locale.getDefault()) }
            else -> filteredBooks
        }

        bookAdapter.submitList(sortedBooks)
        updateResultCount(sortedBooks.size)
    }

    private fun getSelectedChipText(group: ChipGroup): String {
        val selectedId = group.checkedChipId
        if (selectedId == View.NO_ID) return "Semua"
        return findViewById<Chip>(selectedId).text.toString()
    }

    private fun updateResultCount(total: Int) {
        tvResultCount.text = when {
            !booksLoaded && !ebooksLoaded -> "Memuat koleksi dari database..."
            booksPermissionDenied -> "Akses baca koleksi books belum diizinkan."
            allBooks.isEmpty() -> "Belum ada koleksi buku aktif."
            total == 0 -> "Tidak ada buku yang cocok"
            else -> "Menampilkan $total dari ${allBooks.size} buku"
        }
    }

    private fun setupSorting() {
        btnSort.setOnClickListener {
            val popupMenu = PopupMenu(this, btnSort)
            popupMenu.menu.add("Terbaru")
            popupMenu.menu.add("Terpopuler")
            popupMenu.menu.add("Judul A–Z")
            popupMenu.menu.add("Judul Z–A")

            popupMenu.setOnMenuItemClickListener { item ->
                currentSort = item.title.toString()
                btnSort.text = "$currentSort  ▾"
                applyFilters()
                true
            }
            popupMenu.show()
        }
    }

    private fun setupFilterButton() {
        btnFilter.setOnClickListener {
            resetAllFilters()
        }
    }

    private fun resetAllFilters() {
        etSearch.text.clear()
        categoryGroup.check(R.id.chipAll)
        statusGroup.check(R.id.chipStatusAll)
        tabFormatAll.performClick()
        btnCategoryDropdown.text = "Kategori: Semua  ▾"
        btnStatusDropdown.text = "Status: Semua  ▾"
        currentSort = "Terbaru"
        btnSort.text = "Terbaru  ▾"
        applyFilters()

        Toast.makeText(this, "Semua filter berhasil direset", Toast.LENGTH_SHORT).show()
    }

    private fun setupHeaderActions() {
        findViewById<View>(R.id.btnNotifications).setOnClickListener {
            val target = if (UserSession.isLoggedIn(this)) {
                NotificationsActivity::class.java
            } else {
                LoginActivity::class.java
            }
            startActivity(Intent(this, target))
        }

        findViewById<View>(R.id.btnProfile).setOnClickListener {
            val target = if (UserSession.isLoggedIn(this)) {
                ProfileActivity::class.java
            } else {
                LoginActivity::class.java
            }
            startActivity(Intent(this, target))
        }
    }

    private fun setupBottomNavigation() {
        UserNavigation.bindBottom(this, "catalog")
    }
}