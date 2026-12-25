package com.example.libspacelibrary.detail

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.libspacelibrary.LocalLibraryStore
import com.example.libspacelibrary.R
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.UserSession
import com.example.libspacelibrary.auth.LoginActivity
import com.example.libspacelibrary.borrowing.BorrowDetailActivity
import com.example.libspacelibrary.borrowing.BorrowingActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class BookDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_BOOK_ID = "book_id"
        const val EXTRA_TITLE = "book_title"
        const val EXTRA_AUTHOR = "book_author"
        const val EXTRA_ISBN = "book_isbn"
        const val EXTRA_CATEGORY = "book_category"
        const val EXTRA_FORMATS = "book_formats"
        const val EXTRA_AVAILABLE_FORMATS = "book_available_formats"
        const val EXTRA_COVER = "book_cover"
        const val EXTRA_COVER_URL = "book_cover_url"
        const val EXTRA_PDF_URL = "book_pdf_url"
        const val EXTRA_RATING = "book_rating"
        const val EXTRA_REVIEW_COUNT = "book_review_count"
    }

    private lateinit var btnBack: MaterialButton
    private lateinit var btnProfile: MaterialCardView
    private lateinit var tvProfileInitial: TextView
    private lateinit var ivProfilePhoto: ImageView
    private lateinit var spacerHeaderRight: View

    private lateinit var ivBookCover: ImageView
    private lateinit var layoutCoverPlaceholder: LinearLayout
    private lateinit var tvCoverPlaceholder: TextView

    private lateinit var cardFormatBadge: MaterialCardView
    private lateinit var cardAvailabilityBadge: MaterialCardView

    private lateinit var tvBookTitle: TextView
    private lateinit var tvBookAuthor: TextView
    private lateinit var tvBookCategory: TextView
    private lateinit var tvBookFormat: TextView
    private lateinit var tvAvailability: TextView
    private lateinit var tvShelfInfo: TextView

    private lateinit var tvRating: TextView
    private lateinit var tvReviewCount: TextView

    private lateinit var tvPublisher: TextView
    private lateinit var tvYear: TextView
    private lateinit var tvPages: TextView
    private lateinit var tvLanguage: TextView
    private lateinit var tvIsbn: TextView

    private lateinit var tvSynopsis: TextView
    private lateinit var tvReviewSummary: TextView

    private lateinit var sectionSimulation: LinearLayout
    private lateinit var tvRoleStatus: TextView
    private lateinit var tvActionHint: TextView

    private lateinit var btnFavorite: MaterialButton
    private lateinit var btnShare: MaterialButton

    private lateinit var btnRoleActive: MaterialButton
    private lateinit var btnRoleNonMember: MaterialButton
    private lateinit var btnRoleExpired: MaterialButton
    private lateinit var btnRoleGuest: MaterialButton
    private lateinit var btnRoleFines: MaterialButton

    private lateinit var btnBorrowEbook: MaterialButton
    private lateinit var btnBorrowPhysical: MaterialButton

    private val firestore = FirebaseFirestore.getInstance()
    private val imageExecutor: ExecutorService = Executors.newCachedThreadPool()
    private var bookListener: ListenerRegistration? = null
    private var activeLoanListener: ListenerRegistration? = null
    private var favoriteListener: ListenerRegistration? = null
    private var reviewsListener: ListenerRegistration? = null
    private var profileListener: ListenerRegistration? = null

    private var bookId = ""
    private var bookTitle = ""
    private var bookAuthor = ""
    private var bookIsbn = ""
    private var bookCategory = ""
    private var coverUrl = ""
    private var pdfUrl = ""
    private var loadedCoverUrl = ""
    private var loadedProfilePhotoUrl = ""
    private var suppliedRating = 0.0
    private var suppliedReviewCount = 0
    private var firestoreAvailableStock: Int? = null
    private var isArchived = false
    private var existingActiveEbookId: String? = null
    private var isSubmitting = false
    private var isFavoriteUpdating = false

    private var formats: List<String> = emptyList()
    private var availableFormats: List<String> = emptyList()
    private var sourceAvailableFormats: List<String> = emptyList()

    private var isFavorite = false

    private enum class PreviewRole {
        ACTIVE,
        NON_MEMBER,
        EXPIRED,
        GUEST,
        FINES
    }

    private var currentRole = PreviewRole.GUEST

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_book_detail)

        UserNavigation.bindBottom(this, "catalog")
        bindViews()
        readBookData()

        setupHeaderActions()
        setupBorrowActions()

        sectionSimulation.visibility = View.GONE
        syncHeaderProfile()

        isFavorite = if (UserSession.isLoggedIn(this)) {
            LocalLibraryStore.isFavorite(this, bookId)
        } else {
            false
        }
        renderFavoriteButton()

        currentRole = actualRole()
        updateRolePreview(currentRole)

        listenBookFromFirestore()
        listenActiveEbookFromFirestore()
        listenFavoriteFromFirestore()
        listenReviewsFromFirestore()
    }

    override fun onResume() {
        super.onResume()
        if (::tvRoleStatus.isInitialized) {
            syncHeaderProfile()
            currentRole = actualRole()
            recomputeAvailableFormats()
            if (favoriteListener == null) {
                if (UserSession.isLoggedIn(this)) {
                    listenFavoriteFromFirestore()
                } else {
                    isFavorite = false
                    renderFavoriteButton()
                }
            }
            updateRolePreview(currentRole)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bookListener?.remove()
        activeLoanListener?.remove()
        favoriteListener?.remove()
        reviewsListener?.remove()
        profileListener?.remove()
        imageExecutor.shutdownNow()
    }

    // ================= BIND VIEWS =================

    private fun bindViews() {
        btnBack = findViewById(R.id.btnBack)
        btnProfile = findViewById(R.id.btnProfile)
        tvProfileInitial = findViewById(R.id.tvProfileInitial)
        ivProfilePhoto = findViewById(R.id.ivProfilePhoto)
        spacerHeaderRight = findViewById(R.id.spacerHeaderRight)

        ivBookCover = findViewById(R.id.ivBookCover)
        layoutCoverPlaceholder = findViewById(R.id.layoutCoverPlaceholder)
        tvCoverPlaceholder = findViewById(R.id.tvCoverPlaceholder)

        cardFormatBadge = findViewById(R.id.cardFormatBadge)
        cardAvailabilityBadge = findViewById(R.id.cardAvailabilityBadge)

        tvBookTitle = findViewById(R.id.tvBookTitle)
        tvBookAuthor = findViewById(R.id.tvBookAuthor)
        tvBookCategory = findViewById(R.id.tvBookCategory)
        tvBookFormat = findViewById(R.id.tvBookFormat)
        tvAvailability = findViewById(R.id.tvAvailability)
        tvShelfInfo = findViewById(R.id.tvShelfInfo)

        tvRating = findViewById(R.id.tvRating)
        tvReviewCount = findViewById(R.id.tvReviewCount)

        tvPublisher = findViewById(R.id.tvPublisher)
        tvYear = findViewById(R.id.tvYear)
        tvPages = findViewById(R.id.tvPages)
        tvLanguage = findViewById(R.id.tvLanguage)
        tvIsbn = findViewById(R.id.tvIsbn)

        tvSynopsis = findViewById(R.id.tvSynopsis)
        tvReviewSummary = findViewById(R.id.tvReviewSummary)

        sectionSimulation = findViewById(R.id.sectionSimulation)
        tvRoleStatus = findViewById(R.id.tvRoleStatus)
        tvActionHint = findViewById(R.id.tvActionHint)

        btnFavorite = findViewById(R.id.btnFavorite)
        btnShare = findViewById(R.id.btnShare)

        btnRoleActive = findViewById(R.id.btnRoleActive)
        btnRoleNonMember = findViewById(R.id.btnRoleNonMember)
        btnRoleExpired = findViewById(R.id.btnRoleExpired)
        btnRoleGuest = findViewById(R.id.btnRoleGuest)
        btnRoleFines = findViewById(R.id.btnRoleFines)

        btnBorrowEbook = findViewById(R.id.btnBorrowEbook)
        btnBorrowPhysical = findViewById(R.id.btnBorrowPhysical)
    }

    // ================= HEADER PROFILE =================

    private fun syncHeaderProfile() {
        val loggedIn = UserSession.isLoggedIn(this)
        if (!loggedIn) {
            profileListener?.remove()
            profileListener = null
            loadedProfilePhotoUrl = ""
            ivProfilePhoto.visibility = View.GONE
            tvProfileInitial.visibility = View.VISIBLE
            btnProfile.visibility = View.GONE
            spacerHeaderRight.visibility = View.VISIBLE
            return
        }

        val user = FirebaseAuth.getInstance().currentUser
        val initial = user?.displayName?.trim()?.firstOrNull()
            ?: user?.email?.trim()?.firstOrNull()
            ?: 'U'
        tvProfileInitial.text = initial.uppercaseChar().toString()
        btnProfile.visibility = View.VISIBLE
        spacerHeaderRight.visibility = View.GONE

        val authPhotoUrl = user?.photoUrl?.toString().orEmpty().trim()
        if (authPhotoUrl.isNotBlank()) {
            loadProfilePhoto(authPhotoUrl)
        }

        val uid = user?.uid
        if (!uid.isNullOrBlank()) {
            profileListener?.remove()
            profileListener = firestore.collection("users")
                .document(uid)
                .addSnapshotListener { doc, _ ->
                    if (isFinishing || isDestroyed) return@addSnapshotListener
                    val photoUrl = listOf(
                        doc?.getString("photoUrl"),
                        doc?.getString("photo_url"),
                        doc?.getString("avatarUrl"),
                        doc?.getString("profilePhotoUrl")
                    ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

                    if (photoUrl.isNotBlank()) {
                        loadProfilePhoto(photoUrl)
                    } else if (authPhotoUrl.isBlank()) {
                        loadedProfilePhotoUrl = ""
                        ivProfilePhoto.visibility = View.GONE
                        tvProfileInitial.visibility = View.VISIBLE
                    }
                }
        }
    }

    private fun loadProfilePhoto(urlString: String) {
        if (!urlString.startsWith("http://", true) && !urlString.startsWith("https://", true)) {
            return
        }
        if (urlString == loadedProfilePhotoUrl && ivProfilePhoto.visibility == View.VISIBLE) return

        loadedProfilePhotoUrl = urlString
        imageExecutor.execute {
            val bitmap = downloadScaledBitmap(urlString, maxSizePx = 240)
            runOnUiThread {
                if (isFinishing || isDestroyed || loadedProfilePhotoUrl != urlString) return@runOnUiThread
                if (bitmap != null) {
                    ivProfilePhoto.setImageBitmap(bitmap)
                    ivProfilePhoto.visibility = View.VISIBLE
                    tvProfileInitial.visibility = View.GONE
                } else {
                    loadedProfilePhotoUrl = ""
                    ivProfilePhoto.visibility = View.GONE
                    tvProfileInitial.visibility = View.VISIBLE
                }
            }
        }
    }

    // ================= INITIAL INTENT DATA =================

    private fun readBookData() {
        bookId = intent.getStringExtra(EXTRA_BOOK_ID).orEmpty().trim()
        bookTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty().trim()
        bookAuthor = intent.getStringExtra(EXTRA_AUTHOR).orEmpty().trim()

        bookIsbn = intent.getStringExtra(EXTRA_ISBN).orEmpty().trim()
        bookCategory = intent.getStringExtra(EXTRA_CATEGORY).orEmpty().trim()

        formats = intent.getStringArrayListExtra(EXTRA_FORMATS)?.toList().orEmpty()
        sourceAvailableFormats = intent.getStringArrayListExtra(EXTRA_AVAILABLE_FORMATS)?.toList().orEmpty()
        recomputeAvailableFormats()

        val coverResId = intent.getIntExtra(EXTRA_COVER, 0)
        coverUrl = intent.getStringExtra(EXTRA_COVER_URL).orEmpty().trim()
        pdfUrl = intent.getStringExtra(EXTRA_PDF_URL).orEmpty().trim()

        suppliedRating = intent.getDoubleExtra(EXTRA_RATING, 0.0)
        suppliedReviewCount = intent.getIntExtra(EXTRA_REVIEW_COUNT, 0)

        if (bookTitle.isBlank() && bookId.isBlank()) {
            Toast.makeText(this, "Data buku tidak ditemukan", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        tvBookTitle.text = bookTitle.ifBlank { "Memuat judul..." }
        tvBookAuthor.text = bookAuthor.ifBlank { "Penulis belum tersedia" }
        tvBookCategory.text = bookCategory.ifBlank { "Kategori belum tersedia" }
        tvIsbn.text = bookIsbn.ifBlank { "Belum tersedia" }
        tvShelfInfo.text = formatShortCollectionCode(null)

        renderFormatAndAvailabilityBadges()
        renderRatingAndReviews()

        tvPublisher.text = "Belum tersedia"
        tvYear.text = "Belum tersedia"
        tvPages.text = "Belum tersedia"
        tvLanguage.text = "Belum tersedia"
        tvSynopsis.text = "Sinopsis belum tersedia untuk buku ini."

        if (coverUrl.isNotBlank()) {
            loadRemoteCover(coverUrl)
        } else if (coverResId != 0 && coverResId != R.drawable.ic_catalog) {
            ivBookCover.setImageResource(coverResId)
            ivBookCover.visibility = View.VISIBLE
            layoutCoverPlaceholder.visibility = View.GONE
        } else {
            showCoverPlaceholder("Sampul belum tersedia")
        }
    }

    // ================= FIRESTORE REAL-TIME SYNC =================

    private fun listenBookFromFirestore() {
        if (bookId.isBlank()) return

        bookListener?.remove()
        bookListener = firestore.collection("books")
            .document(bookId)
            .addSnapshotListener { doc, error ->
                if (error != null || doc == null || !doc.exists() || isFinishing || isDestroyed) {
                    return@addSnapshotListener
                }

                doc.getString("title")?.trim()?.takeIf { it.isNotBlank() }?.let {
                    bookTitle = it
                    tvBookTitle.text = it
                }
                doc.getString("author")?.trim()?.takeIf { it.isNotBlank() }?.let {
                    bookAuthor = it
                    tvBookAuthor.text = it
                }
                doc.getString("category")?.trim()?.takeIf { it.isNotBlank() }?.let {
                    bookCategory = it
                    tvBookCategory.text = it
                }

                val isbn = doc.getString("isbn")?.trim().orEmpty()
                if (isbn.isNotBlank()) {
                    bookIsbn = isbn
                    tvIsbn.text = isbn
                }

                val publisher = doc.getString("publisher")?.trim().orEmpty()
                tvPublisher.text = publisher.ifBlank { "Belum tersedia" }

                val year = readFlexibleText(doc.get("year"))
                    .ifBlank { readFlexibleText(doc.get("publishYear")) }
                    .ifBlank { readFlexibleText(doc.get("publicationYear")) }
                tvYear.text = year.ifBlank { "Belum tersedia" }

                val rawPages = readFlexibleText(doc.get("pages"))
                    .ifBlank { readFlexibleText(doc.get("pageCount")) }
                tvPages.text = when {
                    rawPages.isBlank() -> "Belum tersedia"
                    rawPages.all { it.isDigit() } -> "$rawPages halaman"
                    else -> rawPages
                }

                val language = doc.getString("language")?.trim().orEmpty()
                tvLanguage.text = language.ifBlank { "Belum tersedia" }

                val synopsis = doc.getString("synopsis")?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: doc.getString("description")?.trim().orEmpty()
                tvSynopsis.text = synopsis.ifBlank { "Sinopsis belum tersedia untuk buku ini." }

                val code = doc.getString("bookCode")?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: doc.getString("code")?.trim()?.takeIf { it.isNotBlank() }
                    ?: doc.getString("shelfLocation")?.trim()?.takeIf { it.isNotBlank() }
                    ?: doc.getString("rack")?.trim()?.takeIf { it.isNotBlank() }
                tvShelfInfo.text = formatShortCollectionCode(code)

                val remotePdfUrl = doc.getString("pdfUrl")?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: doc.getString("pdf_url")?.trim().orEmpty()
                if (remotePdfUrl.isNotBlank()) {
                    pdfUrl = remotePdfUrl
                }

                val status = doc.getString("status")?.trim()?.uppercase(Locale.getDefault()).orEmpty()
                isArchived = status in setOf("ARCHIVED", "DIARSIPKAN", "INACTIVE", "NONAKTIF")

                val remoteFormats = parseFormats(doc.get("formats"), doc.getString("format") ?: doc.getString("bookFormat") ?: doc.getString("type"))
                if (remoteFormats.isNotEmpty()) {
                    formats = remoteFormats
                }

                val availStockVal = (doc.get("availableStock") as? Number)?.toInt()
                    ?: (doc.get("stock") as? Number)?.toInt()
                firestoreAvailableStock = availStockVal

                val rebuiltAvailable = mutableListOf<String>()
                if (!isArchived) {
                    if (formats.any { it.equals("E-book", true) }) {
                        rebuiltAvailable.add("E-book")
                    }
                    if (formats.any { it.equals("Fisik", true) }) {
                        val stockOk = availStockVal == null || availStockVal > 0
                        if (stockOk) rebuiltAvailable.add("Fisik")
                    }
                }
                sourceAvailableFormats = rebuiltAvailable
                recomputeAvailableFormats()

                val remoteRating = (doc.get("rating") as? Number)?.toDouble()
                val remoteReviewCount = (doc.get("reviewCount") as? Number)?.toInt()
                if (remoteRating != null && remoteRating > 0.0) suppliedRating = remoteRating
                if (remoteReviewCount != null && remoteReviewCount >= 0) suppliedReviewCount = remoteReviewCount

                renderFormatAndAvailabilityBadges()
                renderRatingAndReviews()
                updateRolePreview(actualRole())

                val remoteCover = doc.getString("coverUrl")?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: doc.getString("cover_url")?.trim().orEmpty()
                if (remoteCover.isNotBlank()) {
                    coverUrl = remoteCover
                    loadRemoteCover(remoteCover)
                }
            }
    }

    private fun listenActiveEbookFromFirestore() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (bookId.isBlank()) return

        activeLoanListener?.remove()
        activeLoanListener = firestore.collection("borrowings")
            .whereEqualTo("userId", uid)
            .whereEqualTo("bookId", bookId)
            .addSnapshotListener { snapshots, _ ->
                if (snapshots == null || isFinishing || isDestroyed) return@addSnapshotListener
                val activeStatuses = setOf("ACTIVE", "BORROWED", "APPROVED", "DIPINJAM", "SEDANG DIPINJAM")
                val match = snapshots.documents.firstOrNull { doc ->
                    val status = doc.getString("status")?.uppercase(Locale.ROOT).orEmpty()
                    val format = (doc.getString("format") ?: doc.getString("type")).orEmpty().uppercase(Locale.ROOT)
                    val isEbook = format.contains("EBOOK") || format.contains("E-BOOK") || format.contains("DIGITAL")
                    isEbook && status in activeStatuses
                }
                existingActiveEbookId = match?.id
                updateRolePreview(actualRole())
            }
    }

    private fun listenFavoriteFromFirestore() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank() || bookId.isBlank()) return

        favoriteListener?.remove()
        favoriteListener = firestore.collection("users")
            .document(uid)
            .collection("favorites")
            .document(bookId)
            .addSnapshotListener { doc, error ->
                if (error != null || isFinishing || isDestroyed) return@addSnapshotListener
                isFavorite = doc != null && doc.exists()
                syncLocalFavorite(bookId, isFavorite)
                renderFavoriteButton()
            }
    }

    private fun listenReviewsFromFirestore() {
        if (bookId.isBlank()) return
        reviewsListener?.remove()
        reviewsListener = firestore.collection("reviews")
            .whereEqualTo("bookId", bookId)
            .addSnapshotListener { snapshots, _ ->
                if (snapshots == null || isFinishing || isDestroyed) return@addSnapshotListener
                val docs = snapshots.documents
                if (docs.isEmpty()) {
                    renderRatingAndReviews()
                    return@addSnapshotListener
                }
                val avg = docs.mapNotNull { (it.get("rating") as? Number)?.toDouble() }.average()
                tvRating.text = String.format(Locale.getDefault(), "%.1f", avg)
                tvReviewCount.text = "(${docs.size} ulasan pengguna)"
                val preview = docs.take(3).joinToString("\n\n") { doc ->
                    val rating = (doc.get("rating") as? Number)?.toInt() ?: 0
                    val name = doc.getString("userName").orEmpty().ifBlank { "Pembaca" }
                    val comment = doc.getString("comment").orEmpty().ifBlank { "Tanpa komentar." }
                    "★ $rating/5 • $name\n$comment"
                }
                tvReviewSummary.text = preview
            }
    }

    private fun syncLocalFavorite(id: String, shouldBeFavorite: Boolean) {
        if (id.isBlank()) return
        if (LocalLibraryStore.isFavorite(this, id) != shouldBeFavorite) {
            LocalLibraryStore.toggleFavorite(this, id)
        }
    }

    private fun renderFavoriteButton() {
        btnFavorite.text = if (isFavorite) "♥ Favorit" else "♡ Favorit"
        btnFavorite.strokeWidth = dpToPx(1)
        if (isFavorite) {
            btnFavorite.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.error_container)
            )
            btnFavorite.setTextColor(ContextCompat.getColor(this, R.color.error))
            btnFavorite.strokeColor = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.error)
            )
        } else {
            btnFavorite.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.surface_container_lowest)
            )
            btnFavorite.setTextColor(ContextCompat.getColor(this, R.color.primary))
            btnFavorite.strokeColor = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.border)
            )
        }
    }

    private fun toggleFavoriteInFirestore() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (!UserSession.isLoggedIn(this) || uid.isNullOrBlank()) {
            showMessage("Masuk ke akun untuk menyimpan buku favorit.")
            startActivity(Intent(this, LoginActivity::class.java))
            return
        }
        if (bookId.isBlank()) {
            showMessage("ID buku tidak valid.")
            return
        }
        if (isFavoriteUpdating) return

        isFavoriteUpdating = true
        btnFavorite.isEnabled = false

        val favRef = firestore.collection("users")
            .document(uid)
            .collection("favorites")
            .document(bookId)

        if (isFavorite) {
            favRef.delete()
                .addOnSuccessListener {
                    isFavoriteUpdating = false
                    btnFavorite.isEnabled = true
                    isFavorite = false
                    syncLocalFavorite(bookId, false)
                    renderFavoriteButton()
                    showMessage("Buku dihapus dari favorit.")
                }
                .addOnFailureListener { e ->
                    isFavoriteUpdating = false
                    btnFavorite.isEnabled = true
                    showMessage("Gagal menghapus favorit: ${e.localizedMessage ?: "Cek koneksi/Rules"}")
                }
        } else {
            val payload = hashMapOf<String, Any>(
                "bookId" to bookId,
                "title" to bookTitle.ifBlank { tvBookTitle.text.toString() },
                "author" to bookAuthor.ifBlank { tvBookAuthor.text.toString() },
                "isbn" to bookIsbn,
                "category" to bookCategory,
                "coverUrl" to coverUrl,
                "pdfUrl" to pdfUrl,
                "formats" to formats,
                "availableFormats" to availableFormats,
                "rating" to suppliedRating,
                "reviewCount" to suppliedReviewCount,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            favRef.set(payload, SetOptions.merge())
                .addOnSuccessListener {
                    isFavoriteUpdating = false
                    btnFavorite.isEnabled = true
                    isFavorite = true
                    syncLocalFavorite(bookId, true)
                    renderFavoriteButton()
                    showMessage("Buku ditambahkan ke favorit.")
                }
                .addOnFailureListener { e ->
                    isFavoriteUpdating = false
                    btnFavorite.isEnabled = true
                    showMessage("Gagal menyimpan favorit: ${e.localizedMessage ?: "Cek koneksi/Rules"}")
                }
        }
    }

    private fun readFlexibleText(value: Any?): String {
        return when (value) {
            is Number -> value.toLong().toString()
            is String -> value.trim()
            else -> ""
        }
    }

    private fun parseFormats(listField: Any?, singleField: String?): List<String> {
        val result = linkedSetOf<String>()
        if (listField is List<*>) {
            listField.forEach { item ->
                addNormalizedFormat(result, item?.toString())
            }
        }
        addNormalizedFormat(result, singleField)
        return result.toList()
    }

    private fun addNormalizedFormat(target: MutableSet<String>, raw: String?) {
        val clean = raw?.trim()?.uppercase(Locale.getDefault()).orEmpty()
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

    private fun formatShortCollectionCode(explicitCode: String?): String {
        if (!explicitCode.isNullOrBlank()) return "Kode: $explicitCode"
        if (bookId.isBlank()) return "Koleksi LibSpace"
        val shortId = if (bookId.length > 8) bookId.take(6).uppercase(Locale.getDefault()) else bookId.uppercase(Locale.getDefault())
        return "Kode: #$shortId"
    }

    private fun recomputeAvailableFormats() {
        availableFormats = sourceAvailableFormats.filter { format ->
            !format.equals("Fisik", true) ||
                    ((firestoreAvailableStock == null || firestoreAvailableStock!! > 0) &&
                            LocalLibraryStore.isPhysicalAvailable(this, bookId))
        }
    }

    // ================= COVER LOADER =================

    private fun showCoverPlaceholder(message: String) {
        tvCoverPlaceholder.text = message
        layoutCoverPlaceholder.visibility = View.VISIBLE
        ivBookCover.visibility = View.GONE
    }

    private fun loadRemoteCover(urlString: String) {
        if (!urlString.startsWith("http://", true) && !urlString.startsWith("https://", true)) {
            showCoverPlaceholder("Sampul belum tersedia")
            return
        }
        if (urlString == loadedCoverUrl && ivBookCover.visibility == View.VISIBLE) return

        loadedCoverUrl = urlString
        showCoverPlaceholder("Memuat sampul...")

        imageExecutor.execute {
            val bitmap = downloadScaledBitmap(urlString, maxSizePx = 640)
            runOnUiThread {
                if (isFinishing || isDestroyed || loadedCoverUrl != urlString) return@runOnUiThread
                if (bitmap != null) {
                    ivBookCover.setImageBitmap(bitmap)
                    ivBookCover.visibility = View.VISIBLE
                    layoutCoverPlaceholder.visibility = View.GONE
                } else {
                    loadedCoverUrl = ""
                    showCoverPlaceholder("Sampul belum tersedia")
                }
            }
        }
    }

    private fun downloadScaledBitmap(urlString: String, maxSizePx: Int): Bitmap? {
        var currentUrl = urlString
        repeat(4) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 12000
                    readTimeout = 15000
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
                if (bytes.isEmpty()) return null

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

                var sampleSize = 1
                while ((bounds.outWidth / sampleSize) > maxSizePx ||
                    (bounds.outHeight / sampleSize) > maxSizePx
                ) {
                    sampleSize *= 2
                }

                val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
            } catch (_: Exception) {
                return null
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    // ================= UI RENDER HELPERS =================

    private fun renderFormatAndAvailabilityBadges() {
        val hasEbook = formats.any { it.equals("E-book", true) }
        val hasPhysical = formats.any { it.equals("Fisik", true) }

        tvBookFormat.text = when {
            hasEbook && hasPhysical -> "Fisik & E-book"
            hasEbook -> "E-book"
            hasPhysical -> "Buku Fisik"
            else -> "Koleksi"
        }

        val isAvailable = !isArchived && availableFormats.isNotEmpty()
        if (isArchived) {
            tvAvailability.text = "Diarsipkan"
            cardAvailabilityBadge.setCardBackgroundColor(ContextCompat.getColor(this, R.color.danger_surface_strong))
            tvAvailability.setTextColor(ContextCompat.getColor(this, R.color.danger_text_strong))
        } else if (isAvailable) {
            val stockSuffix = if (hasPhysical && firestoreAvailableStock != null && firestoreAvailableStock!! > 0) {
                " • Stok ${firestoreAvailableStock}"
            } else {
                ""
            }
            tvAvailability.text = "Tersedia$stockSuffix"
            cardAvailabilityBadge.setCardBackgroundColor(ContextCompat.getColor(this, R.color.tertiary_fixed))
            tvAvailability.setTextColor(ContextCompat.getColor(this, R.color.on_tertiary_fixed_variant))
        } else {
            tvAvailability.text = "Tidak Tersedia"
            cardAvailabilityBadge.setCardBackgroundColor(ContextCompat.getColor(this, R.color.danger_surface_strong))
            tvAvailability.setTextColor(ContextCompat.getColor(this, R.color.danger_text_strong))
        }
    }

    private fun renderRatingAndReviews() {
        val localReviewStats = LocalLibraryStore.reviewStats(this, bookId)
        val rating = if (localReviewStats.second > 0) localReviewStats.first else suppliedRating
        val reviewCount = suppliedReviewCount + localReviewStats.second

        tvRating.text = if (rating > 0) {
            String.format(Locale.getDefault(), "%.1f", rating)
        } else {
            "—"
        }

        tvReviewCount.text = if (reviewCount > 0) {
            "($reviewCount ulasan pengguna)"
        } else {
            "Belum ada ulasan"
        }

        val recentReviews = LocalLibraryStore.getReviews(this, bookId).take(3)
        tvReviewSummary.text = if (recentReviews.isNotEmpty()) {
            recentReviews.joinToString("\n\n") { review ->
                "★ ${review.rating}/5\n${review.comment.ifBlank { "Tanpa komentar." }}"
            }
        } else if (reviewCount > 0) {
            "Terdapat $reviewCount ulasan pengguna."
        } else {
            "Belum ada pengguna yang memberikan ulasan."
        }
    }

    // ================= HEADER ACTIONS =================

    private fun setupHeaderActions() {
        btnBack.setOnClickListener {
            finish()
        }

        btnFavorite.setOnClickListener {
            toggleFavoriteInFirestore()
        }

        btnShare.setOnClickListener {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Buku: $bookTitle\nPenulis: $bookAuthor\nLibSpace Library"
                )
            }
            startActivity(Intent.createChooser(shareIntent, "Bagikan Buku"))
        }
    }

    private fun actualRole(): PreviewRole {
        if (!UserSession.isLoggedIn(this)) return PreviewRole.GUEST
        if (UserSession.hasUnpaidFines(this)) return PreviewRole.FINES
        return when (UserSession.membershipStatus(this)) {
            "ACTIVE" -> PreviewRole.ACTIVE
            "EXPIRED" -> PreviewRole.EXPIRED
            else -> PreviewRole.NON_MEMBER
        }
    }

    // ================= BORROW ACTION BUTTONS =================

    private fun setupBorrowActions() {
        btnBorrowEbook.setOnClickListener { handleEbookAction() }
        btnBorrowPhysical.setOnClickListener { handlePhysicalAction() }
    }

    private fun updateRolePreview(role: PreviewRole) {
        currentRole = role

        val hasEbook = formats.any { it.equals("E-book", true) }
        val hasPhysical = formats.any { it.equals("Fisik", true) }
        val ebookAvailable = !isArchived && availableFormats.any { it.equals("E-book", true) }
        val physicalAvailable = !isArchived && availableFormats.any { it.equals("Fisik", true) }

        if (isArchived) {
            showHint("Koleksi ini sedang diarsipkan oleh perpustakaan.")
            configureSingleButton(btnBorrowEbook, "Koleksi Diarsipkan", enabled = false, primary = true)
            btnBorrowPhysical.visibility = View.GONE
            applyButtonMargins(showEbook = true, showPhysical = false)
            return
        }

        if (role == PreviewRole.FINES) {
            showHint("Selesaikan pembayaran denda terlebih dahulu untuk meminjam buku baru.")
            configureSingleButton(btnBorrowEbook, "Ada Denda Belum Lunas", enabled = false, primary = true)
            btnBorrowPhysical.visibility = View.GONE
            applyButtonMargins(showEbook = true, showPhysical = false)
            return
        }

        val showEbook = hasEbook
        val showPhysical = hasPhysical

        if (!showEbook && !showPhysical) {
            showHint(null)
            configureSingleButton(btnBorrowEbook, "Belum Tersedia", enabled = false, primary = true)
            btnBorrowPhysical.visibility = View.GONE
            applyButtonMargins(showEbook = true, showPhysical = false)
            return
        }

        val hasActiveEbook = existingActiveEbookId != null

        when (role) {
            PreviewRole.GUEST -> {
                when {
                    showEbook && !showPhysical -> {
                        showHint("Masuk ke akun untuk meminjam dan membaca E-book ini.")
                        configureSingleButton(btnBorrowEbook, "Masuk untuk Baca E-book", enabled = true, primary = true)
                        btnBorrowPhysical.visibility = View.GONE
                    }
                    showEbook && showPhysical -> {
                        showHint("Masuk untuk akses E-book. Buku fisik dapat dibaca di tempat.")
                        configureSingleButton(btnBorrowEbook, "Masuk (E-book)", enabled = true, primary = true)
                        configureSingleButton(
                            btnBorrowPhysical,
                            if (physicalAvailable) "Baca di Tempat" else "Stok Fisik Habis",
                            enabled = physicalAvailable,
                            primary = false
                        )
                    }
                    else -> {
                        showHint("Buku fisik dapat dibaca langsung di perpustakaan tanpa login.")
                        btnBorrowEbook.visibility = View.GONE
                        configureSingleButton(
                            btnBorrowPhysical,
                            if (physicalAvailable) "Ajukan Baca di Tempat" else "Stok Fisik Habis",
                            enabled = physicalAvailable,
                            primary = true
                        )
                    }
                }
            }

            PreviewRole.ACTIVE -> {
                showHint(null)
                if (showEbook) {
                    val label = when {
                        hasActiveEbook -> "Baca E-book"
                        ebookAvailable -> "Pinjam E-book"
                        else -> "E-book Tidak Tersedia"
                    }
                    configureSingleButton(btnBorrowEbook, label, enabled = hasActiveEbook || ebookAvailable, primary = true)
                } else {
                    btnBorrowEbook.visibility = View.GONE
                }

                if (showPhysical) {
                    val label = if (physicalAvailable) "Pinjam Buku" else "Stok Fisik Habis"
                    configureSingleButton(btnBorrowPhysical, label, enabled = physicalAvailable, primary = !showEbook)
                } else {
                    btnBorrowPhysical.visibility = View.GONE
                }
            }

            PreviewRole.NON_MEMBER, PreviewRole.EXPIRED -> {
                showHint(
                    if (showPhysical && physicalAvailable) {
                        "Buku fisik hanya tersedia untuk dibaca di tempat bagi status akun Anda."
                    } else null
                )
                if (showEbook) {
                    val label = when {
                        hasActiveEbook -> "Baca E-book"
                        ebookAvailable -> "Pinjam E-book"
                        else -> "E-book Tidak Tersedia"
                    }
                    configureSingleButton(btnBorrowEbook, label, enabled = hasActiveEbook || ebookAvailable, primary = true)
                } else {
                    btnBorrowEbook.visibility = View.GONE
                }

                if (showPhysical) {
                    val label = when {
                        !physicalAvailable -> "Stok Fisik Habis"
                        showEbook -> "Baca di Tempat"
                        else -> "Ajukan Baca di Tempat"
                    }
                    configureSingleButton(btnBorrowPhysical, label, enabled = physicalAvailable, primary = !showEbook)
                } else {
                    btnBorrowPhysical.visibility = View.GONE
                }
            }

            PreviewRole.FINES -> Unit
        }

        applyButtonMargins(
            showEbook = btnBorrowEbook.visibility == View.VISIBLE,
            showPhysical = btnBorrowPhysical.visibility == View.VISIBLE
        )
    }

    private fun showHint(text: String?) {
        if (text.isNullOrBlank()) {
            tvActionHint.visibility = View.GONE
        } else {
            tvActionHint.text = text
            tvActionHint.visibility = View.VISIBLE
        }
    }

    private fun configureSingleButton(
        button: MaterialButton,
        label: String,
        enabled: Boolean,
        primary: Boolean
    ) {
        button.visibility = View.VISIBLE
        button.text = label
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.55f

        val bgColor = if (primary) R.color.primary_container else R.color.surface_container_high
        val txtColor = if (primary) R.color.surface_container_lowest else R.color.primary_container

        button.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, bgColor))
        button.setTextColor(ContextCompat.getColor(this, txtColor))
    }

    private fun applyButtonMargins(showEbook: Boolean, showPhysical: Boolean) {
        val gap = dpToPx(5)
        (btnBorrowEbook.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.marginEnd = if (showEbook && showPhysical) gap else 0
            btnBorrowEbook.layoutParams = lp
        }
        (btnBorrowPhysical.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.marginStart = if (showEbook && showPhysical) gap else 0
            btnBorrowPhysical.layoutParams = lp
        }
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    // ================= BORROW ACTIONS (FIRESTORE) =================

    private fun handleEbookAction() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (!UserSession.isLoggedIn(this) || uid.isNullOrBlank()) {
            startActivity(Intent(this, LoginActivity::class.java))
            return
        }
        if (UserSession.hasUnpaidFines(this)) {
            showMessage("Selesaikan pembayaran denda terlebih dahulu.")
            return
        }
        if (existingActiveEbookId != null) {
            openLoanDetail(existingActiveEbookId!!)
            return
        }
        if (isSubmitting) return

        isSubmitting = true
        btnBorrowEbook.isEnabled = false
        btnBorrowEbook.text = "Memproses..."

        firestore.collection("borrowings")
            .whereEqualTo("userId", uid)
            .get()
            .addOnSuccessListener { snapshot ->
                val activeStatuses = setOf("ACTIVE", "BORROWED", "APPROVED", "DIPINJAM", "SEDANG DIPINJAM")
                val activeEbooks = snapshot.documents.filter { doc ->
                    val status = doc.getString("status")?.uppercase(Locale.ROOT).orEmpty()
                    val format = (doc.getString("format") ?: doc.getString("type")).orEmpty().uppercase(Locale.ROOT)
                    val isEbook = format.contains("EBOOK") || format.contains("E-BOOK") || format.contains("DIGITAL")
                    isEbook && status in activeStatuses
                }

                if (activeEbooks.size >= 3) {
                    isSubmitting = false
                    updateRolePreview(actualRole())
                    showMessage("Batas maksimal 3 E-book aktif sudah tercapai.")
                    return@addOnSuccessListener
                }

                val now = System.currentTimeMillis()
                val dueAt = now + (7L * 24 * 60 * 60 * 1000)
                val loanData = hashMapOf(
                    "userId" to uid,
                    "userName" to UserSession.name(this),
                    "userEmail" to (FirebaseAuth.getInstance().currentUser?.email ?: UserSession.email(this)),
                    "bookId" to bookId,
                    "title" to bookTitle,
                    "bookTitle" to bookTitle,
                    "author" to bookAuthor,
                    "coverUrl" to coverUrl,
                    "pdfUrl" to pdfUrl,
                    "type" to "EBOOK",
                    "format" to "EBOOK",
                    "status" to "ACTIVE",
                    "requestedAt" to now,
                    "dueAt" to dueAt,
                    "note" to "Masa akses 7 hari",
                    "createdAt" to FieldValue.serverTimestamp()
                )

                firestore.collection("borrowings")
                    .add(loanData)
                    .addOnSuccessListener { docRef ->
                        isSubmitting = false
                        existingActiveEbookId = docRef.id
                        showMessage("E-book berhasil dipinjam!")
                        openLoanDetail(docRef.id)
                    }
                    .addOnFailureListener { e ->
                        isSubmitting = false
                        updateRolePreview(actualRole())
                        showMessage("Gagal meminjam E-book: ${e.localizedMessage ?: "Periksa koneksi/aturan Firestore"}")
                    }
            }
            .addOnFailureListener { e ->
                isSubmitting = false
                updateRolePreview(actualRole())
                showMessage("Gagal memeriksa kuota pinjaman: ${e.localizedMessage ?: "Periksa koneksi"}")
            }
    }

    private fun handlePhysicalAction() {
        if (UserSession.hasUnpaidFines(this)) {
            showMessage("Selesaikan pembayaran denda terlebih dahulu.")
            return
        }
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val isOnsite = currentRole != PreviewRole.ACTIVE

        if (uid.isNullOrBlank() && isOnsite) {
            val result = LocalLibraryStore.requestOnsite(this, bookId, bookTitle)
            if (result.success) {
                AlertDialog.Builder(this)
                    .setTitle("Pengajuan Baca di Tempat")
                    .setMessage("${result.message}\nKode pengajuan: ${result.loanId ?: "-"}\nTunjukkan kode ini kepada Petugas.")
                    .setPositiveButton("Mengerti", null)
                    .show()
            } else {
                showMessage(result.message)
            }
            return
        }

        if (uid.isNullOrBlank()) {
            startActivity(Intent(this, LoginActivity::class.java))
            return
        }
        if (isSubmitting) return

        isSubmitting = true
        btnBorrowPhysical.isEnabled = false
        btnBorrowPhysical.text = "Memproses..."

        val now = System.currentTimeMillis()
        val loanType = if (isOnsite) "ONSITE" else "PHYSICAL"
        val loanData = hashMapOf(
            "userId" to uid,
            "userName" to UserSession.name(this),
            "userEmail" to (FirebaseAuth.getInstance().currentUser?.email ?: UserSession.email(this)),
            "bookId" to bookId,
            "title" to bookTitle,
            "bookTitle" to bookTitle,
            "author" to bookAuthor,
            "coverUrl" to coverUrl,
            "type" to loanType,
            "format" to loanType,
            "status" to "PENDING",
            "requestedAt" to now,
            "dueAt" to 0L,
            "note" to if (isOnsite) "Menunggu konfirmasi baca di tempat" else "Menunggu verifikasi Petugas",
            "createdAt" to FieldValue.serverTimestamp()
        )

        firestore.collection("borrowings")
            .add(loanData)
            .addOnSuccessListener {
                isSubmitting = false
                showMessage(
                    if (isOnsite) "Pengajuan baca di tempat berhasil dikirim."
                    else "Pengajuan peminjaman buku fisik berhasil dikirim."
                )
                startActivity(Intent(this, BorrowingActivity::class.java))
            }
            .addOnFailureListener { e ->
                isSubmitting = false
                updateRolePreview(actualRole())
                showMessage("Gagal mengirim pengajuan: ${e.localizedMessage ?: "Periksa koneksi/aturan Firestore"}")
            }
    }

    private fun openLoanDetail(loanId: String) {
        startActivity(Intent(this, BorrowDetailActivity::class.java).apply {
            putExtra(BorrowDetailActivity.EXTRA_LOAN_ID, loanId)
        })
    }

    private fun showMessage(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}