package com.example.libspacelibrary.borrowing

import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.example.libspacelibrary.R
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.UserSession
import com.example.libspacelibrary.auth.FirebaseAuthRepository
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class BorrowHistoryActivity : AppCompatActivity() {

    private lateinit var container: LinearLayout
    private lateinit var tvSubtitle: TextView
    private val firestore by lazy { FirebaseFirestore.getInstance() }
    private val imageExecutor: ExecutorService = Executors.newCachedThreadPool()
    private val bitmapCache = HashMap<String, Bitmap>()

    private var historyListener: ListenerRegistration? = null
    private var reviewsListener: ListenerRegistration? = null
    private var booksListener: ListenerRegistration? = null

    private var rawBorrowDocs: List<DocumentSnapshot> = emptyList()
    private var myReviewsByBookId: Map<String, ExistingReview> = emptyMap()
    private var bookMetaById: Map<String, BookMeta> = emptyMap()

    private data class ExistingReview(
        val docId: String,
        val rating: Int,
        val comment: String
    )

    private data class BookMeta(
        val author: String,
        val category: String,
        val coverUrl: String
    )

    private data class HistoryItem(
        val id: String,
        val bookId: String,
        val title: String,
        val author: String,
        val category: String,
        val coverUrl: String,
        val type: String,
        val status: String,
        val dateMillis: Long
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_borrow_history)

        container = findViewById(R.id.historyLoanContainer)
        tvSubtitle = findViewById(R.id.tvHistorySubtitle)
        findViewById<View>(R.id.btnHistoryBack).setOnClickListener { finish() }

        UserNavigation.bindHeader(this)
        UserNavigation.bindBottom(this, "borrow")

        startRealtimeListeners()
    }

    override fun onDestroy() {
        stopRealtimeListeners()
        imageExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun startRealtimeListeners() {
        stopRealtimeListeners()
        val uid = FirebaseAuthRepository.currentUser()?.uid
        if (uid.isNullOrBlank()) {
            tvSubtitle.text = "Masuk untuk melihat riwayat transaksi"
            renderHistory(emptyList())
            return
        }

        historyListener = firestore.collection("borrowings")
            .whereEqualTo("userId", uid)
            .addSnapshotListener { snapshots, error ->
                if (error != null || isFinishing || isDestroyed) return@addSnapshotListener
                rawBorrowDocs = snapshots?.documents.orEmpty()
                rebuildAndRender()
            }

        reviewsListener = firestore.collection("reviews")
            .whereEqualTo("userId", uid)
            .addSnapshotListener { snapshots, error ->
                if (error != null || isFinishing || isDestroyed) return@addSnapshotListener
                val map = HashMap<String, ExistingReview>()
                snapshots?.documents.orEmpty().forEach { doc ->
                    val bookId = doc.getString("bookId")?.trim().orEmpty()
                    if (bookId.isNotBlank()) {
                        val rating = (doc.get("rating") as? Number)?.toInt()?.coerceIn(1, 5) ?: 5
                        val comment = doc.getString("comment").orEmpty()
                        map[bookId] = ExistingReview(doc.id, rating, comment)
                    }
                }
                myReviewsByBookId = map
                rebuildAndRender()
            }

        booksListener = firestore.collection("books")
            .addSnapshotListener { snapshots, error ->
                if (error != null || isFinishing || isDestroyed) return@addSnapshotListener
                val map = HashMap<String, BookMeta>()
                snapshots?.documents.orEmpty().forEach { doc ->
                    val author = (doc.getString("author") ?: doc.getString("penulis")).orEmpty().trim()
                    val category = (doc.getString("category") ?: doc.getString("kategori")).orEmpty().trim()
                    val coverUrl = listOf(
                        doc.getString("coverUrl"),
                        doc.getString("cover_url"),
                        doc.getString("imageUrl")
                    ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
                    map[doc.id] = BookMeta(author, category, coverUrl)
                }
                bookMetaById = map
                rebuildAndRender()
            }
    }

    private fun stopRealtimeListeners() {
        historyListener?.remove()
        historyListener = null
        reviewsListener?.remove()
        reviewsListener = null
        booksListener?.remove()
        booksListener = null
    }

    private fun rebuildAndRender() {
        val finishedStatuses = setOf(
            "RETURNED", "COMPLETED", "SELESAI", "DIKEMBALIKAN", "EXPIRED", "REJECTED"
        )

        val history = rawBorrowDocs.mapNotNull { doc ->
            val status = doc.getString("status")?.uppercase(Locale.ROOT).orEmpty()
            if (status !in finishedStatuses) return@mapNotNull null

            val rawFormat = (doc.getString("format") ?: doc.getString("type") ?: doc.getString("loanType"))
                .orEmpty().uppercase(Locale.ROOT)
            val type = when {
                rawFormat.contains("EBOOK") || rawFormat.contains("E-BOOK") || rawFormat.contains("DIGITAL") -> "EBOOK"
                rawFormat.contains("ONSITE") || rawFormat.contains("TEMPAT") -> "ONSITE"
                else -> "PHYSICAL"
            }
            val dateMillis = when (
                val v = doc.get("returnedAt") ?: doc.get("updatedAt") ?: doc.get("requestedAt") ?: doc.get("createdAt")
            ) {
                is Timestamp -> v.toDate().time
                is Number -> v.toLong()
                else -> 0L
            }

            val bookId = doc.getString("bookId")?.trim().orEmpty()
            val title = (doc.getString("title") ?: doc.getString("bookTitle") ?: "Tanpa Judul").trim()
            val meta = bookMetaById[bookId]
            val author = (doc.getString("author") ?: meta?.author).orEmpty().ifBlank { "Penulis tidak diketahui" }
            val category = (doc.getString("category") ?: meta?.category).orEmpty().ifBlank { "Koleksi" }
            val coverUrl = listOf(
                doc.getString("coverUrl"),
                doc.getString("cover_url"),
                meta?.coverUrl
            ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

            HistoryItem(
                id = doc.id,
                bookId = bookId,
                title = title,
                author = author,
                category = category,
                coverUrl = coverUrl,
                type = type,
                status = status,
                dateMillis = dateMillis
            )
        }.sortedByDescending { it.dateMillis }

        tvSubtitle.text = "${history.size} transaksi selesai • Sinkron Firestore"
        renderHistory(history)
    }

    private fun renderHistory(history: List<HistoryItem>) {
        container.removeAllViews()
        val fontBold = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val fontRegular = ResourcesCompat.getFont(this, R.font.poppins_regular)

        if (history.isEmpty()) {
            val emptyCard = MaterialCardView(this).apply {
                radius = dp(18).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = getColor(R.color.border)
                setCardBackgroundColor(getColor(R.color.surface_container_lowest))
            }
            emptyCard.addView(TextView(this).apply {
                text = "Belum ada transaksi yang selesai.\nPeminjaman yang sudah dikembalikan atau berakhir akan tercatat di sini."
                textSize = 12f
                typeface = fontRegular
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.muted))
                setPadding(dp(20), dp(32), dp(20), dp(32))
            })
            container.addView(emptyCard)
            return
        }

        history.forEach { loan ->
            val card = MaterialCardView(this).apply {
                radius = dp(18).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = getColor(R.color.border)
                setCardBackgroundColor(getColor(R.color.surface_container_lowest))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(14) }
            }

            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
            }

            val coverCard = MaterialCardView(this).apply {
                radius = dp(12).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = getColor(R.color.border_soft)
                setCardBackgroundColor(getColor(R.color.neutral_surface))
                layoutParams = LinearLayout.LayoutParams(dp(82), dp(116)).apply {
                    marginEnd = dp(14)
                }
            }
            val coverView = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageResource(resolveFallbackCover(loan.title))
            }
            coverCard.addView(coverView)
            if (loan.coverUrl.isNotBlank()) {
                loadCoverIntoView(loan.coverUrl, coverView)
            }
            topRow.addView(coverCard)

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val badgeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val formatLabel = when (loan.type) {
                "EBOOK" -> "E-book"
                "PHYSICAL" -> "Buku Fisik"
                else -> "Baca di Tempat"
            }
            badgeRow.addView(createPillBadge(
                text = formatLabel,
                bgColor = getColor(R.color.libspace_secondary),
                textColor = getColor(R.color.on_secondary_container),
                fontBold = fontBold
            ))

            val isFinished = loan.status in setOf("RETURNED", "COMPLETED", "SELESAI", "DIKEMBALIKAN")
            val statusLabel = when (loan.status) {
                "RETURNED", "COMPLETED", "SELESAI", "DIKEMBALIKAN" -> "Selesai"
                "EXPIRED" -> "Berakhir"
                else -> "Ditolak"
            }
            val statusBg = if (isFinished) R.color.tertiary_fixed else R.color.danger_surface_strong
            val statusFg = if (isFinished) R.color.on_tertiary_fixed_variant else R.color.danger_text_strong
            badgeRow.addView(createPillBadge(
                text = statusLabel,
                bgColor = getColor(statusBg),
                textColor = getColor(statusFg),
                fontBold = fontBold
            ).apply {
                (layoutParams as? LinearLayout.LayoutParams)?.marginStart = dp(6)
            })
            infoCol.addView(badgeRow)

            infoCol.addView(TextView(this).apply {
                text = loan.title
                textSize = 16f
                typeface = fontBold
                setTextColor(getColor(R.color.on_surface))
                maxLines = 2
                setPadding(0, dp(8), 0, dp(2))
            })

            infoCol.addView(TextView(this).apply {
                text = loan.author
                textSize = 12.5f
                typeface = fontRegular
                setTextColor(getColor(R.color.muted))
                maxLines = 1
            })

            val dateStr = if (loan.dateMillis > 0L) {
                SimpleDateFormat("dd MMM yyyy", Locale("id", "ID")).format(Date(loan.dateMillis))
            } else "-"
            infoCol.addView(TextView(this).apply {
                text = "${loan.category} • $dateStr"
                textSize = 11.5f
                typeface = fontRegular
                setTextColor(getColor(R.color.outline))
                setPadding(0, dp(4), 0, 0)
            })

            topRow.addView(infoCol)
            root.addView(topRow)

            root.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(1)
                ).apply {
                    topMargin = dp(14)
                    bottomMargin = dp(12)
                }
                setBackgroundColor(getColor(R.color.border_soft))
            })

            val actionRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val existingReview = if (loan.bookId.isNotBlank()) myReviewsByBookId[loan.bookId] else null
            val canReview = isFinished && loan.bookId.isNotBlank()

            val btnDetail = MaterialButton(this).apply {
                text = "Lihat Detail"
                isAllCaps = false
                letterSpacing = 0f
                textSize = 12.5f
                typeface = fontBold
                insetTop = 0
                insetBottom = 0
                cornerRadius = dp(12)
                backgroundTintList = ColorStateList.valueOf(getColor(R.color.primary_container))
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                    if (canReview) marginEnd = dp(8)
                }
                setOnClickListener {
                    startActivity(Intent(this@BorrowHistoryActivity, BorrowDetailActivity::class.java).apply {
                        putExtra(BorrowDetailActivity.EXTRA_LOAN_ID, loan.id)
                    })
                }
            }
            actionRow.addView(btnDetail)

            if (canReview) {
                val hasReviewed = existingReview != null
                val btnReview = MaterialButton(this).apply {
                    text = if (hasReviewed) "★ ${existingReview!!.rating},0" else "★ Beri Ulasan"
                    isAllCaps = false
                    letterSpacing = 0f
                    textSize = 12.5f
                    typeface = fontBold
                    insetTop = 0
                    insetBottom = 0
                    cornerRadius = dp(12)
                    backgroundTintList = ColorStateList.valueOf(
                        getColor(if (hasReviewed) R.color.tertiary_fixed else R.color.surface_container_high)
                    )
                    setTextColor(
                        getColor(if (hasReviewed) R.color.on_tertiary_fixed_variant else R.color.primary_container)
                    )
                    layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f)
                    setOnClickListener {
                        showReviewDialog(loan.bookId, loan.title, existingReview)
                    }
                }
                actionRow.addView(btnReview)
            }

            root.addView(actionRow)
            card.addView(root)
            container.addView(card)
        }
    }

    private fun createPillBadge(
        text: String,
        bgColor: Int,
        textColor: Int,
        fontBold: Typeface?
    ): MaterialCardView {
        return MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            setCardBackgroundColor(bgColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            addView(TextView(this@BorrowHistoryActivity).apply {
                this.text = text
                textSize = 10.5f
                typeface = fontBold
                setTextColor(textColor)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                includeFontPadding = false
            })
        }
    }

    private fun showReviewDialog(bookId: String, title: String, existing: ExistingReview?) {
        val currentUser = FirebaseAuthRepository.currentUser()
        val uid = currentUser?.uid ?: return

        var selectedRating = (existing?.rating ?: 5).coerceIn(1, 5)
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val card = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(ContextCompat.getColor(context, R.color.white))
            strokeColor = ContextCompat.getColor(context, R.color.border_soft)
            strokeWidth = dp(1)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
        }

        root.addView(TextView(this).apply {
            text = if (existing != null) "Edit Ulasan Buku" else "Beri Ulasan Buku"
            textSize = 16f
            setTextColor(ContextCompat.getColor(this@BorrowHistoryActivity, R.color.on_surface))
            if (boldFont != null) typeface = boldFont
        })

        root.addView(TextView(this).apply {
            text = title
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@BorrowHistoryActivity, R.color.muted))
            if (regularFont != null) typeface = regularFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        })

        val starRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(6)
            }
        }

        val starButtons = mutableListOf<MaterialButton>()
        fun updateStars() {
            starButtons.forEachIndexed { idx, btn ->
                val active = idx < selectedRating
                btn.text = if (active) "★" else "☆"
                btn.setTextColor(
                    if (active) Color.parseColor("#F59E0B")
                    else ContextCompat.getColor(this@BorrowHistoryActivity, R.color.outline)
                )
            }
        }

        for (i in 1..5) {
            val btn = MaterialButton(this).apply {
                textSize = 26f
                insetTop = 0
                insetBottom = 0
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(6), dp(4), dp(6), dp(4))
                backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
                elevation = 0f
                setOnClickListener {
                    selectedRating = i
                    updateStars()
                }
            }
            starButtons.add(btn)
            starRow.addView(btn)
        }
        updateStars()
        root.addView(starRow)

        val etComment = EditText(this).apply {
            hint = "Tulis kesan atau ulasan singkat tentang buku ini..."
            setText(existing?.comment.orEmpty())
            textSize = 12.5f
            inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 3
            maxLines = 5
            gravity = Gravity.TOP or Gravity.START
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setTextColor(ContextCompat.getColor(this@BorrowHistoryActivity, R.color.on_surface))
            setHintTextColor(ContextCompat.getColor(this@BorrowHistoryActivity, R.color.outline))
            if (regularFont != null) typeface = regularFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        root.addView(etComment)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }

        actionRow.addView(MaterialButton(this).apply {
            text = "Batal"
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textSize = 12f
            cornerRadius = dp(12)
            insetTop = 0
            insetBottom = 0
            elevation = 0f
            setPadding(dp(10), 0, dp(10), 0)
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.surface_container_high)
            )
            setTextColor(ContextCompat.getColor(context, R.color.primary))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 0.95f).apply { marginEnd = dp(8) }
            setOnClickListener { dialog.dismiss() }
        })

        actionRow.addView(MaterialButton(this).apply {
            text = "Simpan Ulasan"
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textSize = 12f
            cornerRadius = dp(12)
            insetTop = 0
            insetBottom = 0
            elevation = 0f
            setPadding(dp(10), 0, dp(10), 0)
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.primary_container)
            )
            setTextColor(ContextCompat.getColor(context, R.color.white))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1.45f).apply { marginStart = dp(8) }
            setOnClickListener {
                val commentValue = etComment.text.toString().trim()
                val userName = UserSession.name(this@BorrowHistoryActivity).ifBlank {
                    currentUser.displayName?.takeIf { it.isNotBlank() } ?: "Pembaca"
                }
                val docRef = if (existing != null) {
                    firestore.collection("reviews").document(existing.docId)
                } else {
                    firestore.collection("reviews").document("${uid}_${bookId}")
                }
                val data = hashMapOf<String, Any>(
                    "userId" to uid,
                    "userName" to userName,
                    "bookId" to bookId,
                    "bookTitle" to title,
                    "rating" to selectedRating,
                    "comment" to commentValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (existing == null) {
                    data["createdAt"] = FieldValue.serverTimestamp()
                }
                dialog.dismiss()
                docRef.set(data, SetOptions.merge())
                    .addOnSuccessListener {
                        Toast.makeText(
                            this@BorrowHistoryActivity,
                            if (existing != null) "Ulasan berhasil diperbarui!" else "Terima kasih! Ulasan Anda tersimpan.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .addOnFailureListener { e ->
                        Toast.makeText(
                            this@BorrowHistoryActivity,
                            "Gagal menyimpan ulasan: ${e.localizedMessage}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
        })

        root.addView(actionRow)
        card.addView(root)
        dialog.setContentView(card)

        val width = (resources.displayMetrics.widthPixels * 0.88f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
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

    private fun loadCoverIntoView(urlString: String, target: ImageView) {
        if (!urlString.startsWith("http://", true) && !urlString.startsWith("https://", true)) return
        bitmapCache[urlString]?.let {
            target.setImageBitmap(it)
            return
        }
        target.tag = urlString
        imageExecutor.execute {
            val bitmap = downloadBitmap(urlString, maxSizePx = 360) ?: return@execute
            bitmapCache[urlString] = bitmap
            runOnUiThread {
                if (!isFinishing && !isDestroyed && target.tag == urlString) {
                    target.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun downloadBitmap(urlString: String, maxSizePx: Int): Bitmap? {
        var currentUrl = urlString
        repeat(4) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 10000
                    readTimeout = 12000
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: return null
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    return@repeat
                }
                if (code !in 200..299) return null
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.isEmpty()) return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while ((bounds.outWidth / sample) > maxSizePx || (bounds.outHeight / sample) > maxSizePx) {
                    sample *= 2
                }
                return BitmapFactory.decodeByteArray(
                    bytes, 0, bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            } catch (_: Exception) {
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}