package com.example.libspacelibrary

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.LruCache
import android.view.View
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.libspacelibrary.auth.LoginActivity
import com.example.libspacelibrary.borrowing.BorrowingActivity
import com.example.libspacelibrary.catalog.Book
import com.example.libspacelibrary.catalog.CatalogActivity
import com.example.libspacelibrary.detail.BookDetailActivity
import com.example.libspacelibrary.notification.NotificationsActivity
import com.example.libspacelibrary.petugas.PetugasDashboardActivity as PetugasMainActivity
import com.example.libspacelibrary.petugas.PetugasProfileActivity
import com.example.libspacelibrary.profile.ProfileActivity
import com.example.libspacelibrary.user.UserDashboardActivity
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class landing_page : AppCompatActivity() {

    private data class LiveBookItem(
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
        fun toBook(): Book {
            val formats = mutableListOf<String>()
            val availableFormats = mutableListOf<String>()

            if (hasPhysical) {
                formats.add("Fisik")
                if (availableStock > 0L || totalStock <= 0L) {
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
                category = category,
                formats = formats,
                availableFormats = availableFormats,
                coverResId = fallbackCoverResId,
                addedAt = addedAt
            )
        }
    }

    private data class PopularCardViews(
        val card: View,
        val ivCover: ImageView,
        val cardRating: View,
        val tvRating: TextView,
        val tvBadge: TextView,
        val tvTitle: TextView,
        val tvAuthor: TextView,
        val tvMeta: TextView,
        val btnDetail: View
    )

    private lateinit var scrollContent: ScrollView
    private lateinit var tvStatTotalBooks: TextView
    private lateinit var tvStatTotalMembers: TextView
    private lateinit var tvStatTotalLoans: TextView
    private lateinit var tvStatTotalEbooks: TextView
    private lateinit var tvStatsStatus: TextView
    private lateinit var cardPopularStatus: View
    private lateinit var tvPopularStatus: TextView
    private lateinit var layoutPopularContent: View
    private lateinit var rowPopular2: View
    private lateinit var popularCards: List<PopularCardViews>

    private var viewsReady = false

    private val firestore by lazy { FirebaseFirestore.getInstance() }
    private var booksListener: ListenerRegistration? = null
    private var ebooksListener: ListenerRegistration? = null
    private var publicStatsListener: ListenerRegistration? = null

    private var rawBooksDocs: List<DocumentSnapshot> = emptyList()
    private var rawEbooksDocs: List<DocumentSnapshot> = emptyList()
    private var booksLoaded = false
    private var ebooksLoaded = false
    private var booksPermissionDenied = false
    private var booksErrorMessage: String? = null

    private var publicTotalMembers: Long? = null
    private var publicTotalLoans: Long? = null
    private var publicStatsLoaded = false

    private val idNumberFormat: NumberFormat by lazy {
        NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID"))
    }

    private val httpClient = OkHttpClient()
    private val activeCoverCalls = ConcurrentHashMap<ImageView, Call>()
    private val coverCache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Cek dua-duanya: UserSession maupun FirebaseAuth.
        // Selama masih login (Admin, Petugas, maupun Pengguna), langsung masuk ke dashboard sesuai role.
        val firebaseUser = FirebaseAuth.getInstance().currentUser
        if (UserSession.isLoggedIn(this) || firebaseUser != null) {
            val target = dashboardTargetForRole()
            startActivity(
                Intent(this, target).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
            )
            finish()
            return
        }

        setContentView(R.layout.landing_page)
        initializeViews()
        setupHeroButtons()
        setupPopularHeader()
        setupHeader()
        setupBottomNavigation()
        viewsReady = true
    }

    override fun onStart() {
        super.onStart()
        if (viewsReady) {
            startRealtimeListeners()
        }
    }

    override fun onStop() {
        stopRealtimeListeners()
        cancelAllCoverCalls()
        super.onStop()
    }

    override fun onDestroy() {
        stopRealtimeListeners()
        cancelAllCoverCalls()
        super.onDestroy()
    }

    // =========================================
    // INIT VIEWS
    // =========================================

    private fun initializeViews() {
        scrollContent = findViewById(R.id.scrollContent)
        tvStatTotalBooks = findViewById(R.id.tvStatTotalBooks)
        tvStatTotalMembers = findViewById(R.id.tvStatTotalMembers)
        tvStatTotalLoans = findViewById(R.id.tvStatTotalLoans)
        tvStatTotalEbooks = findViewById(R.id.tvStatTotalEbooks)
        tvStatsStatus = findViewById(R.id.tvStatsStatus)
        cardPopularStatus = findViewById(R.id.cardPopularStatus)
        tvPopularStatus = findViewById(R.id.tvPopularStatus)
        layoutPopularContent = findViewById(R.id.layoutPopularContent)
        rowPopular2 = findViewById(R.id.rowPopular2)

        popularCards = listOf(
            PopularCardViews(
                card = findViewById(R.id.cardPopular1),
                ivCover = findViewById(R.id.ivPopularCover1),
                cardRating = findViewById(R.id.cardPopularRating1),
                tvRating = findViewById(R.id.tvPopularRating1),
                tvBadge = findViewById(R.id.tvPopularBadge1),
                tvTitle = findViewById(R.id.tvPopularTitle1),
                tvAuthor = findViewById(R.id.tvPopularAuthor1),
                tvMeta = findViewById(R.id.tvPopularMeta1),
                btnDetail = findViewById(R.id.btnDetailLaskar)
            ),
            PopularCardViews(
                card = findViewById(R.id.cardPopular2),
                ivCover = findViewById(R.id.ivPopularCover2),
                cardRating = findViewById(R.id.cardPopularRating2),
                tvRating = findViewById(R.id.tvPopularRating2),
                tvBadge = findViewById(R.id.tvPopularBadge2),
                tvTitle = findViewById(R.id.tvPopularTitle2),
                tvAuthor = findViewById(R.id.tvPopularAuthor2),
                tvMeta = findViewById(R.id.tvPopularMeta2),
                btnDetail = findViewById(R.id.btnDetailFilosofi)
            ),
            PopularCardViews(
                card = findViewById(R.id.cardPopular3),
                ivCover = findViewById(R.id.ivPopularCover3),
                cardRating = findViewById(R.id.cardPopularRating3),
                tvRating = findViewById(R.id.tvPopularRating3),
                tvBadge = findViewById(R.id.tvPopularBadge3),
                tvTitle = findViewById(R.id.tvPopularTitle3),
                tvAuthor = findViewById(R.id.tvPopularAuthor3),
                tvMeta = findViewById(R.id.tvPopularMeta3),
                btnDetail = findViewById(R.id.btnDetailBumi)
            ),
            PopularCardViews(
                card = findViewById(R.id.cardPopular4),
                ivCover = findViewById(R.id.ivPopularCover4),
                cardRating = findViewById(R.id.cardPopularRating4),
                tvRating = findViewById(R.id.tvPopularRating4),
                tvBadge = findViewById(R.id.tvPopularBadge4),
                tvTitle = findViewById(R.id.tvPopularTitle4),
                tvAuthor = findViewById(R.id.tvPopularAuthor4),
                tvMeta = findViewById(R.id.tvPopularMeta4),
                btnDetail = findViewById(R.id.btnDetailLaut)
            )
        )
    }

    // =========================================
    // REALTIME FIRESTORE LISTENERS
    // =========================================

    private fun startRealtimeListeners() {
        stopRealtimeListeners()

        booksListener = firestore.collection("books")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener

                if (error != null) {
                    val denied = error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    booksPermissionDenied = denied
                    booksErrorMessage = error.localizedMessage ?: "Gagal terhubung ke Firestore."
                    booksLoaded = true
                    if (denied) {
                        rawBooksDocs = emptyList()
                    }
                    rebuildAndRender()
                    return@addSnapshotListener
                }

                booksPermissionDenied = false
                booksErrorMessage = null
                rawBooksDocs = snapshot?.documents.orEmpty()
                booksLoaded = true
                rebuildAndRender()
            }

        ebooksListener = firestore.collection("ebooks")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener

                if (error != null) {
                    if (error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        rawEbooksDocs = emptyList()
                    }
                    ebooksLoaded = true
                    rebuildAndRender()
                    return@addSnapshotListener
                }

                rawEbooksDocs = snapshot?.documents.orEmpty()
                ebooksLoaded = true
                rebuildAndRender()
            }

        publicStatsListener = firestore.collection("public_stats")
            .document("summary")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener

                if (error != null) {
                    if (error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        publicTotalMembers = null
                        publicTotalLoans = null
                        publicStatsLoaded = false
                    }
                } else if (snapshot == null || !snapshot.exists()) {
                    publicTotalMembers = null
                    publicTotalLoans = null
                    publicStatsLoaded = false
                } else {
                    publicTotalMembers = readOptionalLong(
                        snapshot,
                        "totalMembers",
                        "memberCount",
                        "totalUsers",
                        "userCount",
                        "totalAnggota",
                        "jumlahAnggota"
                    )
                    publicTotalLoans = readOptionalLong(
                        snapshot,
                        "totalLoans",
                        "loanCount",
                        "totalBorrowings",
                        "totalPeminjaman",
                        "jumlahPeminjaman"
                    )
                    publicStatsLoaded = true
                }
                rebuildAndRender()
            }
    }

    private fun stopRealtimeListeners() {
        booksListener?.remove()
        booksListener = null
        ebooksListener?.remove()
        ebooksListener = null
        publicStatsListener?.remove()
        publicStatsListener = null
    }

    private fun rebuildAndRender() {
        val mergedItems = mergeCatalogItems()
        val totalBooks = mergedItems.size.toLong()
        val totalEbooks = mergedItems.count { it.hasEbook }.toLong()
        val borrowSum = mergedItems.sumOf { it.borrowCount.coerceAtLeast(0L) }

        val catalogReady = (booksLoaded || ebooksLoaded) && !booksPermissionDenied
        val effectiveLoans = publicTotalLoans ?: if (catalogReady) borrowSum else null

        renderStatistics(
            totalBooks = if (catalogReady) totalBooks else null,
            totalMembers = publicTotalMembers,
            totalLoans = effectiveLoans,
            totalEbooks = if (catalogReady) totalEbooks else null
        )

        renderPopularBooks(mergedItems)
    }

    private fun mergeCatalogItems(): List<LiveBookItem> {
        val byId = LinkedHashMap<String, LiveBookItem>()

        rawBooksDocs.forEach { doc ->
            val item = parseBookDoc(doc, fromEbooksCollection = false) ?: return@forEach
            byId[item.id] = item
        }

        rawEbooksDocs.forEach { doc ->
            val ebookItem = parseBookDoc(doc, fromEbooksCollection = true) ?: return@forEach
            val linkedId = readString(doc, "bookId", "book_id").ifBlank { ebookItem.id }
            val existing = byId[linkedId]

            if (existing != null) {
                val combinedBorrowCount = maxOf(existing.borrowCount, ebookItem.borrowCount)

                byId[linkedId] = existing.copy(
                    hasEbook = true,
                    pdfUrl = existing.pdfUrl.ifBlank { ebookItem.pdfUrl },
                    coverUrl = existing.coverUrl.ifBlank { ebookItem.coverUrl },
                    borrowCount = combinedBorrowCount,
                    rating = if (existing.rating > 0.0) existing.rating else ebookItem.rating,
                    reviewCount = maxOf(existing.reviewCount, ebookItem.reviewCount),
                    updatedAt = maxOf(existing.updatedAt, ebookItem.updatedAt)
                )
            } else {
                byId[ebookItem.id] = ebookItem
            }
        }

        return byId.values.toList()
    }

    private fun parseBookDoc(
        doc: DocumentSnapshot,
        fromEbooksCollection: Boolean
    ): LiveBookItem? {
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
        val availableStock = readOptionalLong(
            doc,
            "availableStock",
            "available",
            "stokTersedia"
        ) ?: totalStock

        val borrowCount = readOptionalLong(doc, "borrowCount", "totalBorrowed", "pinjamCount") ?: 0L
        val rating = readDouble(doc, "rating", "avgRating", "averageRating")
        val reviewCount = (readOptionalLong(doc, "reviewCount", "totalReviews", "ratingCount") ?: 0L)
            .toInt()

        val addedAt = readTimestampMillis(doc, "createdAt", "addedAt")
        val updatedAt = readTimestampMillis(doc, "updatedAt").takeIf { it > 0L } ?: addedAt

        return LiveBookItem(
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

    // =========================================
    // RENDER UI
    // =========================================

    private fun renderStatistics(
        totalBooks: Long?,
        totalMembers: Long?,
        totalLoans: Long?,
        totalEbooks: Long?
    ) {
        tvStatTotalBooks.text = formatStat(totalBooks)
        tvStatTotalMembers.text = formatStat(totalMembers)
        tvStatTotalLoans.text = formatStat(totalLoans)
        tvStatTotalEbooks.text = formatStat(totalEbooks)

        tvStatsStatus.text = when {
            !booksLoaded && !ebooksLoaded -> "Memuat data real-time dari Cloud Firestore..."
            booksPermissionDenied ->
                "Akses baca publik koleksi books belum diaktifkan di Firestore Rules."
            booksErrorMessage != null && totalBooks == null ->
                "Gagal memuat data: $booksErrorMessage"
            publicStatsLoaded && publicTotalMembers != null ->
                "Data diperbarui secara real-time dari Cloud Firestore."
            else ->
                "Data koleksi diperbarui otomatis • Total anggota membaca public_stats/summary"
        }
    }

    private fun renderPopularBooks(items: List<LiveBookItem>) {
        if (!booksLoaded && !ebooksLoaded) {
            layoutPopularContent.visibility = View.GONE
            cardPopularStatus.visibility = View.VISIBLE
            tvPopularStatus.text = "Memuat koleksi populer dari database..."
            return
        }

        if (booksPermissionDenied) {
            layoutPopularContent.visibility = View.GONE
            cardPopularStatus.visibility = View.VISIBLE
            tvPopularStatus.text =
                "Akses baca publik untuk koleksi books belum diizinkan di Firestore Rules."
            return
        }

        if (items.isEmpty()) {
            layoutPopularContent.visibility = View.GONE
            cardPopularStatus.visibility = View.VISIBLE
            tvPopularStatus.text = booksErrorMessage
                ?: "Belum ada koleksi buku aktif di database."
            return
        }

        val sortedTop4 = items
            .sortedWith(
                compareByDescending<LiveBookItem> { it.borrowCount }
                    .thenByDescending { it.rating }
                    .thenByDescending { it.updatedAt }
                    .thenBy { it.title.lowercase(Locale.ROOT) }
            )
            .take(4)

        cardPopularStatus.visibility = View.GONE
        layoutPopularContent.visibility = View.VISIBLE
        rowPopular2.visibility = if (sortedTop4.size > 2) View.VISIBLE else View.GONE

        popularCards.forEachIndexed { index, views ->
            val item = sortedTop4.getOrNull(index)
            if (item == null) {
                views.card.visibility = if (index < 2 || sortedTop4.size > 2) {
                    View.INVISIBLE
                } else {
                    View.GONE
                }
                views.card.setOnClickListener(null)
                views.btnDetail.setOnClickListener(null)
                cancelCoverCall(views.ivCover)
                return@forEachIndexed
            }

            views.card.visibility = View.VISIBLE
            views.tvTitle.text = item.title
            views.tvAuthor.text = item.author
            views.tvBadge.text = item.category.ifBlank {
                when {
                    item.hasPhysical && item.hasEbook -> "Fisik & E-book"
                    item.hasEbook -> "E-book"
                    else -> "Buku Fisik"
                }
            }

            if (item.reviewCount > 0 && item.rating > 0.0) {
                views.cardRating.visibility = View.VISIBLE
                views.tvRating.text = "★ ${String.format(Locale.ROOT, "%.1f", item.rating)}"
            } else {
                views.cardRating.visibility = View.GONE
            }

            views.tvMeta.text = when {
                item.borrowCount > 0L -> "${formatNumber(item.borrowCount)}× dipinjam"
                item.reviewCount > 0 -> "${formatNumber(item.reviewCount.toLong())} ulasan"
                item.hasPhysical && item.hasEbook -> "Fisik & E-book"
                item.hasEbook -> "E-book tersedia"
                item.totalStock > 0L -> "Stok ${item.availableStock}/${item.totalStock}"
                else -> "Tersedia di katalog"
            }

            bindCoverImage(views.ivCover, item)

            val book = item.toBook()
            val clickListener = View.OnClickListener {
                openBookDetail(book)
            }
            views.card.setOnClickListener(clickListener)
            views.btnDetail.setOnClickListener(clickListener)
        }
    }

    private fun bindCoverImage(imageView: ImageView, item: LiveBookItem) {
        val url = item.coverUrl.trim()
        val isHttpUrl = url.startsWith("http://", ignoreCase = true) ||
                url.startsWith("https://", ignoreCase = true)

        cancelCoverCall(imageView)

        if (!isHttpUrl) {
            imageView.tag = "local:${item.fallbackCoverResId}"
            applyFallbackCover(imageView, item.fallbackCoverResId)
            return
        }

        val cached = coverCache.get(url)
        if (cached != null) {
            imageView.tag = url
            imageView.clearColorFilter()
            imageView.setPadding(0, 0, 0, 0)
            imageView.scaleType = ImageView.ScaleType.FIT_CENTER
            imageView.setImageBitmap(cached)
            return
        }

        imageView.tag = url
        applyFallbackCover(imageView, item.fallbackCoverResId)

        val request = runCatching {
            Request.Builder().url(url).build()
        }.getOrNull() ?: return

        val call = httpClient.newCall(request)
        activeCoverCalls[imageView] = call

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                activeCoverCalls.remove(imageView, call)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val bytes = if (res.isSuccessful) {
                        runCatching { res.body?.bytes() }.getOrNull()
                    } else {
                        null
                    }
                    val bitmap = if (bytes != null && bytes.isNotEmpty()) {
                        decodeSampledBitmap(bytes, dp(180), dp(260))
                    } else {
                        null
                    }

                    if (bitmap != null) {
                        coverCache.put(url, bitmap)
                    }

                    runOnUiThread {
                        activeCoverCalls.remove(imageView, call)
                        if (isFinishing || isDestroyed || imageView.tag != url) {
                            return@runOnUiThread
                        }
                        if (bitmap != null) {
                            imageView.clearColorFilter()
                            imageView.setPadding(0, 0, 0, 0)
                            imageView.scaleType = ImageView.ScaleType.FIT_CENTER
                            imageView.setImageBitmap(bitmap)
                        }
                    }
                }
            }
        })
    }

    private fun applyFallbackCover(imageView: ImageView, resId: Int) {
        if (resId == R.drawable.ic_catalog) {
            val pad = dp(46)
            imageView.setPadding(pad, pad, pad, pad)
            imageView.scaleType = ImageView.ScaleType.CENTER_INSIDE
            imageView.setColorFilter(getColor(R.color.muted))
        } else {
            imageView.clearColorFilter()
            imageView.setPadding(0, 0, 0, 0)
            imageView.scaleType = ImageView.ScaleType.FIT_CENTER
        }
        imageView.setImageResource(resId)
    }

    private fun cancelCoverCall(imageView: ImageView) {
        activeCoverCalls.remove(imageView)?.cancel()
    }

    private fun cancelAllCoverCalls() {
        val calls = activeCoverCalls.values.toList()
        activeCoverCalls.clear()
        calls.forEach { it.cancel() }
    }

    private fun decodeSampledBitmap(
        bytes: ByteArray,
        reqWidth: Int,
        reqHeight: Int
    ): Bitmap? {
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)

        var sampleSize = 1
        val height = boundsOptions.outHeight
        val width = boundsOptions.outWidth

        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (
                (halfHeight / sampleSize) >= reqHeight &&
                (halfWidth / sampleSize) >= reqWidth
            ) {
                sampleSize *= 2
            }
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
    }

    // =========================================
    // DEFENSIVE FIRESTORE READERS
    // =========================================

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

    private fun formatStat(value: Long?): String {
        return if (value == null) "—" else formatNumber(value)
    }

    private fun formatNumber(value: Long): String {
        return idNumberFormat.format(value)
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    // =========================================
    // ROLE HELPERS
    // =========================================

    private fun isAdminRole(role: String): Boolean {
        return role == "admin" ||
                role == "administrator" ||
                role == "super_admin" ||
                role == "superadmin"
    }

    private fun isPetugasRole(role: String): Boolean {
        return role == "petugas" || role == "staff"
    }

    private fun dashboardTargetForRole(): Class<out Activity> {
        val role = UserSession.role(this)
        return when {
            isAdminRole(role) -> DashboardAdminActivity::class.java
            isPetugasRole(role) -> PetugasMainActivity::class.java
            else -> UserDashboardActivity::class.java
        }
    }

    private fun profileTargetForRole(): Class<out Activity> {
        val role = UserSession.role(this)
        return when {
            isAdminRole(role) -> AdminProfileActivity::class.java
            isPetugasRole(role) -> PetugasProfileActivity::class.java
            else -> ProfileActivity::class.java
        }
    }

    private fun notificationTargetForRole(): Class<out Activity> {
        val role = UserSession.role(this)
        return when {
            isAdminRole(role) -> DashboardAdminActivity::class.java
            isPetugasRole(role) -> PetugasMainActivity::class.java
            else -> NotificationsActivity::class.java
        }
    }

    private fun borrowTargetForRole(): Class<out Activity> {
        val role = UserSession.role(this)
        return when {
            isAdminRole(role) -> DashboardAdminActivity::class.java
            isPetugasRole(role) -> PetugasMainActivity::class.java
            else -> BorrowingActivity::class.java
        }
    }

    // =========================================
    // HERO BUTTONS & HEADER ACTIONS
    // =========================================

    private fun setupHeroButtons() {
        findViewById<View>(R.id.btnExploreBooks).setOnClickListener {
            openCatalog()
        }

        findViewById<View>(R.id.btnLogin).setOnClickListener {
            val firebaseUser = FirebaseAuth.getInstance().currentUser
            val target = if (UserSession.isLoggedIn(this) || firebaseUser != null) {
                dashboardTargetForRole()
            } else {
                LoginActivity::class.java
            }
            startActivity(Intent(this, target))
        }
    }

    private fun setupPopularHeader() {
        findViewById<View>(R.id.btnSeeAllPopular).setOnClickListener {
            openCatalog()
        }
    }

    // =========================================
    // OPEN BOOK DETAIL
    // =========================================

    private fun openBookDetail(book: Book) {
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

    // =========================================
    // HEADER
    // =========================================

    private fun setupHeader() {
        val btnNotifications = findViewById<View>(R.id.btnNotifications)
        btnNotifications.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(getColor(R.color.surface_container_high))
        }
        btnNotifications.setOnClickListener {
            val firebaseUser = FirebaseAuth.getInstance().currentUser
            val target = if (UserSession.isLoggedIn(this) || firebaseUser != null) {
                notificationTargetForRole()
            } else {
                LoginActivity::class.java
            }
            startActivity(Intent(this, target))
        }

        val btnProfile = findViewById<View>(R.id.btnProfile)
        btnProfile.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(getColor(R.color.primary_container))
        }
        btnProfile.setOnClickListener {
            val firebaseUser = FirebaseAuth.getInstance().currentUser
            val target = if (UserSession.isLoggedIn(this) || firebaseUser != null) {
                profileTargetForRole()
            } else {
                LoginActivity::class.java
            }
            startActivity(Intent(this, target))
        }
    }

    // =========================================
    // BOTTOM NAVIGATION
    // =========================================

    private fun setupBottomNavigation() {
        UserNavigation.styleBottom(this, "home")

        findViewById<View>(R.id.navHome).setOnClickListener {
            scrollContent.smoothScrollTo(0, 0)
        }

        findViewById<View>(R.id.navCatalog).setOnClickListener {
            openCatalog()
        }

        findViewById<View>(R.id.navBorrow).setOnClickListener {
            val firebaseUser = FirebaseAuth.getInstance().currentUser
            val target = if (UserSession.isLoggedIn(this) || firebaseUser != null) {
                borrowTargetForRole()
            } else {
                LoginActivity::class.java
            }
            startActivity(Intent(this, target))
        }

        findViewById<View>(R.id.navNotifications).setOnClickListener {
            val firebaseUser = FirebaseAuth.getInstance().currentUser
            val target = if (UserSession.isLoggedIn(this) || firebaseUser != null) {
                notificationTargetForRole()
            } else {
                LoginActivity::class.java
            }
            startActivity(Intent(this, target))
        }

        findViewById<View>(R.id.navProfile).setOnClickListener {
            val firebaseUser = FirebaseAuth.getInstance().currentUser
            val target = if (UserSession.isLoggedIn(this) || firebaseUser != null) {
                profileTargetForRole()
            } else {
                LoginActivity::class.java
            }
            startActivity(Intent(this, target))
        }
    }

    // =========================================
    // OPEN CATALOG
    // =========================================

    private fun openCatalog() {
        startActivity(Intent(this, CatalogActivity::class.java))
    }
}