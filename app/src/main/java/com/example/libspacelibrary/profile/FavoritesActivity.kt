package com.example.libspacelibrary.profile

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.ImageViewCompat
import com.example.libspacelibrary.LocalLibraryStore
import com.example.libspacelibrary.R
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.UserSession
import com.example.libspacelibrary.auth.LoginActivity
import com.example.libspacelibrary.catalog.CatalogActivity
import com.example.libspacelibrary.detail.BookDetailActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.net.HttpURLConnection
import java.net.URL
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class FavoritesActivity : AppCompatActivity() {

    private data class FavoriteBook(
        val id: String,
        val title: String,
        val author: String,
        val isbn: String,
        val category: String,
        val formats: List<String>,
        val availableFormats: List<String>,
        val coverUrl: String,
        val pdfUrl: String,
        val rating: Double,
        val reviewCount: Int,
        val isArchived: Boolean,
        val savedAtMs: Long
    )

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val firestore by lazy { FirebaseFirestore.getInstance() }

    private var favoritesListener: ListenerRegistration? = null
    private var booksListener: ListenerRegistration? = null

    private val coverExecutor = Executors.newFixedThreadPool(3)
    private val coverCache = object : LruCache<String, Bitmap>(6 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    private lateinit var tvSubtitle: TextView
    private lateinit var container: LinearLayout
    private lateinit var emptyState: LinearLayout
    private lateinit var tvEmptyTitle: TextView
    private lateinit var tvEmptyDesc: TextView
    private lateinit var btnEmptyAction: MaterialButton

    private val favoriteDocs = mutableListOf<DocumentSnapshot>()
    private val booksById = mutableMapOf<String, DocumentSnapshot>()

    private var hasLoadedFavorites = false
    private var hasLoadedBooks = false
    private var hasShownSyncError = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_favorites)

        tvSubtitle = findViewById(R.id.tvFavoritesSubtitle)
        container = findViewById(R.id.favoritesContainer)
        emptyState = findViewById(R.id.emptyStateFavorites)
        tvEmptyTitle = findViewById(R.id.tvFavoritesEmptyTitle)
        tvEmptyDesc = findViewById(R.id.tvFavoritesEmptyDesc)
        btnEmptyAction = findViewById(R.id.btnFavoritesAction)

        findViewById<Button>(R.id.btnFavoritesBack).setOnClickListener { finish() }
        UserNavigation.bindHeader(this)
        UserNavigation.bindBottom(this, "profile")
    }

    override fun onStart() {
        super.onStart()
        attachListeners()
    }

    override fun onResume() {
        super.onResume()
        if (favoritesListener == null || booksListener == null) {
            attachListeners()
        } else {
            renderFavorites()
        }
    }

    override fun onStop() {
        detachListeners()
        super.onStop()
    }

    override fun onDestroy() {
        detachListeners()
        coverExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun detachListeners() {
        favoritesListener?.remove()
        favoritesListener = null
        booksListener?.remove()
        booksListener = null
    }

    private fun attachListeners() {
        detachListeners()
        val uid = auth.currentUser?.uid

        if (!UserSession.isLoggedIn(this) || uid.isNullOrBlank()) {
            favoriteDocs.clear()
            booksById.clear()
            hasLoadedFavorites = true
            hasLoadedBooks = true
            renderGuestState()
            return
        }

        hasLoadedFavorites = false
        hasLoadedBooks = false
        tvSubtitle.text = "Memuat buku favorit..."
        container.visibility = View.GONE
        emptyState.visibility = View.GONE

        booksListener = firestore.collection("books")
            .addSnapshotListener { snapshot, _ ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                hasLoadedBooks = true
                if (snapshot != null) {
                    booksById.clear()
                    snapshot.documents.forEach { doc -> booksById[doc.id] = doc }
                }
                if (hasLoadedFavorites) {
                    renderFavorites()
                }
            }

        favoritesListener = firestore.collection("users")
            .document(uid)
            .collection("favorites")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    hasLoadedFavorites = true
                    renderErrorState(error.localizedMessage)
                    return@addSnapshotListener
                }

                hasShownSyncError = false
                hasLoadedFavorites = true
                favoriteDocs.clear()
                favoriteDocs.addAll(snapshot?.documents.orEmpty())
                renderFavorites()
            }
    }

    private fun renderGuestState() {
        tvSubtitle.text = "Masuk untuk sinkronisasi dengan akun Anda"
        container.removeAllViews()
        container.visibility = View.GONE
        emptyState.visibility = View.VISIBLE
        tvEmptyTitle.text = "Masuk untuk Melihat Favorit"
        tvEmptyDesc.text = "Masuk ke akun LibSpace agar daftar buku favorit Anda tersimpan dan tersinkron di semua perangkat."
        btnEmptyAction.text = "Masuk Sekarang"
        btnEmptyAction.setOnClickListener {
            startActivity(Intent(this, LoginActivity::class.java))
        }
    }

    private fun renderErrorState(message: String?) {
        tvSubtitle.text = "Gagal sinkron Firestore"
        container.removeAllViews()
        container.visibility = View.GONE
        emptyState.visibility = View.VISIBLE
        tvEmptyTitle.text = "Sinkronisasi Gagal"
        tvEmptyDesc.text = "Pastikan koneksi lancar dan Firestore Rules mengizinkan akses subkoleksi users/{userId}/favorites."
        btnEmptyAction.text = "Coba Lagi"
        btnEmptyAction.setOnClickListener { attachListeners() }

        if (!hasShownSyncError) {
            hasShownSyncError = true
            Toast.makeText(
                this,
                "Gagal memuat favorit: ${message ?: "Cek Firestore Rules"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun renderFavorites() {
        val uid = auth.currentUser?.uid
        if (!UserSession.isLoggedIn(this) || uid.isNullOrBlank()) {
            renderGuestState()
            return
        }
        if (!hasLoadedFavorites) return

        val items = favoriteDocs.map { favDoc -> mergeFavoriteWithBook(favDoc) }
            .sortedWith(
                compareByDescending<FavoriteBook> { it.savedAtMs }
                    .thenBy { it.title.lowercase(Locale.ROOT) }
            )

        tvSubtitle.text = "${items.size} buku tersimpan • Sinkron Firestore"
        container.removeAllViews()

        if (items.isEmpty()) {
            container.visibility = View.GONE
            emptyState.visibility = View.VISIBLE
            tvEmptyTitle.text = "Belum Ada Buku Favorit"
            tvEmptyDesc.text = "Buka halaman Detail Buku di katalog lalu tekan tombol Favorit untuk menyimpan buku pilihan Anda."
            btnEmptyAction.text = "Jelajahi Katalog"
            btnEmptyAction.setOnClickListener {
                startActivity(Intent(this, CatalogActivity::class.java))
            }
            return
        }

        emptyState.visibility = View.GONE
        container.visibility = View.VISIBLE

        items.forEach { item ->
            container.addView(buildFavoriteCard(item, uid))
        }
    }

    private fun mergeFavoriteWithBook(favDoc: DocumentSnapshot): FavoriteBook {
        val bookId = (favDoc.getString("bookId")?.takeIf { it.isNotBlank() } ?: favDoc.id).trim()
        val liveBook = booksById[bookId]

        val title = liveBook?.getString("title")?.trim()?.takeIf { it.isNotBlank() }
            ?: favDoc.getString("title")?.trim()?.takeIf { it.isNotBlank() }
            ?: "Buku"
        val author = liveBook?.getString("author")?.trim()?.takeIf { it.isNotBlank() }
            ?: favDoc.getString("author")?.trim()?.takeIf { it.isNotBlank() }
            ?: "Penulis belum tersedia"
        val isbn = liveBook?.getString("isbn")?.trim()?.takeIf { it.isNotBlank() }
            ?: favDoc.getString("isbn")?.trim().orEmpty()
        val category = liveBook?.getString("category")?.trim()?.takeIf { it.isNotBlank() }
            ?: favDoc.getString("category")?.trim()?.takeIf { it.isNotBlank() }
            ?: "Koleksi"
        val coverUrl = liveBook?.getString("coverUrl")?.trim()?.takeIf { it.isNotBlank() }
            ?: liveBook?.getString("cover_url")?.trim()?.takeIf { it.isNotBlank() }
            ?: favDoc.getString("coverUrl")?.trim().orEmpty()
        val pdfUrl = liveBook?.getString("pdfUrl")?.trim()?.takeIf { it.isNotBlank() }
            ?: liveBook?.getString("pdf_url")?.trim()?.takeIf { it.isNotBlank() }
            ?: favDoc.getString("pdfUrl")?.trim().orEmpty()

        val formats = if (liveBook != null) {
            parseFormats(
                liveBook.get("formats"),
                liveBook.getString("format") ?: liveBook.getString("bookFormat") ?: liveBook.getString("type")
            )
        } else {
            parseFormats(
                favDoc.get("formats"),
                favDoc.getString("format") ?: favDoc.getString("type")
            )
        }

        val statusRaw = liveBook?.getString("status")?.trim()?.uppercase(Locale.ROOT).orEmpty()
        val isArchived = if (liveBook != null) {
            statusRaw in setOf("ARCHIVED", "DIARSIPKAN", "INACTIVE", "NONAKTIF")
        } else {
            hasLoadedBooks
        }

        val availStock = (liveBook?.get("availableStock") as? Number)?.toInt()
            ?: (liveBook?.get("stock") as? Number)?.toInt()

        val availableFormats = if (liveBook != null) {
            buildList {
                if (!isArchived) {
                    if (formats.any { it.equals("E-book", true) }) add("E-book")
                    if (formats.any { it.equals("Fisik", true) } && (availStock == null || availStock > 0)) {
                        add("Fisik")
                    }
                }
            }
        } else {
            (favDoc.get("availableFormats") as? List<*>)
                ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotBlank() } }
                ?.takeIf { !isArchived }
                .orEmpty()
        }

        val rating = (liveBook?.get("rating") as? Number)?.toDouble()
            ?: (favDoc.get("rating") as? Number)?.toDouble()
            ?: 0.0
        val reviewCount = (liveBook?.get("reviewCount") as? Number)?.toInt()
            ?: (favDoc.get("reviewCount") as? Number)?.toInt()
            ?: 0
        val savedAtMs = extractTimestampMs(favDoc, "createdAt", "updatedAt", "savedAt")

        return FavoriteBook(
            id = bookId,
            title = title,
            author = author,
            isbn = isbn,
            category = category,
            formats = formats,
            availableFormats = availableFormats,
            coverUrl = coverUrl,
            pdfUrl = pdfUrl,
            rating = rating,
            reviewCount = reviewCount,
            isArchived = isArchived,
            savedAtMs = savedAtMs
        )
    }

    private fun buildFavoriteCard(book: FavoriteBook, uid: String): View {
        val card = MaterialCardView(this).apply {
            radius = dp(16).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = ContextCompat.getColor(this@FavoritesActivity, R.color.border_soft)
            setCardBackgroundColor(ContextCompat.getColor(this@FavoritesActivity, R.color.surface_container_lowest))
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            setOnClickListener { openDetail(book) }
        }

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(12))
        }

        val coverCard = MaterialCardView(this).apply {
            radius = dp(10).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = ContextCompat.getColor(this@FavoritesActivity, R.color.border_soft)
            setCardBackgroundColor(ContextCompat.getColor(this@FavoritesActivity, R.color.surface_container_high))
            layoutParams = LinearLayout.LayoutParams(dp(68), dp(96))
        }

        val ivCover = ImageView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            contentDescription = "Sampul ${book.title}"
        }
        loadBookCover(ivCover, book.coverUrl)
        coverCard.addView(ivCover)

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            }
        }

        val badgeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val hasEbook = book.formats.any { it.equals("E-book", true) }
        val hasPhysical = book.formats.any { it.equals("Fisik", true) }
        val formatLabel = when {
            hasEbook && hasPhysical -> "Fisik & E-book"
            hasEbook -> "E-book"
            hasPhysical -> "Buku Fisik"
            else -> "Koleksi"
        }

        badgeRow.addView(
            poppinsText(formatLabel, 9.5f, bold = true, colorRes = R.color.primary).apply {
                setBackgroundResource(R.drawable.bg_pill_neutral)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                maxLines = 1
            }
        )

        val (availLabel, availBg, availFg) = when {
            book.isArchived -> Triple("Diarsipkan", R.drawable.bg_pill_error, R.color.error)
            book.availableFormats.isNotEmpty() -> Triple("Tersedia", R.drawable.bg_pill_lime, R.color.on_tertiary_fixed_variant)
            else -> Triple("Habis", R.drawable.bg_pill_error, R.color.error)
        }
        badgeRow.addView(
            poppinsText(availLabel, 9.5f, bold = true, colorRes = availFg).apply {
                setBackgroundResource(availBg)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(6) }
            }
        )

        infoCol.addView(badgeRow)

        infoCol.addView(
            poppinsText(book.title, 14f, bold = true, colorRes = R.color.on_surface).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(7), 0, 0)
            }
        )

        infoCol.addView(
            poppinsText(book.author, 11.5f, bold = false, colorRes = R.color.muted).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            }
        )

        val metaText = buildList {
            add(book.category.ifBlank { "Koleksi" })
            if (book.rating > 0.0) {
                add("★ ${String.format(Locale.getDefault(), "%.1f", book.rating)}")
            }
        }.joinToString(" • ")

        infoCol.addView(
            poppinsText(metaText, 10.5f, bold = false, colorRes = R.color.muted).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(6), 0, 0)
            }
        )

        topRow.addView(coverCard)
        topRow.addView(infoCol)

        val divider = View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@FavoritesActivity, R.color.border_soft))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                marginStart = dp(14)
                marginEnd = dp(14)
            }
        }

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(10), dp(14), dp(12))
        }

        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val btnDetail = MaterialButton(this).apply {
            text = "Lihat Detail"
            isAllCaps = false
            textSize = 11.5f
            insetTop = 0
            insetBottom = 0
            elevation = 0f
            cornerRadius = dp(10)
            backgroundTintList = ContextCompat.getColorStateList(this@FavoritesActivity, R.color.primary)
            setTextColor(ContextCompat.getColor(this@FavoritesActivity, R.color.white))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1.35f)
            setOnClickListener { openDetail(book) }
        }

        val btnRemove = MaterialButton(this).apply {
            text = "♥ Hapus"
            isAllCaps = false
            textSize = 11.5f
            insetTop = 0
            insetBottom = 0
            elevation = 0f
            cornerRadius = dp(10)
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this@FavoritesActivity, R.color.error_container)
            )
            setTextColor(ContextCompat.getColor(this@FavoritesActivity, R.color.error))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 0.9f).apply { marginStart = dp(8) }
            setOnClickListener { removeFavorite(uid, book, this) }
        }

        actionRow.addView(btnDetail)
        actionRow.addView(btnRemove)

        wrapper.addView(topRow)
        wrapper.addView(divider)
        wrapper.addView(actionRow)
        card.addView(wrapper)

        return card
    }

    private fun removeFavorite(uid: String, book: FavoriteBook, button: MaterialButton) {
        button.isEnabled = false
        button.text = "Menghapus..."

        firestore.collection("users")
            .document(uid)
            .collection("favorites")
            .document(book.id)
            .delete()
            .addOnSuccessListener {
                if (LocalLibraryStore.isFavorite(this, book.id)) {
                    LocalLibraryStore.toggleFavorite(this, book.id)
                }
                Toast.makeText(this, "\"${book.title}\" dihapus dari favorit.", Toast.LENGTH_SHORT).show()
            }
            .addOnFailureListener { e ->
                button.isEnabled = true
                button.text = "♥ Hapus"
                Toast.makeText(
                    this,
                    "Gagal menghapus favorit: ${e.localizedMessage ?: "Cek koneksi/Rules"}",
                    Toast.LENGTH_SHORT
                ).show()
            }
    }

    private fun openDetail(book: FavoriteBook) {
        startActivity(Intent(this, BookDetailActivity::class.java).apply {
            putExtra(BookDetailActivity.EXTRA_BOOK_ID, book.id)
            putExtra(BookDetailActivity.EXTRA_TITLE, book.title)
            putExtra(BookDetailActivity.EXTRA_AUTHOR, book.author)
            putExtra(BookDetailActivity.EXTRA_ISBN, book.isbn)
            putExtra(BookDetailActivity.EXTRA_CATEGORY, book.category)
            putStringArrayListExtra(BookDetailActivity.EXTRA_FORMATS, ArrayList(book.formats))
            putStringArrayListExtra(BookDetailActivity.EXTRA_AVAILABLE_FORMATS, ArrayList(book.availableFormats))
            putExtra(BookDetailActivity.EXTRA_COVER, 0)
            putExtra(BookDetailActivity.EXTRA_COVER_URL, book.coverUrl)
            putExtra(BookDetailActivity.EXTRA_PDF_URL, book.pdfUrl)
            putExtra(BookDetailActivity.EXTRA_RATING, book.rating)
            putExtra(BookDetailActivity.EXTRA_REVIEW_COUNT, book.reviewCount)
        })
    }

    private fun loadBookCover(imageView: ImageView, coverUrl: String) {
        imageView.tag = coverUrl
        showCoverPlaceholder(imageView)

        if (coverUrl.isBlank() || (!coverUrl.startsWith("https://", true) && !coverUrl.startsWith("http://", true))) {
            return
        }

        coverCache.get(coverUrl)?.let { cached ->
            showCoverBitmap(imageView, cached)
            return
        }

        if (coverExecutor.isShutdown || isFinishing || isDestroyed) return

        coverExecutor.execute {
            val bitmap = downloadScaledBitmap(coverUrl, maxSizePx = 360) ?: return@execute
            coverCache.put(coverUrl, bitmap)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (imageView.tag == coverUrl) {
                    showCoverBitmap(imageView, bitmap)
                }
            }
        }
    }

    private fun showCoverPlaceholder(imageView: ImageView) {
        imageView.scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(16)
        imageView.setPadding(pad, pad, pad, pad)
        imageView.setImageResource(R.drawable.ic_catalog)
        ImageViewCompat.setImageTintList(
            imageView,
            ContextCompat.getColorStateList(this, R.color.primary)
        )
    }

    private fun showCoverBitmap(imageView: ImageView, bitmap: Bitmap) {
        ImageViewCompat.setImageTintList(imageView, null)
        imageView.setPadding(0, 0, 0, 0)
        imageView.scaleType = ImageView.ScaleType.CENTER_CROP
        imageView.setImageBitmap(bitmap)
    }

    private fun downloadScaledBitmap(urlString: String, maxSizePx: Int): Bitmap? {
        var currentUrl = urlString
        repeat(4) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 10000
                    readTimeout = 12000
                    requestMethod = "GET"
                }
                val code = connection.responseCode
                if (code in 300..399) {
                    val redirect = connection.getHeaderField("Location") ?: return null
                    currentUrl = URL(URL(currentUrl), redirect).toString()
                    return@repeat
                }
                if (code !in 200..299) return null

                val bytes = connection.inputStream.use { it.readBytes() }
                if (bytes.isEmpty() || bytes.size > 5 * 1024 * 1024) return null

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

                var sampleSize = 1
                while ((bounds.outWidth / sampleSize) > maxSizePx ||
                    (bounds.outHeight / sampleSize) > maxSizePx
                ) {
                    sampleSize *= 2
                }

                val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            } catch (_: Exception) {
                return null
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    private fun parseFormats(listField: Any?, singleField: String?): List<String> {
        val result = linkedSetOf<String>()
        if (listField is List<*>) {
            listField.forEach { addNormalizedFormat(result, it?.toString()) }
        }
        addNormalizedFormat(result, singleField)
        return result.toList()
    }

    private fun addNormalizedFormat(target: MutableSet<String>, raw: String?) {
        val clean = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (clean.isBlank()) return
        when {
            clean == "FISIK_EBOOK" || clean.contains("KEDUANYA") || clean.contains("BOTH") ||
                    (clean.contains("FISIK") && clean.contains("EBOOK")) ||
                    (clean.contains("FISIK") && clean.contains("E-BOOK")) -> {
                target.add("Fisik")
                target.add("E-book")
            }
            clean.contains("EBOOK") || clean.contains("E-BOOK") || clean.contains("DIGITAL") -> {
                target.add("E-book")
            }
            clean.contains("FISIK") || clean.contains("PHYSICAL") || clean.contains("CETAK") -> {
                target.add("Fisik")
            }
        }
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
            setTextColor(ContextCompat.getColor(this@FavoritesActivity, colorRes))
            includeFontPadding = false
            if (font != null) typeface = font
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}