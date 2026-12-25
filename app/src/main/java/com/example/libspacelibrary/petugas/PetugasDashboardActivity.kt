package com.example.libspacelibrary.petugas

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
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
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PetugasDashboardActivity : AppCompatActivity() {

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }

    private var userListener: ListenerRegistration? = null
    private var loansListener: ListenerRegistration? = null
    private var finesListener: ListenerRegistration? = null
    private var pendingMembersListener: ListenerRegistration? = null

    private val dateFormatter by lazy {
        SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_petugas_dashboard)

        PetugasUi.setup(this, "Dashboard", "dashboard")

        findViewById<View>(R.id.btnAksiVerifikasi)?.setOnClickListener {
            bukaHalaman(DaftarPengajuanMemberActivity::class.java)
        }
        findViewById<View>(R.id.btnAksiPeminjaman)?.setOnClickListener {
            bukaHalaman(TransaksiPeminjamanActivity::class.java)
        }
        findViewById<View>(R.id.btnAksiKembali)?.setOnClickListener {
            bukaHalaman(PengembalianPerpanjanganActivity::class.java)
        }
        findViewById<View>(R.id.btnAksiDenda)?.setOnClickListener {
            bukaHalaman(PengelolaanDendaActivity::class.java)
        }
        findViewById<View>(R.id.btnLaporan)?.setOnClickListener {
            bukaHalaman(LaporanEksporCsvActivity::class.java)
        }

        muatProfilBannerRealtime()
        muatStatistikDanAntreanRealtime()
    }

    private fun muatProfilBannerRealtime() {
        val uid = auth.currentUser?.uid ?: return
        val tvName = findViewById<TextView>(R.id.tvPetugasBannerName)
        val tvMeta = findViewById<TextView>(R.id.tvPetugasBannerMeta)
        val ivPhoto = findViewById<ImageView>(R.id.ivPetugasBannerPhoto)
        val ivHeaderPhoto = findViewById<ImageView>(R.id.ivHeaderAvatar)

        userListener?.remove()
        userListener = db.collection("users").document(uid)
            .addSnapshotListener { doc, _ ->
                if (doc == null || !doc.exists()) return@addSnapshotListener

                val name = doc.getString("fullName")
                    ?: doc.getString("name")
                    ?: "Petugas LibSpace"
                val roleLabel = doc.getString("position")
                    ?: "Petugas Sirkulasi"
                val photoUrl = doc.getString("photoUrl")
                    ?: doc.getString("profilePhotoUrl")
                    ?: ""

                tvName?.text = name
                tvMeta?.text = "$roleLabel • LibSpace Pusat"

                if (photoUrl.isNotBlank()) {
                    if (ivPhoto != null) loadImageFromUrl(photoUrl, ivPhoto)
                    if (ivHeaderPhoto != null) loadImageFromUrl(photoUrl, ivHeaderPhoto)
                }
            }
    }

    private fun muatStatistikDanAntreanRealtime() {
        val tvMemberCount = findViewById<TextView>(R.id.tvStatMemberCount)
        val tvMemberNote = findViewById<TextView>(R.id.tvStatMemberNote)
        val tvPinjamCount = findViewById<TextView>(R.id.tvStatPinjamCount)
        val tvKembaliCount = findViewById<TextView>(R.id.tvStatKembaliCount)
        val tvKembaliNote = findViewById<TextView>(R.id.tvStatKembaliNote)
        val tvDendaTotal = findViewById<TextView>(R.id.tvStatDendaTotal)
        val tvDendaNote = findViewById<TextView>(R.id.tvStatDendaNote)

        val tvPendingLoanBadge = findViewById<TextView>(R.id.tvPendingLoanCountBadge)
        val containerLoans = findViewById<LinearLayout>(R.id.containerPendingLoansPetugas)
        val tvEmptyLoans = findViewById<TextView>(R.id.tvEmptyPendingLoansPetugas)

        val tvPendingMemberBadge = findViewById<TextView>(R.id.tvPendingMemberCountBadge)
        val containerMembers = findViewById<LinearLayout>(R.id.containerPendingMembersPetugas)
        val tvEmptyMembers = findViewById<TextView>(R.id.tvEmptyPendingMembersPetugas)

        val tvPendingExtBadge = findViewById<TextView>(R.id.tvPendingExtensionCountBadge)
        val containerExt = findViewById<LinearLayout>(R.id.containerPendingExtensionsPetugas)
        val tvEmptyExt = findViewById<TextView>(R.id.tvEmptyPendingExtensionsPetugas)

        // 1. Member baru menunggu verifikasi
        pendingMembersListener?.remove()
        pendingMembersListener = db.collection("users")
            .whereEqualTo("role", "user")
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                val pendingDocs = snap.documents.filter { doc ->
                    val status = (doc.getString("memberStatus") ?: doc.getString("status") ?: "")
                        .lowercase(Locale.ROOT)
                    status == "pending" || status == "menunggu" || status == "menunggu verifikasi"
                }

                val pendingCount = pendingDocs.size
                tvMemberCount?.text = pendingCount.toString()
                tvMemberNote?.text = if (pendingCount > 0) "Verifikasi" else "Realtime"
                tvMemberNote?.setTextColor(
                    getColor(if (pendingCount > 0) R.color.error else R.color.primary_container)
                )
                tvPendingMemberBadge?.text = "$pendingCount Pengajuan"

                containerMembers?.removeAllViews()
                if (pendingDocs.isEmpty()) {
                    tvEmptyMembers?.visibility = View.VISIBLE
                } else {
                    tvEmptyMembers?.visibility = View.GONE
                    pendingDocs.take(5).forEach { doc ->
                        val nama = doc.getString("fullName")
                            ?: doc.getString("name")
                            ?: "Pengguna"
                        val email = doc.getString("email") ?: "-"
                        val jenis = doc.getString("identityType")
                            ?: doc.getString("memberType")
                            ?: "Calon Member"
                        val regCode = doc.id.take(8).uppercase(Locale.ROOT)

                        containerMembers?.addView(
                            buatKartuAntreanMember(nama, "$jenis • $email\nID: $regCode")
                        )
                    }
                }
            }

        // 2. Peminjaman Baru (Reminder PENDING), Pengembalian & Perpanjangan (SINKRON KE KOLEKSI borrowings)
        loansListener?.remove()
        loansListener = db.collection("borrowings")
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                var totalDipinjam = 0
                var totalKembali = 0
                var totalTerlambat = 0

                val pendingLoanDocs = mutableListOf<DocumentSnapshot>()
                val pendingExtDocs = mutableListOf<DocumentSnapshot>()

                snap.documents.forEach { doc ->
                    val status = (doc.getString("status") ?: "").lowercase(Locale.ROOT)
                    val extStatus = (doc.getString("extensionStatus") ?: "").lowercase(Locale.ROOT)

                    when {
                        status.contains("kembali") || status == "returned" || status == "completed" || status == "selesai" -> {
                            totalKembali++
                        }
                        status.contains("lambat") || status == "overdue" -> {
                            totalDipinjam++
                            totalTerlambat++
                        }
                        status == "rejected" || status == "ditolak" -> Unit
                        else -> {
                            totalDipinjam++
                        }
                    }

                    if (status == "pending" || status == "menunggu" || status == "menunggu verifikasi") {
                        pendingLoanDocs.add(doc)
                    }

                    if (extStatus == "pending" || extStatus == "menunggu" ||
                        status.contains("perpanjangan") || status == "extension_pending"
                    ) {
                        pendingExtDocs.add(doc)
                    }
                }

                tvPinjamCount?.text = totalDipinjam.toString()
                tvKembaliCount?.text = totalKembali.toString()
                tvKembaliNote?.text = if (totalTerlambat > 0) "$totalTerlambat Terlambat" else "Aktif"

                // Render Reminder Pengajuan Peminjaman / Baca di Tempat
                tvPendingLoanBadge?.text = "${pendingLoanDocs.size} Pengajuan"
                containerLoans?.removeAllViews()
                if (pendingLoanDocs.isEmpty()) {
                    tvEmptyLoans?.visibility = View.VISIBLE
                } else {
                    tvEmptyLoans?.visibility = View.GONE
                    pendingLoanDocs.take(5).forEach { doc ->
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
                        val tglPengajuan = formatFlexibleRequestedDate(doc)
                        containerLoans?.addView(
                            buatKartuPengajuanPinjam(doc.id, peminjam, judulBuku, typeLabel, tglPengajuan)
                        )
                    }
                }

                // Render Antrean Perpanjangan
                tvPendingExtBadge?.text = "${pendingExtDocs.size} Permintaan"
                containerExt?.removeAllViews()
                if (pendingExtDocs.isEmpty()) {
                    tvEmptyExt?.visibility = View.VISIBLE
                } else {
                    tvEmptyExt?.visibility = View.GONE
                    pendingExtDocs.take(5).forEach { doc ->
                        val peminjam = doc.getString("userName")
                            ?: doc.getString("borrowerName")
                            ?: "Member"
                        val judulBuku = doc.getString("bookTitle")
                            ?: doc.getString("title")
                            ?: "Buku Perpustakaan"
                        val jatuhTempo = formatFlexibleDate(doc)
                        containerExt?.addView(
                            buatKartuPerpanjangan(doc.id, peminjam, judulBuku, jatuhTempo)
                        )
                    }
                }
            }

        // 3. Denda Kasir
        finesListener?.remove()
        finesListener = db.collection("fines")
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                var totalBelumBayar = 0L
                var jumlahTagihan = 0

                snap.documents.forEach { doc ->
                    val status = (doc.getString("status") ?: "").lowercase(Locale.ROOT)
                    val amount = doc.getLong("amount") ?: 0L
                    if (!status.contains("lunas") && status != "paid") {
                        totalBelumBayar += amount
                        jumlahTagihan++
                    }
                }

                val rupiah = NumberFormat.getCurrencyInstance(Locale("in", "ID"))
                tvDendaTotal?.text = rupiah.format(totalBelumBayar).replace(",00", "")
                tvDendaNote?.text = "$jumlahTagihan tagihan"
            }
    }

    private fun formatFlexibleRequestedDate(doc: DocumentSnapshot): String {
        val candidates = listOf("requestedAt", "createdAt", "borrowDate")
        for (field in candidates) {
            when (val value = doc.get(field)) {
                is Timestamp -> return dateFormatter.format(value.toDate())
                is Number -> if (value.toLong() > 0L) return dateFormatter.format(Date(value.toLong()))
                is String -> if (value.isNotBlank()) return value
            }
        }
        return "-"
    }

    private fun formatFlexibleDate(doc: DocumentSnapshot): String {
        val rawDueDate = doc.get("dueDate")
        when (rawDueDate) {
            is Timestamp -> return dateFormatter.format(rawDueDate.toDate())
            is String -> if (rawDueDate.isNotBlank()) return rawDueDate
            is Number -> if (rawDueDate.toLong() > 0L) return dateFormatter.format(Date(rawDueDate.toLong()))
        }
        val rawDueAt = doc.get("dueAt")
        when (rawDueAt) {
            is Timestamp -> return dateFormatter.format(rawDueAt.toDate())
            is Number -> if (rawDueAt.toLong() > 0L) return dateFormatter.format(Date(rawDueAt.toLong()))
        }
        return "-"
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    // Reminder saja (tanpa tombol Tolak & Setujui) — tap kartu langsung ke menu Transaksi
    private fun buatKartuPengajuanPinjam(
        loanId: String,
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
            isClickable = true
            isFocusable = true
            setOnClickListener {
                bukaHalaman(TransaksiPeminjamanActivity::class.java)
            }
        }

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val tvBadge = TextView(this).apply {
            text = "$typeLabel • #${loanId.take(8).uppercase(Locale.ROOT)}"
            textSize = 10.5f
            setTextColor(ContextCompat.getColor(context, R.color.primary_container))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val tvReminder = TextView(this).apply {
            text = "Perlu Verifikasi"
            textSize = 10f
            setTextColor(ContextCompat.getColor(context, R.color.on_tertiary_fixed_variant))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.tertiary_fixed))
                cornerRadius = dp(8).toFloat()
            }
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }

        topRow.addView(tvBadge)
        topRow.addView(tvReminder)

        val tvTitle = TextView(this).apply {
            text = judulBuku
            textSize = 13.5f
            setTextColor(ContextCompat.getColor(context, R.color.on_surface))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
        }

        val tvDetail = TextView(this).apply {
            text = "Peminjam: $peminjam • Diajukan: $tglPengajuan\nKetuk untuk memproses di menu Transaksi ›"
            textSize = 11f
            setTextColor(ContextCompat.getColor(context, R.color.muted))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_regular)
            setLineSpacing(dp(2).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
        }

        inner.addView(topRow)
        inner.addView(tvTitle)
        inner.addView(tvDetail)
        card.addView(inner)
        return card
    }

    private fun buatKartuAntreanMember(nama: String, detail: String): View {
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

        val tvName = TextView(this).apply {
            text = nama
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.on_surface))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
        }

        val tvDetail = TextView(this).apply {
            text = detail
            textSize = 11f
            setTextColor(ContextCompat.getColor(context, R.color.muted))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_regular)
            setLineSpacing(dp(2).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
        }

        val btnTinjau = TextView(this).apply {
            text = "Tinjau Berkas"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.primary_container))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.surface_container_high))
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46)
            ).apply {
                topMargin = dp(12)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                bukaHalaman(DaftarPengajuanMemberActivity::class.java)
            }
        }

        inner.addView(tvName)
        inner.addView(tvDetail)
        inner.addView(btnTinjau)
        card.addView(inner)
        return card
    }

    private fun buatKartuPerpanjangan(
        loanId: String,
        peminjam: String,
        judulBuku: String,
        jatuhTempo: String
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

        val tvName = TextView(this).apply {
            text = peminjam
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.on_surface))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
        }

        val tvDetail = TextView(this).apply {
            text = "Jatuh tempo: $jatuhTempo\n$judulBuku\nPermintaan Ekstensi +7 Hari"
            textSize = 11f
            setTextColor(ContextCompat.getColor(context, R.color.muted))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_regular)
            setLineSpacing(dp(2).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }

        val btnTolak = MaterialButton(this).apply {
            text = "Tolak"
            isAllCaps = false
            textSize = 12f
            cornerRadius = dp(10)
            setTextColor(ContextCompat.getColor(context, R.color.danger_text))
            setBackgroundColor(ContextCompat.getColor(context, R.color.danger_soft))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginEnd = dp(5)
            }
            setOnClickListener {
                updateStatusPerpanjangan(loanId, false)
            }
        }

        val btnSetujui = MaterialButton(this).apply {
            text = "Setujui"
            isAllCaps = false
            textSize = 12f
            cornerRadius = dp(10)
            setTextColor(ContextCompat.getColor(context, R.color.white))
            setBackgroundColor(ContextCompat.getColor(context, R.color.primary_container))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginStart = dp(5)
            }
            setOnClickListener {
                updateStatusPerpanjangan(loanId, true)
            }
        }

        btnRow.addView(btnTolak)
        btnRow.addView(btnSetujui)
        inner.addView(tvName)
        inner.addView(tvDetail)
        inner.addView(btnRow)
        card.addView(inner)
        return card
    }

    private fun updateStatusPerpanjangan(loanId: String, disetujui: Boolean) {
        val updates = mapOf(
            "extensionStatus" to if (disetujui) "approved" else "rejected"
        )
        db.collection("borrowings").document(loanId)
            .update(updates)
            .addOnSuccessListener {
                Toast.makeText(
                    this,
                    if (disetujui) "Perpanjangan disetujui (+7 hari)" else "Perpanjangan ditolak",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .addOnFailureListener {
                Toast.makeText(this, "Gagal memperbarui status perpanjangan", Toast.LENGTH_SHORT).show()
            }
    }

    private fun loadImageFromUrl(urlString: String, imageView: ImageView) {
        Thread {
            try {
                val connection = URL(urlString).openConnection() as HttpURLConnection
                connection.doInput = true
                connection.connectTimeout = 5000
                connection.readTimeout = 5000
                connection.connect()
                val bitmap = BitmapFactory.decodeStream(connection.inputStream)
                connection.disconnect()
                if (bitmap != null && !isFinishing && !isDestroyed) {
                    runOnUiThread {
                        imageView.setImageBitmap(bitmap)
                        imageView.imageTintList = null
                    }
                }
            } catch (_: Exception) {
                // Jika gagal memuat, tetap gunakan ikon default
            }
        }.start()
    }

    private fun bukaHalaman(activity: Class<out Activity>) {
        startActivity(Intent(this, activity))
    }

    override fun onDestroy() {
        super.onDestroy()
        userListener?.remove()
        loansListener?.remove()
        finesListener?.remove()
        pendingMembersListener?.remove()
    }
}