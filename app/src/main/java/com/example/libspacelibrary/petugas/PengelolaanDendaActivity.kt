package com.example.libspacelibrary.petugas

import android.app.AlertDialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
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
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Locale

class PengelolaanDendaActivity : AppCompatActivity() {

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }
    private var finesListener: ListenerRegistration? = null

    private lateinit var tvTotalDendaBelumBayar: TextView
    private lateinit var tvJumlahTagihanBelumBayar: TextView
    private lateinit var tvTotalDendaLunas: TextView
    private lateinit var tvJumlahTagihanLunas: TextView

    private lateinit var etCariDenda: EditText
    private lateinit var btnFilterDendaSemua: MaterialButton
    private lateinit var btnFilterDendaBelum: MaterialButton
    private lateinit var btnFilterDendaLunas: MaterialButton

    private lateinit var tvJumlahDenda: TextView
    private lateinit var containerDaftarDenda: LinearLayout
    private lateinit var tvEmptyDenda: TextView
    private lateinit var btnKembaliDashboard: MaterialButton

    private data class ItemDenda(
        val id: String,
        val userName: String,
        val bookTitle: String,
        val amount: Long,
        val reason: String,
        val status: String,
        val tanggal: String,
        val rawMillis: Long
    )

    private val semuaDenda = mutableListOf<ItemDenda>()
    private var filterStatus = "Semua"
    private val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pengelolaan_denda)

        PetugasUi.setup(this, "Denda", "denda")

        initViews()
        setupListeners()
        updateTabStyle()
        muatDendaRealtime()
    }

    private fun initViews() {
        tvTotalDendaBelumBayar = findViewById(R.id.tvTotalDendaBelumBayar)
        tvJumlahTagihanBelumBayar = findViewById(R.id.tvJumlahTagihanBelumBayar)
        tvTotalDendaLunas = findViewById(R.id.tvTotalDendaLunas)
        tvJumlahTagihanLunas = findViewById(R.id.tvJumlahTagihanLunas)

        etCariDenda = findViewById(R.id.etCariDenda)
        btnFilterDendaSemua = findViewById(R.id.btnFilterDendaSemua)
        btnFilterDendaBelum = findViewById(R.id.btnFilterDendaBelum)
        btnFilterDendaLunas = findViewById(R.id.btnFilterDendaLunas)

        tvJumlahDenda = findViewById(R.id.tvJumlahDenda)
        containerDaftarDenda = findViewById(R.id.containerDaftarDenda)
        tvEmptyDenda = findViewById(R.id.tvEmptyDenda)
        btnKembaliDashboard = findViewById(R.id.btnKembaliDashboard)
    }

    private fun setupListeners() {
        btnFilterDendaSemua.setOnClickListener {
            filterStatus = "Semua"
            updateTabStyle()
            terapkanFilter()
        }
        btnFilterDendaBelum.setOnClickListener {
            filterStatus = "Belum Lunas"
            updateTabStyle()
            terapkanFilter()
        }
        btnFilterDendaLunas.setOnClickListener {
            filterStatus = "Lunas"
            updateTabStyle()
            terapkanFilter()
        }

        etCariDenda.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                terapkanFilter()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        btnKembaliDashboard.setOnClickListener { finish() }
    }

    private fun updateTabStyle() {
        val tabs = listOf(
            btnFilterDendaSemua to "Semua",
            btnFilterDendaBelum to "Belum Lunas",
            btnFilterDendaLunas to "Lunas"
        )
        tabs.forEach { (btn, status) ->
            val aktif = filterStatus == status
            btn.backgroundTintList = ContextCompat.getColorStateList(
                this,
                if (aktif) R.color.white else android.R.color.transparent
            )
            btn.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (aktif) R.color.primary else R.color.on_surface_variant
                )
            )
            btn.typeface = ResourcesCompat.getFont(
                this,
                if (aktif) R.font.poppins_bold else R.font.poppins_regular
            )
            btn.strokeWidth = if (aktif) dp(1) else 0
            btn.strokeColor = ContextCompat.getColorStateList(this, R.color.border_soft)
        }
    }

    private fun muatDendaRealtime() {
        finesListener?.remove()
        finesListener = db.collection("fines")
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null) {
                    tvJumlahDenda.text = "Gagal memuat data denda."
                    return@addSnapshotListener
                }

                semuaDenda.clear()
                var totalBelumBayar = 0L
                var countBelumBayar = 0
                var totalLunas = 0L
                var countLunas = 0

                snap.documents.forEach { doc ->
                    val amount = doc.getLong("amount")
                        ?: doc.getDouble("amount")?.toLong()
                        ?: 0L
                    val rawStatus = (doc.getString("status") ?: "belum_dibayar").lowercase(Locale.ROOT)
                    val sudahLunas = rawStatus == "lunas" || rawStatus == "paid" || rawStatus == "settled"
                    val statusLabel = if (sudahLunas) "Lunas" else "Belum Lunas"

                    if (sudahLunas) {
                        totalLunas += amount
                        countLunas++
                    } else {
                        totalBelumBayar += amount
                        countBelumBayar++
                    }

                    val ts = doc.getTimestamp("createdAt")?.toDate()
                    val tglStr = if (ts != null) dateFormat.format(ts) else "-"

                    semuaDenda.add(
                        ItemDenda(
                            id = doc.id,
                            userName = doc.getString("userName") ?: "Anggota",
                            bookTitle = doc.getString("bookTitle") ?: "Buku Perpustakaan",
                            amount = amount,
                            reason = doc.getString("reason") ?: "Denda keterlambatan",
                            status = statusLabel,
                            tanggal = tglStr,
                            rawMillis = ts?.time ?: 0L
                        )
                    )
                }

                semuaDenda.sortByDescending { it.rawMillis }

                tvTotalDendaBelumBayar.text = "Rp${formatRupiah(totalBelumBayar)}"
                tvJumlahTagihanBelumBayar.text = "$countBelumBayar tagihan aktif"
                tvTotalDendaLunas.text = "Rp${formatRupiah(totalLunas)}"
                tvJumlahTagihanLunas.text = "$countLunas lunas"

                terapkanFilter()
            }
    }

    private fun terapkanFilter() {
        val keyword = etCariDenda.text.toString().trim().lowercase(Locale.ROOT)

        val hasil = semuaDenda.filter { item ->
            val cocokStatus = filterStatus == "Semua" || item.status.equals(filterStatus, ignoreCase = true)
            val cocokKeyword = keyword.isEmpty() ||
                    item.userName.lowercase(Locale.ROOT).contains(keyword) ||
                    item.bookTitle.lowercase(Locale.ROOT).contains(keyword) ||
                    item.reason.lowercase(Locale.ROOT).contains(keyword)
            cocokStatus && cocokKeyword
        }

        tvJumlahDenda.text = "Menampilkan ${hasil.size} tagihan denda"
        renderDaftarDenda(hasil)
    }

    private fun renderDaftarDenda(list: List<ItemDenda>) {
        containerDaftarDenda.removeAllViews()

        if (list.isEmpty()) {
            tvEmptyDenda.visibility = View.VISIBLE
            return
        }
        tvEmptyDenda.visibility = View.GONE

        list.forEach { item ->
            val card = MaterialCardView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
                radius = dp(16).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = ContextCompat.getColor(this@PengelolaanDendaActivity, R.color.border_soft)
                setCardBackgroundColor(ContextCompat.getColor(this@PengelolaanDendaActivity, R.color.surface_container_lowest))
            }

            val inner = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }

            // Baris atas: Nama Anggota & Nominal
            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            val tvNama = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                text = item.userName
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@PengelolaanDendaActivity, R.color.primary))
                typeface = ResourcesCompat.getFont(this@PengelolaanDendaActivity, R.font.poppins_bold)
            }

            val tvNominal = TextView(this).apply {
                text = "Rp${formatRupiah(item.amount)}"
                textSize = 14f
                setTextColor(
                    ContextCompat.getColor(
                        this@PengelolaanDendaActivity,
                        if (item.status == "Lunas") R.color.success_text else R.color.error
                    )
                )
                typeface = ResourcesCompat.getFont(this@PengelolaanDendaActivity, R.font.poppins_bold)
            }

            topRow.addView(tvNama)
            topRow.addView(tvNominal)

            val tvDetail = TextView(this).apply {
                text = "${item.bookTitle}\n${item.reason} • ${item.tanggal}"
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(this@PengelolaanDendaActivity, R.color.on_surface_variant))
                typeface = ResourcesCompat.getFont(this@PengelolaanDendaActivity, R.font.poppins_regular)
                setPadding(0, dp(4), 0, dp(6))
            }

            val tvStatus = TextView(this).apply {
                text = "Status: ${item.status}"
                textSize = 11.5f
                setTextColor(
                    ContextCompat.getColor(
                        this@PengelolaanDendaActivity,
                        if (item.status == "Lunas") R.color.success_text else R.color.error
                    )
                )
                typeface = ResourcesCompat.getFont(this@PengelolaanDendaActivity, R.font.poppins_bold)
            }

            inner.addView(topRow)
            inner.addView(tvDetail)
            inner.addView(tvStatus)

            if (item.status != "Lunas") {
                val btnLunas = MaterialButton(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(42)
                    ).apply { topMargin = dp(10) }
                    text = "Tandai Sudah Lunas"
                    isAllCaps = false
                    textSize = 12f
                    typeface = ResourcesCompat.getFont(this@PengelolaanDendaActivity, R.font.poppins_bold)
                    cornerRadius = dp(10)
                    elevation = 0f
                    insetTop = 0
                    insetBottom = 0
                    setTextColor(ContextCompat.getColor(this@PengelolaanDendaActivity, R.color.white))
                    backgroundTintList = ContextCompat.getColorStateList(this@PengelolaanDendaActivity, R.color.primary_container)
                    setOnClickListener { konfirmasiPelunasan(item) }
                }
                inner.addView(btnLunas)
            }

            card.addView(inner)
            containerDaftarDenda.addView(card)
        }
    }

    private fun konfirmasiPelunasan(item: ItemDenda) {
        AlertDialog.Builder(this)
            .setTitle("Konfirmasi Pelunasan Denda")
            .setMessage("Tandai denda atas nama ${item.userName} sebesar Rp${formatRupiah(item.amount)} sebagai LUNAS?")
            .setPositiveButton("Ya, Lunas") { _, _ ->
                val updates = mapOf(
                    "status" to "lunas",
                    "paidAt" to Timestamp.now(),
                    "processedBy" to (auth.currentUser?.uid ?: ""),
                    "processedByEmail" to (auth.currentUser?.email ?: "")
                )
                db.collection("fines").document(item.id)
                    .update(updates)
                    .addOnSuccessListener {
                        Toast.makeText(this, "Denda berhasil ditandai lunas.", Toast.LENGTH_SHORT).show()
                    }
                    .addOnFailureListener { e ->
                        Toast.makeText(this, "Gagal memperbarui: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun formatRupiah(nilai: Long): String {
        return String.format(Locale("id", "ID"), "%,d", nilai).replace(',', '.')
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        finesListener?.remove()
    }
}