package com.example.libspacelibrary.borrowing

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import com.example.libspacelibrary.R
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.UserSession
import com.example.libspacelibrary.auth.FirebaseAuthRepository
import com.example.libspacelibrary.auth.LoginActivity
import com.example.libspacelibrary.fines.FinesActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class BorrowingActivity : AppCompatActivity() {

    private lateinit var panelEbook: LinearLayout
    private lateinit var panelPhysical: LinearLayout
    private lateinit var panelBorrowHistory: LinearLayout

    private lateinit var btnTabEbook: MaterialButton
    private lateinit var btnTabPhysical: MaterialButton
    private lateinit var btnTabBorrowHistory: MaterialButton

    private lateinit var tvBorrowEbookCount: TextView
    private lateinit var tvBorrowPhysicalCount: TextView
    private lateinit var tvBorrowDueCount: TextView
    private lateinit var fineBanner: View
    private lateinit var tvFineBannerTitle: TextView

    private val firestore by lazy { FirebaseFirestore.getInstance() }
    private var borrowingListener: ListenerRegistration? = null
    private var finesListener: ListenerRegistration? = null
    private var booksListener: ListenerRegistration? = null
    private var ebooksListener: ListenerRegistration? = null

    private val coverUrlByBookId = ConcurrentHashMap<String, String>()
    private val coverUrlByTitle = ConcurrentHashMap<String, String>()
    private var latestLoans: List<LoanItem> = emptyList()

    private val httpClient = OkHttpClient()
    private val activeCoverCalls = ConcurrentHashMap<ImageView, Call>()
    private val coverCache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private data class LoanItem(
        val id: String,
        val bookId: String,
        val title: String,
        val type: String,
        val status: String,
        val dueAt: Long,
        val requestedAt: Long,
        val note: String,
        val coverUrl: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!UserSession.isLoggedIn(this)) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_borrowing)

        panelEbook = findViewById(R.id.panelEbook)
        panelPhysical = findViewById(R.id.panelPhysical)
        panelBorrowHistory = findViewById(R.id.panelBorrowHistory)

        btnTabEbook = findViewById(R.id.btnTabEbook)
        btnTabPhysical = findViewById(R.id.btnTabPhysical)
        btnTabBorrowHistory = findViewById(R.id.btnTabBorrowHistory)

        listOf(btnTabEbook, btnTabPhysical, btnTabBorrowHistory).forEach { btn ->
            btn.setPadding(dp(4), 0, dp(4), 0)
            btn.insetTop = 0
            btn.insetBottom = 0
            btn.minWidth = 0
            btn.minimumWidth = 0
            btn.maxLines = 1
            btn.textSize = 11f
            btn.letterSpacing = 0f
            btn.isAllCaps = false
            btn.gravity = Gravity.CENTER
            btn.layoutParams = (btn.layoutParams as LinearLayout.LayoutParams).apply {
                height = dp(42)
            }
        }

        tvBorrowEbookCount = findViewById(R.id.tvBorrowEbookCount)
        tvBorrowPhysicalCount = findViewById(R.id.tvBorrowPhysicalCount)
        tvBorrowDueCount = findViewById(R.id.tvBorrowDueCount)
        fineBanner = findViewById(R.id.borrowFineBanner)
        tvFineBannerTitle = findViewById(R.id.tvFineBannerTitle)

        btnTabEbook.setOnClickListener { showPanel(panelEbook) }
        btnTabPhysical.setOnClickListener { showPanel(panelPhysical) }
        btnTabBorrowHistory.setOnClickListener { showPanel(panelBorrowHistory) }

        findViewById<View>(R.id.btnOpenFineDetail).setOnClickListener {
            startActivity(Intent(this, FinesActivity::class.java))
        }

        findViewById<TextView>(R.id.tvBorrowGreeting).text = "Peminjaman Saya"

        UserNavigation.bindHeader(this)
        UserNavigation.bindBottom(this, "borrow")

        showPanel(panelEbook)
        startRealtimeListeners()
    }

    override fun onDestroy() {
        borrowingListener?.remove()
        finesListener?.remove()
        booksListener?.remove()
        ebooksListener?.remove()
        activeCoverCalls.values.forEach { it.cancel() }
        activeCoverCalls.clear()
        super.onDestroy()
    }

    private fun startRealtimeListeners() {
        val uid = FirebaseAuthRepository.currentUser()?.uid ?: return

        // Indeks coverUrl dari koleksi books & ebooks agar selalu tampil walau dokumen borrowings belum punya coverUrl
        booksListener?.remove()
        booksListener = firestore.collection("books")
            .addSnapshotListener { snap, _ ->
                if (snap == null || isFinishing || isDestroyed) return@addSnapshotListener
                snap.documents.forEach { doc ->
                    val url = doc.getString("coverUrl") ?: doc.getString("imageUrl") ?: ""
                    val title = doc.getString("title")?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    if (url.isNotBlank()) {
                        coverUrlByBookId[doc.id] = url
                        if (title.isNotBlank()) coverUrlByTitle[title] = url
                    }
                }
                if (latestLoans.isNotEmpty()) renderLoans(latestLoans)
            }

        ebooksListener?.remove()
        ebooksListener = firestore.collection("ebooks")
            .addSnapshotListener { snap, _ ->
                if (snap == null || isFinishing || isDestroyed) return@addSnapshotListener
                snap.documents.forEach { doc ->
                    val url = doc.getString("coverUrl") ?: doc.getString("imageUrl") ?: ""
                    val title = doc.getString("title")?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    val linkedBookId = doc.getString("bookId").orEmpty()
                    if (url.isNotBlank()) {
                        coverUrlByBookId[doc.id] = url
                        if (linkedBookId.isNotBlank()) coverUrlByBookId[linkedBookId] = url
                        if (title.isNotBlank()) coverUrlByTitle[title] = url
                    }
                }
                if (latestLoans.isNotEmpty()) renderLoans(latestLoans)
            }

        borrowingListener?.remove()
        borrowingListener = firestore.collection("borrowings")
            .whereEqualTo("userId", uid)
            .addSnapshotListener { snapshots, error ->
                if (error != null || snapshots == null || isFinishing || isDestroyed) return@addSnapshotListener

                latestLoans = snapshots.documents.map { doc ->
                    val rawFormat = (doc.getString("format") ?: doc.getString("type") ?: doc.getString("loanType"))
                        .orEmpty().uppercase(Locale.ROOT)
                    val normalizedType = when {
                        rawFormat.contains("EBOOK") || rawFormat.contains("E-BOOK") || rawFormat.contains("DIGITAL") -> "EBOOK"
                        rawFormat.contains("ONSITE") || rawFormat.contains("TEMPAT") -> "ONSITE"
                        else -> "PHYSICAL"
                    }
                    val dueAt = when (val v = doc.get("dueAt") ?: doc.get("dueDate")) {
                        is Timestamp -> v.toDate().time
                        is Number -> v.toLong()
                        else -> 0L
                    }
                    val requestedAt = when (val v = doc.get("requestedAt") ?: doc.get("createdAt") ?: doc.get("borrowDate")) {
                        is Timestamp -> v.toDate().time
                        is Number -> v.toLong()
                        else -> 0L
                    }

                    LoanItem(
                        id = doc.id,
                        bookId = doc.getString("bookId").orEmpty(),
                        title = doc.getString("title") ?: doc.getString("bookTitle") ?: "Tanpa Judul",
                        type = normalizedType,
                        status = doc.getString("status")?.uppercase(Locale.ROOT).orEmpty(),
                        dueAt = dueAt,
                        requestedAt = requestedAt,
                        note = doc.getString("note").orEmpty(),
                        coverUrl = doc.getString("coverUrl") ?: doc.getString("imageUrl") ?: ""
                    )
                }.sortedByDescending { it.requestedAt }

                renderLoans(latestLoans)
            }

        finesListener?.remove()
        finesListener = firestore.collection("fines")
            .whereEqualTo("userId", uid)
            .addSnapshotListener { snapshots, error ->
                if (error != null || snapshots == null || isFinishing || isDestroyed) return@addSnapshotListener
                var totalUnpaid = 0L
                for (doc in snapshots.documents) {
                    val status = doc.getString("status")?.uppercase(Locale.ROOT).orEmpty()
                    if (status in setOf("UNPAID", "BELUM LUNAS", "BELUM DIBAYAR", "PENDING")) {
                        totalUnpaid += doc.getLong("amount") ?: 0L
                    }
                }
                if (totalUnpaid > 0L) {
                    val rupiah = NumberFormat.getCurrencyInstance(Locale("id", "ID")).format(totalUnpaid)
                    tvFineBannerTitle.text = "Terdapat Denda Belum Lunas ($rupiah)"
                    fineBanner.visibility = View.VISIBLE
                } else {
                    fineBanner.visibility = View.GONE
                }
            }
    }

    private fun showPanel(selectedPanel: View) {
        panelEbook.visibility = if (selectedPanel == panelEbook) View.VISIBLE else View.GONE
        panelPhysical.visibility = if (selectedPanel == panelPhysical) View.VISIBLE else View.GONE
        panelBorrowHistory.visibility = if (selectedPanel == panelBorrowHistory) View.VISIBLE else View.GONE

        val activeColor = getColor(R.color.primary_container)
        val inactiveColor = getColor(R.color.surface_container_high)
        val activeText = Color.WHITE
        val inactiveText = getColor(R.color.primary_container)

        btnTabEbook.backgroundTintList = ColorStateList.valueOf(if (selectedPanel == panelEbook) activeColor else inactiveColor)
        btnTabPhysical.backgroundTintList = ColorStateList.valueOf(if (selectedPanel == panelPhysical) activeColor else inactiveColor)
        btnTabBorrowHistory.backgroundTintList = ColorStateList.valueOf(if (selectedPanel == panelBorrowHistory) activeColor else inactiveColor)

        btnTabEbook.setTextColor(if (selectedPanel == panelEbook) activeText else inactiveText)
        btnTabPhysical.setTextColor(if (selectedPanel == panelPhysical) activeText else inactiveText)
        btnTabBorrowHistory.setTextColor(if (selectedPanel == panelBorrowHistory) activeText else inactiveText)
    }

    private fun renderLoans(loans: List<LoanItem>) {
        val activeStatuses = setOf("ACTIVE", "BORROWED", "APPROVED", "DIPINJAM", "SEDANG DIPINJAM")
        val physicalActiveStatuses = activeStatuses + setOf("PENDING", "EXTENSION_PENDING", "RETURN_REQUESTED")
        val historyStatuses = setOf("RETURNED", "COMPLETED", "SELESAI", "DIKEMBALIKAN", "EXPIRED", "REJECTED")

        val ebookLoans = loans.filter { it.type == "EBOOK" && it.status in activeStatuses }
        val physicalLoans = loans.filter {
            (it.type == "PHYSICAL" && it.status in physicalActiveStatuses) ||
                    (it.type == "ONSITE" && it.status in setOf("PENDING", "APPROVED", "ACTIVE"))
        }
        val historyLoans = loans.filter { it.status in historyStatuses }

        val now = System.currentTimeMillis()
        val threeDaysMs = 3L * 24 * 60 * 60 * 1000
        val dueSoonCount = (ebookLoans + physicalLoans).count { it.dueAt > 0L && it.dueAt - now <= threeDaysMs }

        tvBorrowEbookCount.text = "${ebookLoans.size} / 3"
        tvBorrowPhysicalCount.text = "${physicalLoans.count { it.type == "PHYSICAL" }} / 3"
        tvBorrowDueCount.text = dueSoonCount.toString()

        btnTabEbook.text = "E-book (${ebookLoans.size})"
        btnTabPhysical.text = "Fisik (${physicalLoans.size})"
        btnTabBorrowHistory.text = "Riwayat (${historyLoans.size})"

        renderLoanPanel(
            panelEbook,
            ebookLoans,
            "Belum ada E-book aktif",
            "E-book yang berhasil dipinjam akan muncul di sini."
        )
        renderLoanPanel(
            panelPhysical,
            physicalLoans,
            "Belum ada pengajuan buku fisik",
            "Pengajuan peminjaman fisik dan baca di tempat akan muncul di sini."
        )
        renderLoanPanel(
            panelBorrowHistory,
            historyLoans,
            "Riwayat masih kosong",
            "Transaksi yang sudah selesai akan muncul di sini."
        )
    }

    private fun renderLoanPanel(
        container: LinearLayout,
        items: List<LoanItem>,
        emptyTitle: String,
        emptyBody: String
    ) {
        container.removeAllViews()
        val fontBold = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val fontRegular = ResourcesCompat.getFont(this, R.font.poppins_regular)

        if (items.isEmpty()) {
            val emptyCard = MaterialCardView(this).apply {
                radius = dp(16).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = getColor(R.color.border_soft)
                setCardBackgroundColor(getColor(R.color.surface_container_lowest))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            emptyCard.addView(
                TextView(this).apply {
                    text = "$emptyTitle\n$emptyBody"
                    textSize = 12f
                    gravity = Gravity.CENTER
                    typeface = fontRegular
                    setTextColor(getColor(R.color.muted))
                    setPadding(dp(20), dp(28), dp(20), dp(28))
                }
            )
            container.addView(emptyCard)
            return
        }

        items.forEach { loan ->
            val statusLabel = when (loan.status) {
                "ACTIVE", "BORROWED", "DIPINJAM", "SEDANG DIPINJAM" -> "Aktif"
                "PENDING" -> "Menunggu Verifikasi"
                "EXTENSION_PENDING" -> "Perpanjangan Diproses"
                "RETURN_REQUESTED" -> "Menunggu Pengembalian"
                "APPROVED" -> "Disetujui"
                "RETURNED", "COMPLETED", "SELESAI", "DIKEMBALIKAN" -> "Selesai"
                "EXPIRED" -> "Masa Akses Berakhir"
                "REJECTED" -> "Tidak Disetujui"
                else -> loan.status
            }

            val typeLabel = when (loan.type) {
                "EBOOK" -> "E-BOOK"
                "PHYSICAL" -> "BUKU FISIK"
                else -> "BACA DI TEMPAT"
            }

            val card = MaterialCardView(this).apply {
                radius = dp(16).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = getColor(R.color.border_soft)
                setCardBackgroundColor(getColor(R.color.surface_container_lowest))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(12)
                }
            }

            val wrapper = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }

            // Baris atas: Cover Buku (kiri) + Info Peminjaman (kanan)
            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val coverCard = MaterialCardView(this).apply {
                radius = dp(10).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = getColor(R.color.border_soft)
                setCardBackgroundColor(getColor(R.color.surface_container_high))
                layoutParams = LinearLayout.LayoutParams(dp(64), dp(92)).apply {
                    marginEnd = dp(12)
                }
            }

            val ivCover = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            coverCard.addView(ivCover)
            bindCoverImage(ivCover, loan)

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }

            infoCol.addView(
                TextView(this).apply {
                    text = "$typeLabel • $statusLabel"
                    textSize = 10.5f
                    typeface = fontBold
                    setTextColor(getColor(R.color.primary_container))
                }
            )

            infoCol.addView(
                TextView(this).apply {
                    text = loan.title
                    textSize = 14f
                    typeface = fontBold
                    maxLines = 2
                    setTextColor(getColor(R.color.on_surface))
                    setPadding(0, dp(3), 0, dp(4))
                }
            )

            val dateText = if (loan.dueAt > 0L) {
                "Jatuh tempo: ${formatDate(loan.dueAt)}"
            } else if (loan.requestedAt > 0L) {
                "Diajukan: ${formatDate(loan.requestedAt)}"
            } else {
                "ID: #${loan.id.take(8).uppercase(Locale.ROOT)}"
            }

            infoCol.addView(
                TextView(this).apply {
                    text = listOf(dateText, loan.note).filter { it.isNotBlank() }.joinToString("\n")
                    textSize = 11f
                    typeface = fontRegular
                    setTextColor(getColor(R.color.muted))
                }
            )

            topRow.addView(coverCard)
            topRow.addView(infoCol)
            wrapper.addView(topRow)

            val btnDetail = MaterialButton(this).apply {
                text = "Lihat Detail"
                isAllCaps = false
                textSize = 12f
                typeface = fontBold
                setTextColor(Color.WHITE)
                setBackgroundColor(getColor(R.color.primary_container))
                cornerRadius = dp(10)
                insetTop = 0
                insetBottom = 0
                setOnClickListener {
                    startActivity(
                        Intent(this@BorrowingActivity, BorrowDetailActivity::class.java).apply {
                            putExtra(BorrowDetailActivity.EXTRA_LOAN_ID, loan.id)
                        }
                    )
                }
            }
            wrapper.addView(
                btnDetail,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(42)
                ).apply {
                    topMargin = dp(12)
                }
            )

            card.addView(wrapper)
            container.addView(card)
        }
    }

    private fun bindCoverImage(imageView: ImageView, loan: LoanItem) {
        val fallbackRes = resolveFallbackCover(loan.title)
        val resolvedUrl = loan.coverUrl.ifBlank {
            coverUrlByBookId[loan.bookId]
                ?: coverUrlByTitle[loan.title.trim().lowercase(Locale.ROOT)]
                ?: ""
        }.trim()

        activeCoverCalls.remove(imageView)?.cancel()
        applyFallbackCover(imageView, fallbackRes)

        if (!resolvedUrl.startsWith("http://", ignoreCase = true) &&
            !resolvedUrl.startsWith("https://", ignoreCase = true)
        ) {
            return
        }

        val cached = coverCache.get(resolvedUrl)
        if (cached != null) {
            imageView.clearColorFilter()
            imageView.setPadding(0, 0, 0, 0)
            imageView.scaleType = ImageView.ScaleType.CENTER_CROP
            imageView.setImageBitmap(cached)
            return
        }

        imageView.tag = resolvedUrl
        val request = runCatching { Request.Builder().url(resolvedUrl).build() }.getOrNull() ?: return
        val call = httpClient.newCall(request)
        activeCoverCalls[imageView] = call

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                activeCoverCalls.remove(imageView, call)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val bytes = if (res.isSuccessful) runCatching { res.body?.bytes() }.getOrNull() else null
                    val bitmap = bytes?.takeIf { it.isNotEmpty() }?.let {
                        BitmapFactory.decodeByteArray(it, 0, it.size)
                    }
                    if (bitmap != null) coverCache.put(resolvedUrl, bitmap)
                    runOnUiThread {
                        activeCoverCalls.remove(imageView, call)
                        if (isFinishing || isDestroyed || imageView.tag != resolvedUrl || bitmap == null) return@runOnUiThread
                        imageView.clearColorFilter()
                        imageView.setPadding(0, 0, 0, 0)
                        imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                        imageView.setImageBitmap(bitmap)
                    }
                }
            }
        })
    }

    private fun applyFallbackCover(imageView: ImageView, resId: Int) {
        if (resId == R.drawable.ic_catalog) {
            val pad = dp(16)
            imageView.setPadding(pad, pad, pad, pad)
            imageView.scaleType = ImageView.ScaleType.CENTER_INSIDE
            imageView.setColorFilter(getColor(R.color.muted))
        } else {
            imageView.clearColorFilter()
            imageView.setPadding(0, 0, 0, 0)
            imageView.scaleType = ImageView.ScaleType.CENTER_CROP
        }
        imageView.setImageResource(resId)
    }

    private fun resolveFallbackCover(title: String): Int {
        val n = title.lowercase(Locale.ROOT)
        return when {
            n.contains("cantik itu luka") -> R.drawable.cover_cantik_itu_luka
            n.contains("janji") -> R.drawable.cover_janji
            n.contains("laut bercerita") -> R.drawable.cover_laut_bercerita
            n.contains("lemon") -> R.drawable.cover_lemon_tree
            n.contains("namaku alam") -> R.drawable.cover_namaku_alam
            n.contains("perempuan") -> R.drawable.cover_perempuan_nol
            n.contains("pulang") -> R.drawable.cover_pulang
            n.contains("ronggeng") -> R.drawable.cover_ronggeng_dukuh_paruk
            else -> R.drawable.ic_catalog
        }
    }

    private fun formatDate(timestamp: Long): String {
        return SimpleDateFormat("dd MMM yyyy", Locale("id", "ID")).format(Date(timestamp))
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}