package com.example.libspacelibrary.petugas

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.example.libspacelibrary.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class TransaksiPeminjamanActivity : AppCompatActivity() {

    private val db by lazy { FirebaseFirestore.getInstance() }
    private val auth by lazy { FirebaseAuth.getInstance() }
    private var pendingLoansListener: ListenerRegistration? = null

    private lateinit var spinnerJenisPeminjaman: Spinner
    private lateinit var etNomorMember: EditText
    private lateinit var btnValidasiMember: MaterialButton
    private lateinit var etNamaMember: EditText
    private lateinit var tvStatusMember: TextView
    private lateinit var tvKuotaMember: TextView

    private lateinit var etKodeBuku: EditText
    private lateinit var btnCariBuku: MaterialButton
    private lateinit var btnScanBuku: MaterialButton
    private lateinit var etJudulBuku: EditText
    private lateinit var tvStokBuku: TextView

    private lateinit var etTanggalPinjam: EditText
    private lateinit var etTanggalKembali: EditText
    private lateinit var tvInfoPetugas: TextView
    private lateinit var btnSimpanPeminjaman: MaterialButton
    private lateinit var btnKembaliDashboard: MaterialButton

    private var tvPendingLoansBadge: TextView? = null
    private var containerPendingLoans: LinearLayout? = null
    private var tvEmptyPendingLoans: TextView? = null

    private var selectedMemberId: String? = null
    private var selectedMemberName: String = ""
    private var selectedBookId: String? = null
    private var selectedBookTitle: String = ""
    private var selectedBookStock: Long = 0

    private val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))
    private val calPinjam = Calendar.getInstance()
    private val calKembali = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 7) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_transaksi_peminjaman)

        PetugasUi.setup(this, "Transaksi", "transaksi")

        initViews()
        setupJenisSpinner()
        setupDefaultDates()
        setupPetugasInfo()
        setupListeners()
        muatAntreanPengajuanRealtime()
    }

    private fun initViews() {
        spinnerJenisPeminjaman = findViewById(R.id.spinnerJenisPeminjaman)
        etNomorMember = findViewById(R.id.etNomorMember)
        btnValidasiMember = findViewById(R.id.btnValidasiMember)
        etNamaMember = findViewById(R.id.etNamaMember)
        tvStatusMember = findViewById(R.id.tvStatusMember)
        tvKuotaMember = findViewById(R.id.tvKuotaMember)

        etKodeBuku = findViewById(R.id.etKodeBuku)
        btnCariBuku = findViewById(R.id.btnCariBuku)
        btnScanBuku = findViewById(R.id.btnScanBuku)
        etJudulBuku = findViewById(R.id.etJudulBuku)
        tvStokBuku = findViewById(R.id.tvStokBuku)

        etTanggalPinjam = findViewById(R.id.etTanggalPinjam)
        etTanggalKembali = findViewById(R.id.etTanggalKembali)
        tvInfoPetugas = findViewById(R.id.tvInfoPetugas)
        btnSimpanPeminjaman = findViewById(R.id.btnSimpanPeminjaman)
        btnKembaliDashboard = findViewById(R.id.btnKembaliDashboard)

        tvPendingLoansBadge = findViewById(R.id.tvPendingLoansBadgeTransaksi)
        containerPendingLoans = findViewById(R.id.containerPendingLoansTransaksi)
        tvEmptyPendingLoans = findViewById(R.id.tvEmptyPendingLoansTransaksi)
    }

    private fun muatAntreanPengajuanRealtime() {
        pendingLoansListener?.remove()
        pendingLoansListener = db.collection("borrowings")
            .addSnapshotListener { snap, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener

                if (error != null) {
                    tvPendingLoansBadge?.text = "Error"
                    containerPendingLoans?.removeAllViews()
                    tvEmptyPendingLoans?.visibility = View.VISIBLE
                    tvEmptyPendingLoans?.text = "Gagal memuat pengajuan: ${error.message}"
                    Toast.makeText(this, "Firestore error: ${error.message}", Toast.LENGTH_LONG).show()
                    return@addSnapshotListener
                }

                if (snap == null) return@addSnapshotListener

                val pendingDocs = snap.documents.filter { doc ->
                    val status = (doc.getString("status") ?: "").trim().uppercase(Locale.ROOT)
                    status == "PENDING" || status == "MENUNGGU" || status == "MENUNGGU VERIFIKASI"
                }

                tvPendingLoansBadge?.text = "${pendingDocs.size} Pengajuan"
                containerPendingLoans?.removeAllViews()

                if (pendingDocs.isEmpty()) {
                    tvEmptyPendingLoans?.visibility = View.VISIBLE
                    tvEmptyPendingLoans?.text = "Tidak ada pengajuan peminjaman / baca di tempat yang menunggu verifikasi."
                } else {
                    tvEmptyPendingLoans?.visibility = View.GONE
                    pendingDocs.forEach { doc ->
                        val userId = doc.getString("userId").orEmpty()
                        val bookId = doc.getString("bookId").orEmpty()
                        val peminjam = doc.getString("userName")
                            ?: doc.getString("borrowerName")
                            ?: "Member"
                        val judulBuku = doc.getString("bookTitle")
                            ?: doc.getString("title")
                            ?: "Buku Perpustakaan"
                        val rawType = (doc.getString("format") ?: doc.getString("type") ?: doc.getString("loanType"))
                            .orEmpty().uppercase(Locale.ROOT)
                        val typeLabel = if (rawType.contains("ONSITE") || rawType.contains("TEMPAT")) {
                            "Baca di Tempat"
                        } else {
                            "Buku Fisik"
                        }
                        val tgl = formatRequestedDate(doc)

                        containerPendingLoans?.addView(
                            buatKartuPengajuan(doc.id, userId, bookId, peminjam, judulBuku, typeLabel, tgl)
                        )
                    }
                }
            }
    }

    private fun buatKartuPengajuan(
        loanId: String,
        userId: String,
        bookId: String,
        peminjam: String,
        judulBuku: String,
        typeLabel: String,
        tglPengajuan: String
    ): View {
        val card = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
            radius = dp(16).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(ContextCompat.getColor(context, R.color.surface_container_lowest))
            strokeColor = ContextCompat.getColor(context, R.color.border_soft)
            strokeWidth = dp(1)
        }

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        val tvBadge = TextView(this).apply {
            text = "$typeLabel • #${loanId.take(8).uppercase(Locale.ROOT)}"
            textSize = 10.5f
            setTextColor(ContextCompat.getColor(context, R.color.primary_container))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
        }

        val tvTitle = TextView(this).apply {
            text = judulBuku
            textSize = 13.5f
            setTextColor(ContextCompat.getColor(context, R.color.on_surface))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }

        val tvDetail = TextView(this).apply {
            text = "Peminjam: $peminjam\nDiajukan: $tglPengajuan"
            textSize = 11f
            setTextColor(ContextCompat.getColor(context, R.color.muted))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_regular)
            setLineSpacing(dp(2).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }

        val btnTolak = MaterialButton(this).apply {
            text = "Tolak"
            isAllCaps = false
            textSize = 12f
            cornerRadius = dp(10)
            insetTop = 0
            insetBottom = 0
            setTextColor(ContextCompat.getColor(context, R.color.danger_text))
            setBackgroundColor(ContextCompat.getColor(context, R.color.danger_soft))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(5)
            }
            setOnClickListener {
                prosesVerifikasi(loanId, userId, bookId, judulBuku, typeLabel, false)
            }
        }

        val btnSetujui = MaterialButton(this).apply {
            text = "Setujui"
            isAllCaps = false
            textSize = 12f
            cornerRadius = dp(10)
            insetTop = 0
            insetBottom = 0
            setTextColor(ContextCompat.getColor(context, R.color.white))
            setBackgroundColor(ContextCompat.getColor(context, R.color.primary_container))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginStart = dp(5)
            }
            setOnClickListener {
                prosesVerifikasi(loanId, userId, bookId, judulBuku, typeLabel, true)
            }
        }

        btnRow.addView(btnTolak)
        btnRow.addView(btnSetujui)
        inner.addView(tvBadge)
        inner.addView(tvTitle)
        inner.addView(tvDetail)
        inner.addView(btnRow)
        card.addView(inner)
        return card
    }

    private fun prosesVerifikasi(
        loanId: String,
        userId: String,
        bookId: String,
        judulBuku: String,
        typeLabel: String,
        disetujui: Boolean
    ) {
        val now = System.currentTimeMillis()
        val due7Days = now + (7L * 24 * 60 * 60 * 1000)
        val updates = if (disetujui) {
            mapOf(
                "status" to "ACTIVE",
                "borrowedAt" to now,
                "dueAt" to due7Days,
                "approvedAt" to now,
                "updatedAt" to FieldValue.serverTimestamp(),
                "note" to "Disetujui oleh Petugas"
            )
        } else {
            mapOf(
                "status" to "REJECTED",
                "updatedAt" to FieldValue.serverTimestamp(),
                "note" to "Ditolak oleh Petugas"
            )
        }

        db.collection("borrowings").document(loanId)
            .update(updates)
            .addOnSuccessListener {
                if (disetujui && bookId.isNotBlank()) {
                    kurangiStokBukuSaatDisetujui(bookId)
                }

                kirimNotifikasiUser(
                    userId = userId,
                    title = if (disetujui) "Pengajuan Disetujui" else "Pengajuan Ditolak",
                    body = if (disetujui) {
                        "$typeLabel untuk buku \"$judulBuku\" telah disetujui Petugas."
                    } else {
                        "Mohon maaf, pengajuan $typeLabel untuk buku \"$judulBuku\" ditolak Petugas."
                    },
                    category = "Peminjaman"
                )
                Toast.makeText(
                    this,
                    if (disetujui) "Pengajuan disetujui & stok diperbarui" else "Pengajuan ditolak & notifikasi terkirim",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .addOnFailureListener { e ->
                Toast.makeText(this, "Gagal memproses: ${e.message}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun kurangiStokBukuSaatDisetujui(bookId: String) {
        val bookRef = db.collection("books").document(bookId)
        db.runTransaction { tx ->
            val snap = tx.get(bookRef)
            if (!snap.exists()) return@runTransaction

            val total = snap.getLong("totalStock") ?: 0L
            val currentAvailable = snap.getLong("availableStock") ?: total
            val currentBorrowedStock = snap.getLong("borrowedStock") ?: 0L
            val currentBorrowCount = snap.getLong("borrowCount") ?: 0L

            val newAvailable = (currentAvailable - 1L).coerceAtLeast(0L)
            val newBorrowedStock = currentBorrowedStock + 1L
            val newBorrowCount = currentBorrowCount + 1L

            tx.update(
                bookRef,
                mapOf(
                    "availableStock" to newAvailable,
                    "borrowedStock" to newBorrowedStock,
                    "borrowCount" to newBorrowCount,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
    }

    private fun kirimNotifikasiUser(userId: String, title: String, body: String, category: String) {
        if (userId.isBlank()) return
        val notif = hashMapOf(
            "userId" to userId,
            "title" to title,
            "body" to body,
            "message" to body,
            "category" to category,
            "read" to false,
            "createdAt" to System.currentTimeMillis()
        )
        db.collection("notifications").add(notif)
    }

    private fun formatRequestedDate(doc: DocumentSnapshot): String {
        val candidates = listOf("requestedAt", "createdAt", "borrowDate")
        for (field in candidates) {
            when (val value = doc.get(field)) {
                is Timestamp -> return dateFormat.format(value.toDate())
                is Number -> if (value.toLong() > 0L) return dateFormat.format(Date(value.toLong()))
                is String -> if (value.isNotBlank()) return value
            }
        }
        return "-"
    }

    private fun setupJenisSpinner() {
        val jenisList = listOf(
            "Pinjam Pulang",
            "Baca di Tempat"
        )
        val adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            jenisList
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent) as TextView
                view.textSize = 12.5f
                view.typeface = ResourcesCompat.getFont(this@TransaksiPeminjamanActivity, R.font.poppins_regular)
                view.setTextColor(ContextCompat.getColor(this@TransaksiPeminjamanActivity, R.color.on_surface))
                view.setPadding(dp(4), 0, dp(4), 0)
                return view
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getDropDownView(position, convertView, parent) as TextView
                view.textSize = 12.5f
                view.typeface = ResourcesCompat.getFont(this@TransaksiPeminjamanActivity, R.font.poppins_regular)
                view.setTextColor(ContextCompat.getColor(this@TransaksiPeminjamanActivity, R.color.on_surface))
                view.setPadding(dp(14), dp(12), dp(14), dp(12))
                return view
            }
        }
        spinnerJenisPeminjaman.adapter = adapter
        spinnerJenisPeminjaman.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = Unit
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun setupDefaultDates() {
        etTanggalPinjam.setText(dateFormat.format(calPinjam.time))
        etTanggalKembali.setText(dateFormat.format(calKembali.time))
    }

    private fun setupPetugasInfo() {
        val email = auth.currentUser?.email ?: "Petugas LibSpace"
        tvInfoPetugas.text = "Petugas Jaga: $email"
    }

    private fun setupListeners() {
        btnValidasiMember.setOnClickListener { validasiMember() }
        btnCariBuku.setOnClickListener { cariBuku() }
        btnScanBuku.setOnClickListener {
            Toast.makeText(this, "Fitur scan barcode siap digunakan.", Toast.LENGTH_SHORT).show()
        }

        etTanggalPinjam.setOnClickListener {
            DatePickerDialog(
                this,
                { _, year, month, day ->
                    calPinjam.set(year, month, day)
                    etTanggalPinjam.setText(dateFormat.format(calPinjam.time))
                },
                calPinjam.get(Calendar.YEAR),
                calPinjam.get(Calendar.MONTH),
                calPinjam.get(Calendar.DAY_OF_MONTH)
            ).show()
        }

        etTanggalKembali.setOnClickListener {
            DatePickerDialog(
                this,
                { _, year, month, day ->
                    calKembali.set(year, month, day)
                    etTanggalKembali.setText(dateFormat.format(calKembali.time))
                },
                calKembali.get(Calendar.YEAR),
                calKembali.get(Calendar.MONTH),
                calKembali.get(Calendar.DAY_OF_MONTH)
            ).show()
        }

        btnSimpanPeminjaman.setOnClickListener { simpanPeminjaman() }
        btnKembaliDashboard.setOnClickListener { finish() }
    }

    private fun validasiMember() {
        val query = etNomorMember.text.toString().trim()
        if (query.isEmpty()) {
            etNomorMember.error = "Masukkan ID, email, atau nama anggota"
            return
        }

        tvStatusMember.text = "Status: Memeriksa..."
        tvStatusMember.setTextColor(ContextCompat.getColor(this, R.color.muted))

        db.collection("users")
            .get()
            .addOnSuccessListener { snap ->
                val doc = snap.documents.firstOrNull { d ->
                    val id = d.id
                    val email = d.getString("email") ?: ""
                    val nama = d.getString("fullName") ?: d.getString("name") ?: ""
                    val memberNo = d.getString("memberNumber") ?: ""
                    id.equals(query, ignoreCase = true) ||
                            email.equals(query, ignoreCase = true) ||
                            memberNo.equals(query, ignoreCase = true) ||
                            nama.equals(query, ignoreCase = true) ||
                            nama.contains(query, ignoreCase = true)
                }

                if (doc == null) {
                    selectedMemberId = null
                    etNamaMember.setText("")
                    tvStatusMember.text = "Status: Tidak ditemukan"
                    tvStatusMember.setTextColor(ContextCompat.getColor(this, R.color.error))
                    tvKuotaMember.text = "Kuota: -"
                    return@addOnSuccessListener
                }

                selectedMemberId = doc.id
                selectedMemberName = doc.getString("fullName") ?: doc.getString("name") ?: "Anggota"
                val status = (doc.getString("status") ?: "aktif").replaceFirstChar { it.uppercase() }
                val kuota = doc.getLong("quotaRemaining") ?: 3L

                etNamaMember.setText(selectedMemberName)
                tvStatusMember.text = "Status: $status"
                tvStatusMember.setTextColor(ContextCompat.getColor(this, R.color.success_text))
                tvKuotaMember.text = "Kuota: $kuota buku"
            }
            .addOnFailureListener { e ->
                tvStatusMember.text = "Gagal: ${e.localizedMessage ?: e.message}"
                tvStatusMember.setTextColor(ContextCompat.getColor(this, R.color.error))
            }
    }

    private fun cariBuku() {
        val query = etKodeBuku.text.toString().trim()
        if (query.isEmpty()) {
            etKodeBuku.error = "Masukkan kode atau judul buku"
            return
        }

        tvStokBuku.text = "Mencari buku..."
        db.collection("books")
            .get()
            .addOnSuccessListener { snap ->
                val doc = snap.documents.firstOrNull { d ->
                    val id = d.id
                    val code = d.getString("code") ?: d.getString("isbn") ?: ""
                    val title = d.getString("title") ?: ""
                    id.equals(query, ignoreCase = true) ||
                            code.equals(query, ignoreCase = true) ||
                            title.contains(query, ignoreCase = true)
                }

                if (doc == null) {
                    selectedBookId = null
                    etJudulBuku.setText("")
                    tvStokBuku.text = "Buku tidak ditemukan."
                    tvStokBuku.setTextColor(ContextCompat.getColor(this, R.color.error))
                    return@addOnSuccessListener
                }

                selectedBookId = doc.id
                selectedBookTitle = doc.getString("title") ?: "Judul Buku"
                selectedBookStock = doc.getLong("availableStock") ?: doc.getLong("totalStock") ?: 0L
                val rack = doc.getString("rack") ?: doc.getString("location") ?: ""

                etJudulBuku.setText(selectedBookTitle)
                tvStokBuku.text = if (rack.isNotBlank()) {
                    "Stok: $selectedBookStock • Rak: $rack"
                } else {
                    "Stok: $selectedBookStock tersedia"
                }
                tvStokBuku.setTextColor(
                    ContextCompat.getColor(
                        this,
                        if (selectedBookStock > 0) R.color.success_text else R.color.error
                    )
                )
            }
            .addOnFailureListener {
                tvStokBuku.text = "Gagal memuat data buku."
                tvStokBuku.setTextColor(ContextCompat.getColor(this, R.color.error))
            }
    }

    private fun simpanPeminjaman() {
        val memberId = selectedMemberId
        val bookId = selectedBookId

        if (memberId.isNullOrEmpty()) {
            Toast.makeText(this, "Validasi anggota terlebih dahulu.", Toast.LENGTH_SHORT).show()
            return
        }
        if (bookId.isNullOrEmpty()) {
            Toast.makeText(this, "Cari dan pilih buku terlebih dahulu.", Toast.LENGTH_SHORT).show()
            return
        }
        if (selectedBookStock <= 0) {
            Toast.makeText(this, "Stok buku sedang habis.", Toast.LENGTH_SHORT).show()
            return
        }

        val jenis = spinnerJenisPeminjaman.selectedItem?.toString() ?: "Pinjam Pulang"
        val data = hashMapOf(
            "userId" to memberId,
            "userName" to selectedMemberName,
            "bookId" to bookId,
            "bookTitle" to selectedBookTitle,
            "loanType" to jenis,
            "status" to "dipinjam",
            "borrowDate" to Timestamp(calPinjam.time),
            "dueDate" to Timestamp(calKembali.time),
            "createdAt" to FieldValue.serverTimestamp(),
            "processedBy" to (auth.currentUser?.uid ?: ""),
            "processedByEmail" to (auth.currentUser?.email ?: "")
        )

        btnSimpanPeminjaman.isEnabled = false
        db.collection("borrowings")
            .add(data)
            .addOnSuccessListener {
                kurangiStokBukuSaatDisetujui(bookId)
                kirimNotifikasiUser(
                    userId = memberId,
                    title = "Peminjaman Baru Tercatat",
                    body = "$jenis untuk buku \"$selectedBookTitle\" telah dicatat oleh Petugas.",
                    category = "Peminjaman"
                )
                Toast.makeText(this, "Peminjaman berhasil disimpan!", Toast.LENGTH_SHORT).show()
                finish()
            }
            .addOnFailureListener { e ->
                btnSimpanPeminjaman.isEnabled = true
                Toast.makeText(this, "Gagal menyimpan: ${e.message}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        pendingLoansListener?.remove()
    }
}