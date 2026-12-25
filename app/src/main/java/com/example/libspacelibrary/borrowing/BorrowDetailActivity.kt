package com.example.libspacelibrary.borrowing

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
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
import com.example.libspacelibrary.reader.EbookReaderActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BorrowDetailActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_TYPE = "loan_type"
        const val EXTRA_TITLE = "loan_title"
        const val EXTRA_LOAN_ID = "loan_id"
    }

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val firestore by lazy { FirebaseFirestore.getInstance() }
    private var loanListener: ListenerRegistration? = null
    private var reviewListener: ListenerRegistration? = null
    private var loanId: String = ""
    private var currentBookId: String = ""
    private var currentBookTitle: String = ""
    private var existingReviewRating: Int = 5
    private var existingReviewComment: String = ""
    private var hasExistingReview: Boolean = false

    private val httpClient = OkHttpClient()
    private var coverCall: Call? = null
    private var currentLoadedUrl: String = ""

    private val dateFormatter by lazy {
        SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_borrow_detail)
        UserNavigation.bindBottom(this, "borrow")

        loanId = intent.getStringExtra(EXTRA_LOAN_ID).orEmpty()
        if (loanId.isBlank()) {
            Toast.makeText(this, "ID peminjaman tidak ditemukan.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        findViewById<Button>(R.id.btnLoanBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnCopyLoanId).setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("ID Peminjaman", loanId))
            Toast.makeText(this, "ID peminjaman disalin.", Toast.LENGTH_SHORT).show()
        }

        listenLoanRealtime()
    }

    override fun onDestroy() {
        loanListener?.remove()
        reviewListener?.remove()
        coverCall?.cancel()
        super.onDestroy()
    }

    private fun listenLoanRealtime() {
        loanListener?.remove()
        loanListener = firestore.collection("borrowings")
            .document(loanId)
            .addSnapshotListener { doc, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    Toast.makeText(this, "Gagal memuat detail: ${error.localizedMessage}", Toast.LENGTH_SHORT).show()
                    return@addSnapshotListener
                }
                if (doc == null || !doc.exists()) {
                    Toast.makeText(this, "Data peminjaman tidak ditemukan.", Toast.LENGTH_SHORT).show()
                    finish()
                    return@addSnapshotListener
                }
                renderLoan(doc)
            }
    }

    private fun listenExistingReview(bookId: String) {
        val uid = auth.currentUser?.uid ?: return
        if (bookId.isBlank()) return
        reviewListener?.remove()
        reviewListener = firestore.collection("reviews")
            .document("${uid}_${bookId}")
            .addSnapshotListener { doc, _ ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (doc != null && doc.exists()) {
                    hasExistingReview = true
                    existingReviewRating = ((doc.getLong("rating") ?: 5L).toInt()).coerceIn(1, 5)
                    existingReviewComment = doc.getString("comment").orEmpty()
                } else {
                    hasExistingReview = false
                    existingReviewRating = 5
                    existingReviewComment = ""
                }
                val secondary = findViewById<Button>(R.id.btnLoanSecondary)
                if (secondary.visibility == View.VISIBLE && secondary.text.toString().contains("Ulasan")) {
                    secondary.text = if (hasExistingReview) "★ Edit Ulasan" else "★ Beri Ulasan"
                }
            }
    }

    private fun renderLoan(doc: DocumentSnapshot) {
        val rawFormat = (doc.getString("format") ?: doc.getString("type") ?: doc.getString("loanType"))
            .orEmpty().uppercase(Locale.ROOT)
        val loanType = when {
            rawFormat.contains("EBOOK") || rawFormat.contains("E-BOOK") || rawFormat.contains("DIGITAL") -> "EBOOK"
            rawFormat.contains("ONSITE") || rawFormat.contains("TEMPAT") -> "ONSITE"
            else -> "PHYSICAL"
        }

        val status = (doc.getString("status") ?: "ACTIVE").trim().uppercase(Locale.ROOT)
        val title = doc.getString("title") ?: doc.getString("bookTitle") ?: "Tanpa Judul"
        val bookId = doc.getString("bookId").orEmpty()
        val note = doc.getString("note").orEmpty()
        val extCount = (doc.getLong("extensionCount") ?: 0L).toInt()
        val coverUrl = doc.getString("coverUrl") ?: doc.getString("imageUrl") ?: ""

        if (bookId.isNotBlank() && bookId != currentBookId) {
            currentBookId = bookId
            currentBookTitle = title
            listenExistingReview(bookId)
        } else {
            currentBookTitle = title
        }

        bindDetailCover(bookId, title, coverUrl)

        val requestedAt = readMillis(doc, "requestedAt", "createdAt", "borrowDate")
        val borrowedAt = readMillis(doc, "borrowedAt", "borrowDate", "createdAt")
        val dueAt = readMillis(doc, "dueAt", "dueDate")

        val typeText = when (loanType) {
            "EBOOK" -> "E-book"
            "PHYSICAL" -> "Buku Fisik"
            else -> "Baca di Tempat"
        }
        val statusText = when (status) {
            "ACTIVE", "BORROWED", "DIPINJAM", "SEDANG DIPINJAM" -> "Aktif"
            "PENDING", "MENUNGGU" -> "Menunggu verifikasi Petugas"
            "EXTENSION_PENDING" -> "Menunggu persetujuan perpanjangan"
            "RETURN_REQUESTED" -> "Menunggu konfirmasi pengembalian"
            "APPROVED" -> "Disetujui"
            "RETURNED", "COMPLETED", "SELESAI", "DIKEMBALIKAN" -> "Selesai / Dikembalikan"
            "EXPIRED" -> "Masa akses berakhir"
            "REJECTED", "DITOLAK" -> "Tidak disetujui"
            else -> status
        }

        findViewById<TextView>(R.id.tvLoanDetailType).text = "$typeText • $statusText"
        findViewById<TextView>(R.id.tvLoanDetailTitle).text = title
        findViewById<TextView>(R.id.tvLoanDetailId).text = "#${doc.id.take(10).uppercase(Locale.ROOT)}"

        val dates = when {
            loanType == "EBOOK" -> buildString {
                append("Mulai akses: ${formatDate(borrowedAt)}\n")
                append("Batas akses: ${formatDate(dueAt)}\n")
                append("Perpanjangan otomatis: $extCount/1")
                if (note.isNotBlank()) append("\n$note")
            }
            loanType == "PHYSICAL" && borrowedAt > 0L -> buildString {
                append("Diajukan: ${formatDate(requestedAt)}\n")
                append("Dipinjam: ${formatDate(borrowedAt)}\n")
                append("Jatuh tempo: ${formatDate(dueAt)}\n")
                append("Perpanjangan: $extCount/1")
                if (note.isNotBlank()) append("\n$note")
            }
            else -> "Tanggal pengajuan: ${formatDate(requestedAt)}\n$note"
        }
        findViewById<TextView>(R.id.tvLoanDetailDates).text = dates

        val primary = findViewById<Button>(R.id.btnLoanPrimary)
        val secondary = findViewById<Button>(R.id.btnLoanSecondary)
        primary.setOnClickListener(null)
        secondary.setOnClickListener(null)
        secondary.visibility = View.GONE

        val isActive = status in setOf("ACTIVE", "BORROWED", "DIPINJAM", "SEDANG DIPINJAM")
        val isCompleted = status in setOf("RETURNED", "COMPLETED", "SELESAI", "DIKEMBALIKAN")

        when (loanType) {
            "EBOOK" -> {
                if (isActive) {
                    primary.text = "Lanjut Baca Sekarang"
                    primary.isEnabled = true
                    primary.setOnClickListener {
                        startActivity(Intent(this, EbookReaderActivity::class.java).apply {
                            putExtra(EbookReaderActivity.EXTRA_TITLE, title)
                            putExtra(EbookReaderActivity.EXTRA_BOOK_ID, bookId)
                        })
                    }
                    secondary.visibility = View.VISIBLE
                    secondary.text = "Kembalikan E-book"
                    secondary.setOnClickListener {
                        tampilkanKonfirmasiLibSpace(
                            title = "Kembalikan E-book?",
                            body = "Akses baca untuk buku ini akan diakhiri.",
                            confirmText = "Kembalikan",
                            destructive = true
                        ) {
                            firestore.collection("borrowings").document(doc.id)
                                .update(
                                    mapOf(
                                        "status" to "RETURNED",
                                        "returnedAt" to System.currentTimeMillis(),
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                )
                                .addOnSuccessListener {
                                    Toast.makeText(this, "E-book berhasil dikembalikan.", Toast.LENGTH_LONG).show()
                                }
                                .addOnFailureListener { e ->
                                    Toast.makeText(this, "Gagal: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                                }
                        }
                    }
                } else {
                    primary.text = statusText
                    primary.isEnabled = false
                    if (isCompleted && bookId.isNotBlank()) {
                        secondary.visibility = View.VISIBLE
                        secondary.text = if (hasExistingReview) "★ Edit Ulasan" else "★ Beri Ulasan"
                        secondary.setOnClickListener { showReviewDialog(bookId, title) }
                    }
                }
            }
            "PHYSICAL" -> {
                if (isActive) {
                    primary.text = "Ajukan Pengembalian"
                    primary.isEnabled = true
                    primary.setOnClickListener {
                        tampilkanKonfirmasiLibSpace(
                            title = "Ajukan Pengembalian?",
                            body = "Petugas tetap perlu memeriksa dan mengonfirmasi buku yang dikembalikan.",
                            confirmText = "Kirim",
                            destructive = false
                        ) {
                            firestore.collection("borrowings").document(doc.id)
                                .update(
                                    mapOf(
                                        "status" to "RETURN_REQUESTED",
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                )
                                .addOnSuccessListener {
                                    Toast.makeText(this, "Pengajuan pengembalian dikirim.", Toast.LENGTH_LONG).show()
                                }
                                .addOnFailureListener { e ->
                                    Toast.makeText(this, "Gagal: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                                }
                        }
                    }
                    if (extCount == 0) {
                        secondary.visibility = View.VISIBLE
                        secondary.text = "Ajukan Perpanjangan 7 Hari"
                        secondary.setOnClickListener {
                            tampilkanKonfirmasiLibSpace(
                                title = "Ajukan Perpanjangan?",
                                body = "Masa pinjam buku fisik akan diajukan untuk diperpanjang 7 hari dan menunggu persetujuan Petugas.",
                                confirmText = "Ajukan",
                                destructive = false
                            ) {
                                firestore.collection("borrowings").document(doc.id)
                                    .update(
                                        mapOf(
                                            "status" to "EXTENSION_PENDING",
                                            "extensionStatus" to "pending",
                                            "updatedAt" to FieldValue.serverTimestamp()
                                        )
                                    )
                                    .addOnSuccessListener {
                                        Toast.makeText(this, "Pengajuan perpanjangan dikirim ke Petugas.", Toast.LENGTH_LONG).show()
                                    }
                                    .addOnFailureListener { e ->
                                        Toast.makeText(this, "Gagal: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                                    }
                            }
                        }
                    }
                } else {
                    primary.text = statusText
                    primary.isEnabled = false
                    if (isCompleted && bookId.isNotBlank()) {
                        secondary.visibility = View.VISIBLE
                        secondary.text = if (hasExistingReview) "★ Edit Ulasan" else "★ Beri Ulasan"
                        secondary.setOnClickListener { showReviewDialog(bookId, title) }
                    }
                }
            }
            else -> {
                primary.text = statusText
                primary.isEnabled = false
            }
        }
    }

    private fun tampilkanKonfirmasiLibSpace(
        title: String,
        body: String,
        confirmText: String,
        destructive: Boolean = false,
        onConfirm: () -> Unit
    ) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)

        val card = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(ContextCompat.getColor(context, R.color.white))
            strokeColor = ContextCompat.getColor(context, R.color.border_soft)
            strokeWidth = dp(1)
        }

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
        }

        val tvTitle = TextView(this).apply {
            text = title
            textSize = 16f
            setTextColor(ContextCompat.getColor(context, R.color.on_surface))
            if (boldFont != null) typeface = boldFont
        }

        val tvBody = TextView(this).apply {
            text = body
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(context, R.color.muted))
            if (regularFont != null) typeface = regularFont
            setLineSpacing(dp(3).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }

        val btnCancel = MaterialButton(this).apply {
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
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                marginEnd = dp(8)
            }
            setOnClickListener { dialog.dismiss() }
        }

        val btnConfirm = MaterialButton(this).apply {
            text = confirmText
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textSize = 12f
            cornerRadius = dp(12)
            insetTop = 0
            insetBottom = 0
            elevation = 0f
            setPadding(dp(10), 0, dp(10), 0)
            val bgRes = if (destructive) R.color.error else R.color.primary_container
            backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, bgRes))
            setTextColor(ContextCompat.getColor(context, R.color.white))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1.15f).apply {
                marginStart = dp(8)
            }
            setOnClickListener {
                dialog.dismiss()
                onConfirm()
            }
        }

        actionRow.addView(btnCancel)
        actionRow.addView(btnConfirm)

        inner.addView(tvTitle)
        inner.addView(tvBody)
        inner.addView(actionRow)
        card.addView(inner)
        dialog.setContentView(card)

        val width = (resources.displayMetrics.widthPixels * 0.88f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun showReviewDialog(bookId: String, title: String) {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            Toast.makeText(this, "Silakan masuk untuk memberi ulasan.", Toast.LENGTH_SHORT).show()
            return
        }

        var selectedRating = existingReviewRating.coerceIn(1, 5)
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
            text = if (hasExistingReview) "Edit Ulasan Buku" else "Beri Ulasan Buku"
            textSize = 16f
            setTextColor(ContextCompat.getColor(this@BorrowDetailActivity, R.color.on_surface))
            if (boldFont != null) typeface = boldFont
        })

        root.addView(TextView(this).apply {
            text = title
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@BorrowDetailActivity, R.color.muted))
            if (regularFont != null) typeface = regularFont
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        })

        val starRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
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
                    else ContextCompat.getColor(this@BorrowDetailActivity, R.color.outline)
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
            setText(existingReviewComment)
            textSize = 12.5f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 3
            maxLines = 5
            gravity = Gravity.TOP or Gravity.START
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setTextColor(ContextCompat.getColor(this@BorrowDetailActivity, R.color.on_surface))
            setHintTextColor(ContextCompat.getColor(this@BorrowDetailActivity, R.color.outline))
            if (regularFont != null) typeface = regularFont
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        root.addView(etComment)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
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
                val comment = etComment.text.toString().trim()
                val userName = UserSession.name(this@BorrowDetailActivity).ifBlank {
                    auth.currentUser?.displayName?.takeIf { it.isNotBlank() } ?: "Pembaca"
                }
                val reviewData = hashMapOf<String, Any>(
                    "userId" to uid,
                    "userName" to userName,
                    "bookId" to bookId,
                    "bookTitle" to title,
                    "rating" to selectedRating,
                    "comment" to comment,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!hasExistingReview) {
                    reviewData["createdAt"] = FieldValue.serverTimestamp()
                }
                dialog.dismiss()
                firestore.collection("reviews")
                    .document("${uid}_${bookId}")
                    .set(reviewData, SetOptions.merge())
                    .addOnSuccessListener {
                        Toast.makeText(
                            this@BorrowDetailActivity,
                            if (hasExistingReview) "Ulasan berhasil diperbarui!" else "Terima kasih! Ulasan Anda tersimpan.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .addOnFailureListener { e ->
                        Toast.makeText(
                            this@BorrowDetailActivity,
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

    private fun bindDetailCover(bookId: String, title: String, directUrl: String) {
        val ivCover = findViewById<ImageView>(R.id.ivLoanDetailCover)
        val fallbackRes = resolveFallbackCover(title)

        if (currentLoadedUrl.isBlank()) {
            applyFallbackCover(ivCover, fallbackRes)
        }

        if (directUrl.startsWith("http://", ignoreCase = true) ||
            directUrl.startsWith("https://", ignoreCase = true)
        ) {
            loadRemoteCover(ivCover, directUrl)
            return
        }

        if (bookId.isNotBlank()) {
            firestore.collection("books").document(bookId).get()
                .addOnSuccessListener { bookDoc ->
                    val url = bookDoc.getString("coverUrl") ?: bookDoc.getString("imageUrl") ?: ""
                    if (url.isNotBlank()) {
                        loadRemoteCover(ivCover, url)
                    } else {
                        firestore.collection("ebooks").document(bookId).get()
                            .addOnSuccessListener { ebookDoc ->
                                val eUrl = ebookDoc.getString("coverUrl") ?: ebookDoc.getString("imageUrl") ?: ""
                                if (eUrl.isNotBlank()) loadRemoteCover(ivCover, eUrl)
                            }
                    }
                }
        }
    }

    private fun loadRemoteCover(imageView: ImageView, url: String) {
        if (url == currentLoadedUrl) return
        currentLoadedUrl = url
        coverCall?.cancel()

        val request = runCatching { Request.Builder().url(url).build() }.getOrNull() ?: return
        val call = httpClient.newCall(request)
        coverCall = call

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val bytes = if (res.isSuccessful) runCatching { res.body?.bytes() }.getOrNull() else null
                    val bitmap = bytes?.takeIf { it.isNotEmpty() }?.let {
                        BitmapFactory.decodeByteArray(it, 0, it.size)
                    } ?: return
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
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
            val pad = (22 * resources.displayMetrics.density).toInt()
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

    private fun readMillis(doc: DocumentSnapshot, vararg fields: String): Long {
        for (field in fields) {
            when (val value = doc.get(field)) {
                is Timestamp -> return value.toDate().time
                is Date -> return value.time
                is Number -> if (value.toLong() > 0L) return value.toLong()
            }
        }
        return 0L
    }

    private fun formatDate(millis: Long): String {
        if (millis <= 0L) return "-"
        return dateFormatter.format(Date(millis))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}   