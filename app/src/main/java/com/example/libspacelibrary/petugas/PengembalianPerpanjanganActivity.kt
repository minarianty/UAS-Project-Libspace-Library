package com.example.libspacelibrary.petugas

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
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
import java.util.concurrent.TimeUnit

class PengembalianPerpanjanganActivity : AppCompatActivity() {

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }
    private var extListener: ListenerRegistration? = null

    private lateinit var layoutPengembalian: LinearLayout
    private lateinit var layoutPerpanjangan: LinearLayout

    private lateinit var etCariTransaksi: EditText
    private lateinit var spinnerKondisi: Spinner
    private lateinit var etCatatan: EditText

    private lateinit var tvInfoTransaksi: TextView
    private lateinit var tvRincianDenda: TextView
    private lateinit var tvStatusPerpanjangan: TextView

    private var transaksiDitemukan = false
    private var transaksiSudahDiproses = false
    private var selectedLoanId = ""
    private var selectedBookId = ""
    private var selectedUserId = ""
    private var selectedUserName = ""
    private var selectedBookTitle = ""
    private var hariTerlambat = 0
    private var dendaKeterlambatan = 0

    private var pendingExtensionLoanId = ""
    private var pendingExtensionUserId = ""
    private var pendingExtensionUserName = ""
    private var pendingExtensionBookTitle = ""
    private var pendingExtensionDueMillis = 0L
    private var pendingExtensionDueDate = ""

    private val dateFormat = SimpleDateFormat("dd-MM-yyyy", Locale("id", "ID"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pengembalian_perpanjangan)

        PetugasUi.setup(this, "Pengembalian", "transaksi")

        initViews()
        setupSpinner()
        setupTabs()
        setupButtons()
        resetFormPengembalian()
        muatPermintaanPerpanjanganRealtime()
    }

    private fun initViews() {
        layoutPengembalian = findViewById(R.id.layoutPengembalian)
        layoutPerpanjangan = findViewById(R.id.layoutPerpanjangan)

        etCariTransaksi = findViewById(R.id.etCariTransaksiKembali)
        spinnerKondisi = findViewById(R.id.spinnerKondisiBuku)
        etCatatan = findViewById(R.id.etCatatanPengembalian)

        tvInfoTransaksi = findViewById(R.id.tvInfoTransaksiKembali)
        tvRincianDenda = findViewById(R.id.tvRincianDendaKembali)
        tvStatusPerpanjangan = findViewById(R.id.tvStatusPerpanjanganBudi)
    }

    private fun setupSpinner() {
        val kondisiBuku = listOf(
            "Baik - Tidak ada denda",
            "Rusak Ringan - Rp10.000",
            "Rusak Berat - Rp25.000",
            "Hilang - Biaya penggantian"
        )

        val adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            kondisiBuku
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent) as TextView
                view.textSize = 12.5f
                view.typeface = ResourcesCompat.getFont(
                    this@PengembalianPerpanjanganActivity,
                    R.font.poppins_regular
                )
                view.setTextColor(
                    ContextCompat.getColor(
                        this@PengembalianPerpanjanganActivity,
                        R.color.on_surface
                    )
                )
                view.setPadding(dp(4), 0, dp(4), 0)
                return view
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getDropDownView(position, convertView, parent) as TextView
                view.textSize = 12.5f
                view.typeface = ResourcesCompat.getFont(
                    this@PengembalianPerpanjanganActivity,
                    R.font.poppins_regular
                )
                view.setTextColor(
                    ContextCompat.getColor(
                        this@PengembalianPerpanjanganActivity,
                        R.color.on_surface
                    )
                )
                view.setPadding(dp(14), dp(12), dp(14), dp(12))
                return view
            }
        }
        spinnerKondisi.adapter = adapter

        spinnerKondisi.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                hitungDenda()
            }
        }
    }

    private fun setupTabs() {
        findViewById<Button>(R.id.btnTabPengembalian).setOnClickListener {
            layoutPengembalian.visibility = View.VISIBLE
            layoutPerpanjangan.visibility = View.GONE
        }

        findViewById<Button>(R.id.btnTabPerpanjangan).setOnClickListener {
            layoutPengembalian.visibility = View.GONE
            layoutPerpanjangan.visibility = View.VISIBLE
        }
    }

    private fun setupButtons() {
        findViewById<Button>(R.id.btnKembaliDashboard).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnCariTransaksiKembali).setOnClickListener { cariTransaksi() }
        findViewById<Button>(R.id.btnProsesPengembalian).setOnClickListener { prosesPengembalian() }
        findViewById<Button>(R.id.btnSetujuiPerpanjangan).setOnClickListener { prosesPerpanjangan(true) }
        findViewById<Button>(R.id.btnTolakPerpanjangan).setOnClickListener { prosesPerpanjangan(false) }
    }

    private fun resetFormPengembalian() {
        transaksiDitemukan = false
        transaksiSudahDiproses = false
        selectedLoanId = ""
        selectedBookId = ""
        selectedUserId = ""
        selectedUserName = ""
        selectedBookTitle = ""
        hariTerlambat = 0
        dendaKeterlambatan = 0

        etCariTransaksi.text?.clear()
        etCariTransaksi.error = null
        etCatatan.text?.clear()
        etCatatan.error = null
        spinnerKondisi.setSelection(0, false)

        tvInfoTransaksi.text = "Belum ada transaksi yang dipilih. Cari ID transaksi, nama anggota, atau judul buku."
        hitungDenda()
    }

    private fun cariTransaksi() {
        val keyword = etCariTransaksi.text.toString().trim().removePrefix("#")
        if (keyword.isEmpty()) {
            etCariTransaksi.error = "Masukkan ID transaksi, nama anggota, atau judul buku"
            return
        }

        transaksiDitemukan = false
        transaksiSudahDiproses = false
        selectedLoanId = ""
        selectedBookId = ""
        tvInfoTransaksi.text = "Mencari transaksi di Firestore..."

        db.collection("borrowings").get()
            .addOnSuccessListener { snap ->
                val doc = snap.documents.firstOrNull { d ->
                    val status = (d.getString("status") ?: "").trim().lowercase(Locale.ROOT)
                    val belumKembali = !status.contains("kembali") &&
                            status != "returned" &&
                            status != "completed" &&
                            status != "selesai" &&
                            status != "rejected" &&
                            status != "ditolak"
                    val matchId = d.id.contains(keyword, ignoreCase = true)
                    val matchMember = (d.getString("userName") ?: "").contains(keyword, ignoreCase = true) ||
                            (d.getString("borrowerName") ?: "").contains(keyword, ignoreCase = true) ||
                            (d.getString("memberNumber") ?: "").contains(keyword, ignoreCase = true) ||
                            (d.getString("userId") ?: "").contains(keyword, ignoreCase = true)
                    val matchBook = (d.getString("bookTitle") ?: "").contains(keyword, ignoreCase = true) ||
                            (d.getString("title") ?: "").contains(keyword, ignoreCase = true)
                    belumKembali && (matchId || matchMember || matchBook)
                }

                if (doc == null) {
                    tvInfoTransaksi.text = "Transaksi aktif tidak ditemukan untuk \"$keyword\"."
                    hariTerlambat = 0
                    dendaKeterlambatan = 0
                    hitungDenda()
                    Toast.makeText(this, "Transaksi tidak ditemukan", Toast.LENGTH_SHORT).show()
                    return@addOnSuccessListener
                }

                selectedLoanId = doc.id
                selectedBookId = doc.getString("bookId").orEmpty()
                selectedUserId = doc.getString("userId").orEmpty()
                selectedUserName = doc.getString("userName")
                    ?: doc.getString("borrowerName")
                            ?: "Member"
                selectedBookTitle = doc.getString("bookTitle")
                    ?: doc.getString("title")
                            ?: "Buku Perpustakaan"
                val memberNo = doc.getString("memberNumber") ?: "-"
                val borrowDate = formatFlexibleDate(doc, listOf("borrowDate", "borrowedAt", "requestedAt", "createdAt"))
                val dueDate = formatFlexibleDate(doc, listOf("dueDate", "dueAt"))

                hariTerlambat = hitungHariTerlambat(doc)
                dendaKeterlambatan = hariTerlambat * 2000

                transaksiDitemukan = true
                transaksiSudahDiproses = false

                tvInfoTransaksi.text = """
                    ID Transaksi: #${doc.id.take(10).uppercase(Locale.ROOT)}

                    Anggota: $selectedUserName
                    ID Anggota: $memberNo

                    Buku: $selectedBookTitle
                    Tanggal Pinjam: $borrowDate
                    Jatuh Tempo: $dueDate

                    Keterlambatan: $hariTerlambat hari
                    Denda Keterlambatan: Rp${formatRupiah(dendaKeterlambatan)}
                """.trimIndent()

                hitungDenda()
                Toast.makeText(this, "Transaksi berhasil ditemukan", Toast.LENGTH_SHORT).show()
            }
            .addOnFailureListener { e ->
                tvInfoTransaksi.text = "Gagal memuat transaksi: ${e.message}"
            }
    }

    private fun formatFlexibleDate(doc: DocumentSnapshot, fields: List<String>): String {
        for (field in fields) {
            when (val value = doc.get(field)) {
                is Timestamp -> return dateFormat.format(value.toDate())
                is Number -> if (value.toLong() > 0L) return dateFormat.format(Date(value.toLong()))
                is String -> if (value.isNotBlank()) return value
            }
        }
        return "-"
    }

    private fun hitungHariTerlambat(doc: DocumentSnapshot): Int {
        val dueMillis = getDueMillis(doc)
        if (dueMillis <= 0L) return 0
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val diffMillis = today - dueMillis
        return if (diffMillis > 0L) TimeUnit.MILLISECONDS.toDays(diffMillis).toInt() else 0
    }

    private fun getDueMillis(doc: DocumentSnapshot): Long {
        val rawDueAt = doc.get("dueAt")
        when (rawDueAt) {
            is Timestamp -> return rawDueAt.toDate().time
            is Number -> if (rawDueAt.toLong() > 0L) return rawDueAt.toLong()
        }
        val rawDueDate = doc.get("dueDate")
        when (rawDueDate) {
            is Timestamp -> return rawDueDate.toDate().time
            is Number -> if (rawDueDate.toLong() > 0L) return rawDueDate.toLong()
            is String -> {
                return try {
                    dateFormat.parse(rawDueDate)?.time ?: 0L
                } catch (_: Exception) {
                    0L
                }
            }
        }
        return 0L
    }

    private fun hitungDenda() {
        val dendaTelat = if (transaksiDitemukan) dendaKeterlambatan else 0
        val dendaKondisi = when (spinnerKondisi.selectedItemPosition) {
            1 -> 10000
            2 -> 25000
            else -> 0
        }
        val keteranganKondisi = when (spinnerKondisi.selectedItemPosition) {
            1 -> "Rusak ringan"
            2 -> "Rusak berat"
            3 -> "Hilang - biaya penggantian belum dihitung"
            else -> "Baik"
        }
        val total = dendaTelat + dendaKondisi

        tvRincianDenda.text = """
            RINCIAN DENDA

            Keterlambatan: Rp${formatRupiah(dendaTelat)}
            Kondisi buku ($keteranganKondisi): Rp${formatRupiah(dendaKondisi)}

            Total sementara: Rp${formatRupiah(total)}
        """.trimIndent()
    }

    private fun prosesPengembalian() {
        if (!transaksiDitemukan || selectedLoanId.isEmpty()) {
            Toast.makeText(this, "Cari transaksi terlebih dahulu", Toast.LENGTH_SHORT).show()
            return
        }
        if (transaksiSudahDiproses) {
            Toast.makeText(this, "Transaksi ini sudah diproses", Toast.LENGTH_SHORT).show()
            return
        }

        val kondisi = spinnerKondisi.selectedItem.toString()
        val catatan = etCatatan.text.toString().trim()
        val posisiKondisi = spinnerKondisi.selectedItemPosition
        val dendaKondisi = when (posisiKondisi) {
            1 -> 10000
            2 -> 25000
            else -> 0
        }
        val totalDenda = dendaKeterlambatan + dendaKondisi

        if (posisiKondisi == 3) {
            tampilkanDialogLibSpace(
                title = "Buku Hilang",
                summary = "Buku dinyatakan hilang.\nBiaya penggantian ditentukan oleh petugas yang berwenang.",
                positiveLabel = "Lanjutkan",
                negativeLabel = "Batal",
                isDanger = true
            ) {
                simpanPengembalianKeFirestore(kondisi, catatan, totalDenda, bukuHilang = true)
            }
            return
        }

        tampilkanDialogLibSpace(
            title = "Konfirmasi Pengembalian",
            summary = "Kondisi: $kondisi\nCatatan: ${if (catatan.isEmpty()) "-" else catatan}\nTotal denda: Rp${formatRupiah(totalDenda)}",
            description = "Lanjutkan proses pengembalian buku \"$selectedBookTitle\"?",
            positiveLabel = "Proses",
            negativeLabel = "Batal"
        ) {
            simpanPengembalianKeFirestore(kondisi, catatan, totalDenda, bukuHilang = false)
        }
    }

    private fun simpanPengembalianKeFirestore(
        kondisi: String,
        catatan: String,
        totalDenda: Int,
        bukuHilang: Boolean
    ) {
        val loanId = selectedLoanId
        val bookId = selectedBookId
        val userId = selectedUserId
        val userName = selectedUserName
        val bookTitle = selectedBookTitle
        val telatHari = hariTerlambat

        val updates = mapOf(
            "status" to "RETURNED",
            "returnDate" to dateFormat.format(Calendar.getInstance().time),
            "bookCondition" to kondisi,
            "returnNote" to catatan,
            "returnedBy" to (auth.currentUser?.uid ?: ""),
            "returnedAt" to System.currentTimeMillis(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        db.collection("borrowings").document(loanId)
            .update(updates)
            .addOnSuccessListener {
                transaksiSudahDiproses = true

                if (!bukuHilang && bookId.isNotBlank()) {
                    kembalikanStokBuku(bookId)
                }

                if (totalDenda > 0) {
                    val reasonText = "$kondisi${if (telatHari > 0) " • Terlambat $telatHari hari" else ""}"
                    val fineData = hashMapOf(
                        "loanId" to loanId,
                        "userId" to userId,
                        "userName" to userName,
                        "bookTitle" to bookTitle,
                        "amount" to totalDenda.toLong(),
                        "reason" to reasonText,
                        "status" to "belum_dibayar",
                        "createdAt" to Timestamp.now()
                    )
                    db.collection("fines").add(fineData)

                    kirimNotifikasiUser(
                        userId = userId,
                        title = "Tagihan Denda Baru",
                        body = "Kamu memiliki denda Rp${formatRupiah(totalDenda)} untuk buku \"$bookTitle\" ($reasonText).",
                        category = "Denda"
                    )
                }

                kirimNotifikasiUser(
                    userId = userId,
                    title = "Buku Telah Dikembalikan",
                    body = "Pengembalian buku \"$bookTitle\" telah dikonfirmasi oleh Petugas.",
                    category = "Pengembalian"
                )

                resetFormPengembalian()

                tampilkanDialogLibSpace(
                    title = "Pengembalian Berhasil",
                    summary = "Buku: $bookTitle\nTotal denda: Rp${formatRupiah(totalDenda)}\nStatus: Selesai",
                    description = "Stok buku telah diperbarui otomatis dan form sudah di-reset.",
                    positiveLabel = "Selesai",
                    negativeLabel = null
                )
            }
            .addOnFailureListener { e ->
                Toast.makeText(this, "Gagal menyimpan pengembalian: ${e.message}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun kembalikanStokBuku(bookId: String) {
        val bookRef = db.collection("books").document(bookId)
        db.runTransaction { tx ->
            val snap = tx.get(bookRef)
            if (!snap.exists()) return@runTransaction

            val total = snap.getLong("totalStock") ?: 0L
            val currentAvailable = snap.getLong("availableStock") ?: 0L
            val currentBorrowedStock = snap.getLong("borrowedStock") ?: 0L

            val newAvailable = (currentAvailable + 1L).let { if (total > 0L) it.coerceAtMost(total) else it }
            val newBorrowedStock = (currentBorrowedStock - 1L).coerceAtLeast(0L)

            tx.update(
                bookRef,
                mapOf(
                    "availableStock" to newAvailable,
                    "borrowedStock" to newBorrowedStock,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
    }

    private fun muatPermintaanPerpanjanganRealtime() {
        extListener?.remove()
        extListener = db.collection("borrowings")
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null || isFinishing || isDestroyed) return@addSnapshotListener
                val doc = snap.documents.firstOrNull { d ->
                    val ext = (d.getString("extensionStatus") ?: "").trim().lowercase(Locale.ROOT)
                    ext == "pending" || ext == "menunggu"
                }

                if (doc == null) {
                    pendingExtensionLoanId = ""
                    tvStatusPerpanjangan.text = "Status: Tidak ada permohonan perpanjangan baru"
                    tvStatusPerpanjangan.setTextColor(Color.DKGRAY)
                } else {
                    pendingExtensionLoanId = doc.id
                    pendingExtensionUserId = doc.getString("userId").orEmpty()
                    pendingExtensionUserName = doc.getString("userName")
                        ?: doc.getString("borrowerName")
                                ?: "Member"
                    pendingExtensionBookTitle = doc.getString("bookTitle")
                        ?: doc.getString("title")
                                ?: "Buku Perpustakaan"
                    pendingExtensionDueMillis = getDueMillis(doc)
                    pendingExtensionDueDate = formatFlexibleDate(doc, listOf("dueDate", "dueAt"))
                    tvStatusPerpanjangan.text = "Menunggu: $pendingExtensionUserName • $pendingExtensionBookTitle (Jatuh tempo: $pendingExtensionDueDate)"
                    tvStatusPerpanjangan.setTextColor(Color.rgb(230, 126, 34))
                }
            }
    }

    private fun prosesPerpanjangan(disetujui: Boolean) {
        if (pendingExtensionLoanId.isEmpty()) {
            Toast.makeText(this, "Tidak ada permohonan perpanjangan yang menunggu", Toast.LENGTH_SHORT).show()
            return
        }

        val loanId = pendingExtensionLoanId
        val userId = pendingExtensionUserId
        val userName = pendingExtensionUserName
        val bookTitle = pendingExtensionBookTitle
        val dueMillis = pendingExtensionDueMillis
        val dueDate = pendingExtensionDueDate

        val judul = if (disetujui) "Setujui Perpanjangan" else "Tolak Perpanjangan"
        val pesan = if (disetujui) {
            "Setujui tambahan masa peminjaman selama 7 hari untuk $userName?"
        } else {
            "Apakah kamu yakin ingin menolak permohonan perpanjangan $userName?"
        }

        tampilkanDialogLibSpace(
            title = judul,
            summary = "Anggota: $userName\nBuku: $bookTitle\nJatuh tempo saat ini: $dueDate",
            description = pesan,
            positiveLabel = if (disetujui) "Setujui" else "Tolak",
            negativeLabel = "Batal",
            isDanger = !disetujui
        ) {
            val updates = mutableMapOf<String, Any>(
                "extensionStatus" to if (disetujui) "approved" else "rejected",
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (disetujui) {
                val baseMillis = if (dueMillis > 0L) dueMillis else System.currentTimeMillis()
                val newDueMillis = baseMillis + (7L * 24 * 60 * 60 * 1000)
                updates["dueAt"] = newDueMillis
                updates["dueDate"] = dateFormat.format(Date(newDueMillis))
            }

            db.collection("borrowings").document(loanId)
                .update(updates)
                .addOnSuccessListener {
                    pendingExtensionLoanId = ""
                    pendingExtensionUserId = ""
                    pendingExtensionUserName = ""
                    pendingExtensionBookTitle = ""
                    pendingExtensionDueMillis = 0L
                    pendingExtensionDueDate = ""
                    tvStatusPerpanjangan.text = "Status: Tidak ada permohonan perpanjangan baru"
                    tvStatusPerpanjangan.setTextColor(Color.DKGRAY)

                    kirimNotifikasiUser(
                        userId = userId,
                        title = if (disetujui) "Perpanjangan Disetujui" else "Perpanjangan Ditolak",
                        body = if (disetujui) {
                            "Perpanjangan +7 hari untuk buku \"$bookTitle\" disetujui Petugas."
                        } else {
                            "Permintaan perpanjangan untuk buku \"$bookTitle\" ditolak Petugas."
                        },
                        category = "Perpanjangan"
                    )
                    Toast.makeText(
                        this,
                        if (disetujui) "Perpanjangan berhasil disetujui" else "Permohonan berhasil ditolak",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                .addOnFailureListener {
                    Toast.makeText(this, "Gagal memperbarui perpanjangan", Toast.LENGTH_SHORT).show()
                }
        }
    }

    private fun tampilkanDialogLibSpace(
        title: String,
        summary: String,
        description: String? = null,
        positiveLabel: String,
        negativeLabel: String? = "Batal",
        isDanger: Boolean = false,
        onPositive: (() -> Unit)? = null
    ) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val card = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = dp(4).toFloat()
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
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
        }

        val summaryBox = MaterialCardView(this).apply {
            radius = dp(12).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(ContextCompat.getColor(context, R.color.surface_container_low))
            strokeWidth = 0
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }

        val tvSummary = TextView(this).apply {
            text = summary
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.on_surface))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_regular)
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        summaryBox.addView(tvSummary)

        inner.addView(tvTitle)
        inner.addView(summaryBox)

        if (!description.isNullOrBlank()) {
            val tvDesc = TextView(this).apply {
                text = description
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.muted))
                typeface = ResourcesCompat.getFont(context, R.font.poppins_regular)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
            }
            inner.addView(tvDesc)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }

        if (negativeLabel != null) {
            val btnCancel = MaterialButton(this).apply {
                text = negativeLabel
                isAllCaps = false
                textSize = 12.5f
                cornerRadius = dp(12)
                insetTop = 0
                insetBottom = 0
                setTextColor(ContextCompat.getColor(context, R.color.on_surface))
                setBackgroundColor(ContextCompat.getColor(context, R.color.surface_container_low))
                typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener { dialog.dismiss() }
            }
            btnRow.addView(btnCancel)
        }

        val btnConfirm = MaterialButton(this).apply {
            text = positiveLabel
            isAllCaps = false
            textSize = 12.5f
            cornerRadius = dp(12)
            insetTop = 0
            insetBottom = 0
            setTextColor(
                ContextCompat.getColor(
                    context,
                    if (isDanger) R.color.danger_text else R.color.white
                )
            )
            setBackgroundColor(
                ContextCompat.getColor(
                    context,
                    if (isDanger) R.color.danger_soft else R.color.primary_container
                )
            )
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                if (negativeLabel != null) marginStart = dp(6)
            }
            setOnClickListener {
                dialog.dismiss()
                onPositive?.invoke()
            }
        }
        btnRow.addView(btnConfirm)

        inner.addView(btnRow)
        card.addView(inner)
        dialog.setContentView(card)

        val width = (resources.displayMetrics.widthPixels * 0.88f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun kirimNotifikasiUser(userId: String, title: String, body: String, category: String) {
        val cleanUserId = userId.trim()
        if (cleanUserId.isBlank()) {
            Log.w("LibSpaceNotif", "Skip notif ($category): userId kosong")
            return
        }
        val notif = hashMapOf(
            "userId" to cleanUserId,
            "title" to title,
            "body" to body,
            "message" to body,
            "category" to category,
            "read" to false,
            "createdAt" to System.currentTimeMillis()
        )
        db.collection("notifications")
            .add(notif)
            .addOnFailureListener { e ->
                Log.e("LibSpaceNotif", "Gagal kirim notif ($category): ${e.message}", e)
                Toast.makeText(this, "Notif gagal terkirim: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun formatRupiah(nilai: Int): String {
        return String.format(Locale("id", "ID"), "%,d", nilai).replace(',', '.')
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        extListener?.remove()
    }
}