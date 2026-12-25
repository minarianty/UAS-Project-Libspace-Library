package com.example.libspacelibrary.petugas

import android.content.ContentValues
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.example.libspacelibrary.R
import com.google.android.material.button.MaterialButton
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LaporanEksporCsvActivity : AppCompatActivity() {

    private val db by lazy { FirebaseFirestore.getInstance() }
    private var loansListener: ListenerRegistration? = null
    private var borrowingsListener: ListenerRegistration? = null
    private var finesListener: ListenerRegistration? = null
    private var membersListener: ListenerRegistration? = null

    private lateinit var spinnerPeriodeLaporan: Spinner
    private lateinit var btnTabLapSirkulasi: MaterialButton
    private lateinit var btnTabLapDenda: MaterialButton
    private lateinit var btnTabLapMember: MaterialButton

    private lateinit var tvLapTotalPinjam: TextView
    private lateinit var tvLapTotalKembali: TextView
    private lateinit var tvLapTotalDenda: TextView
    private lateinit var tvLapTotalMember: TextView
    private lateinit var containerPreviewCsv: LinearLayout
    private lateinit var btnEksporCsv: MaterialButton
    private lateinit var btnKembaliDashboard: MaterialButton

    private var tabAktif = "Sirkulasi"
    private val dateFormat = SimpleDateFormat("dd-MM-yyyy", Locale("id", "ID"))

    private val dataLoans = ArrayList<MutableMap<String, Any>>()
    private val dataBorrowings = ArrayList<MutableMap<String, Any>>()
    private val dataFines = ArrayList<MutableMap<String, Any>>()
    private val dataMembers = ArrayList<MutableMap<String, Any>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_laporan_ekspor_csv)

        PetugasUi.setup(this, "Laporan", "laporan")

        initViews()
        setupPeriodeSpinner()
        setupListeners()
        updateTabStyle()
        muatSemuaDataRealtime()
    }

    private fun initViews() {
        spinnerPeriodeLaporan = findViewById(R.id.spinnerPeriodeLaporan)
        btnTabLapSirkulasi = findViewById(R.id.btnTabLapSirkulasi)
        btnTabLapDenda = findViewById(R.id.btnTabLapDenda)
        btnTabLapMember = findViewById(R.id.btnTabLapMember)

        tvLapTotalPinjam = findViewById(R.id.tvLapTotalPinjam)
        tvLapTotalKembali = findViewById(R.id.tvLapTotalKembali)
        tvLapTotalDenda = findViewById(R.id.tvLapTotalDenda)
        tvLapTotalMember = findViewById(R.id.tvLapTotalMember)
        containerPreviewCsv = findViewById(R.id.containerPreviewCsv)
        btnEksporCsv = findViewById(R.id.btnEksporCsv)
        btnKembaliDashboard = findViewById(R.id.btnKembaliDashboard)
    }

    private fun buatAdapterSpinner(items: List<String>): ArrayAdapter<String> {
        return object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            items
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent) as TextView
                view.textSize = 12.5f
                view.typeface = ResourcesCompat.getFont(this@LaporanEksporCsvActivity, R.font.poppins_regular)
                view.setTextColor(ContextCompat.getColor(this@LaporanEksporCsvActivity, R.color.on_surface))
                view.setPadding(dp(4), 0, dp(4), 0)
                return view
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getDropDownView(position, convertView, parent) as TextView
                view.textSize = 12.5f
                view.typeface = ResourcesCompat.getFont(this@LaporanEksporCsvActivity, R.font.poppins_regular)
                view.setTextColor(ContextCompat.getColor(this@LaporanEksporCsvActivity, R.color.on_surface))
                view.setPadding(dp(14), dp(12), dp(14), dp(12))
                return view
            }
        }
    }

    private fun setupPeriodeSpinner() {
        val periodeList = listOf("Semua Periode", "7 Hari Terakhir", "30 Hari Terakhir")
        spinnerPeriodeLaporan.adapter = buatAdapterSpinner(periodeList)
        spinnerPeriodeLaporan.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                perbaruiTampilan()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun setupListeners() {
        btnTabLapSirkulasi.setOnClickListener {
            tabAktif = "Sirkulasi"
            updateTabStyle()
            perbaruiTampilan()
        }
        btnTabLapDenda.setOnClickListener {
            tabAktif = "Denda"
            updateTabStyle()
            perbaruiTampilan()
        }
        btnTabLapMember.setOnClickListener {
            tabAktif = "Member"
            updateTabStyle()
            perbaruiTampilan()
        }
        btnEksporCsv.setOnClickListener { eksporCsv() }
        btnKembaliDashboard.setOnClickListener { finish() }
    }

    private fun updateTabStyle() {
        val tabs = listOf(
            btnTabLapSirkulasi to "Sirkulasi",
            btnTabLapDenda to "Denda",
            btnTabLapMember to "Member"
        )
        tabs.forEach { (btn, nama) ->
            val aktif = tabAktif == nama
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

    private fun muatSemuaDataRealtime() {
        loansListener?.remove()
        loansListener = db.collection("loans").addSnapshotListener { snap, _ ->
            if (snap != null) {
                dataLoans.clear()
                snap.documents.forEach { doc ->
                    val map = (doc.data ?: emptyMap()).toMutableMap()
                    map["_id"] = doc.id
                    dataLoans.add(map)
                }
                perbaruiTampilan()
            }
        }

        borrowingsListener?.remove()
        borrowingsListener = db.collection("borrowings").addSnapshotListener { snap, _ ->
            if (snap != null) {
                dataBorrowings.clear()
                snap.documents.forEach { doc ->
                    val map = (doc.data ?: emptyMap()).toMutableMap()
                    map["_id"] = doc.id
                    dataBorrowings.add(map)
                }
                perbaruiTampilan()
            }
        }

        finesListener?.remove()
        finesListener = db.collection("fines").addSnapshotListener { snap, _ ->
            if (snap != null) {
                dataFines.clear()
                snap.documents.forEach { doc ->
                    val map = (doc.data ?: emptyMap()).toMutableMap()
                    map["_id"] = doc.id
                    dataFines.add(map)
                }
                perbaruiTampilan()
            }
        }

        membersListener?.remove()
        membersListener = db.collection("member_requests").addSnapshotListener { snap, _ ->
            if (snap != null) {
                dataMembers.clear()
                snap.documents.forEach { doc ->
                    val map = (doc.data ?: emptyMap()).toMutableMap()
                    map["_id"] = doc.id
                    dataMembers.add(map)
                }
                perbaruiTampilan()
            }
        }
    }

    private fun perbaruiTampilan() {
        val gabunganSirkulasi = dataLoans + dataBorrowings
        val totalPinjam = gabunganSirkulasi.size
        val totalKembali = gabunganSirkulasi.count { item ->
            val status = (item["status"] as? String ?: "").lowercase(Locale.ROOT)
            status.contains("kembali") || status == "returned"
        }
        val totalDenda = dataFines.sumOf { item ->
            when (val amt = item["amount"]) {
                is Long -> amt
                is Double -> amt.toLong()
                is Int -> amt.toLong()
                else -> 0L
            }
        }

        tvLapTotalPinjam.text = totalPinjam.toString()
        tvLapTotalKembali.text = totalKembali.toString()
        tvLapTotalDenda.text = "Rp${formatRupiah(totalDenda)}"
        tvLapTotalMember.text = dataMembers.size.toString()

        renderPreviewRapi()
    }

    private fun renderPreviewRapi() {
        containerPreviewCsv.removeAllViews()

        val items: List<Triple<String, String, String>> = when (tabAktif) {
            "Sirkulasi" -> (dataLoans + dataBorrowings).take(8).map { item ->
                val nama = item["userName"] as? String ?: "Member"
                val buku = item["bookTitle"] as? String ?: "Buku"
                val status = item["status"] as? String ?: "dipinjam"
                Triple(nama, buku, status)
            }
            "Denda" -> dataFines.take(8).map { item ->
                val nama = item["userName"] as? String ?: "Member"
                val nominal = item["amount"]?.toString() ?: "0"
                val status = item["status"] as? String ?: "belum_dibayar"
                Triple(nama, "Denda Rp$nominal", status)
            }
            else -> dataMembers.take(8).map { item ->
                val nama = (item["fullName"] ?: item["name"]) as? String ?: "Calon Member"
                val email = item["email"] as? String ?: "-"
                val status = item["status"] as? String ?: "pending"
                Triple(nama, email, status)
            }
        }

        if (items.isEmpty()) {
            val tvKosong = TextView(this).apply {
                text = "Belum ada data ${tabAktif.lowercase(Locale.ROOT)}."
                textSize = 12f
                typeface = ResourcesCompat.getFont(this@LaporanEksporCsvActivity, R.font.poppins_regular)
                setTextColor(ContextCompat.getColor(this@LaporanEksporCsvActivity, R.color.muted))
                setBackgroundResource(R.drawable.bg_card_surface_soft)
                setPadding(dp(14), dp(14), dp(14), dp(14))
            }
            containerPreviewCsv.addView(tvKosong)
            return
        }

        items.forEach { (judul, sub, status) ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_card_surface_soft)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }

            val kiri = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvJudul = TextView(this).apply {
                text = judul
                textSize = 12.5f
                typeface = ResourcesCompat.getFont(this@LaporanEksporCsvActivity, R.font.poppins_bold)
                setTextColor(ContextCompat.getColor(this@LaporanEksporCsvActivity, R.color.on_surface))
            }

            val tvSub = TextView(this).apply {
                text = sub
                textSize = 11f
                typeface = ResourcesCompat.getFont(this@LaporanEksporCsvActivity, R.font.poppins_regular)
                setTextColor(ContextCompat.getColor(this@LaporanEksporCsvActivity, R.color.muted))
            }

            val tvStatus = TextView(this).apply {
                text = status.replace("_", " ").replaceFirstChar { it.uppercase() }
                textSize = 10.5f
                typeface = ResourcesCompat.getFont(this@LaporanEksporCsvActivity, R.font.poppins_bold)
                setTextColor(ContextCompat.getColor(this@LaporanEksporCsvActivity, R.color.primary))
                setBackgroundResource(R.drawable.bg_pill_secondary)
                setPadding(dp(10), dp(4), dp(10), dp(4))
            }

            kiri.addView(tvJudul)
            kiri.addView(tvSub)
            card.addView(kiri)
            card.addView(tvStatus)
            containerPreviewCsv.addView(card)
        }
    }

    private fun buatKontenCsv(previewOnly: Boolean): String {
        val sb = StringBuilder()
        when (tabAktif) {
            "Sirkulasi" -> {
                sb.append("ID,Anggota,Buku,Status\n")
                val list = dataLoans + dataBorrowings
                val tampil = if (previewOnly) list.take(8) else list
                tampil.forEach { item ->
                    val id = (item["_id"] as? String ?: "-").take(8)
                    val nama = (item["userName"] as? String ?: "Member").replace(",", " ")
                    val buku = (item["bookTitle"] as? String ?: "Buku").replace(",", " ")
                    val status = (item["status"] as? String ?: "dipinjam").replace(",", " ")
                    sb.append("$id,$nama,$buku,$status\n")
                }
                if (tampil.isEmpty()) sb.append("Belum ada data sirkulasi.\n")
            }
            "Denda" -> {
                sb.append("ID,Anggota,Buku,Nominal,Status\n")
                val tampil = if (previewOnly) dataFines.take(8) else dataFines
                tampil.forEach { item ->
                    val id = (item["_id"] as? String ?: "-").take(8)
                    val nama = (item["userName"] as? String ?: "Member").replace(",", " ")
                    val buku = (item["bookTitle"] as? String ?: "Buku").replace(",", " ")
                    val nominal = item["amount"]?.toString() ?: "0"
                    val status = (item["status"] as? String ?: "belum_dibayar").replace(",", " ")
                    sb.append("$id,$nama,$buku,$nominal,$status\n")
                }
                if (tampil.isEmpty()) sb.append("Belum ada data denda.\n")
            }
            else -> {
                sb.append("ID,Nama,Email,Status\n")
                val tampil = if (previewOnly) dataMembers.take(8) else dataMembers
                tampil.forEach { item ->
                    val id = (item["_id"] as? String ?: "-").take(8)
                    val nama = ((item["fullName"] ?: item["name"]) as? String ?: "Calon Member").replace(",", " ")
                    val email = (item["email"] as? String ?: "-").replace(",", " ")
                    val status = (item["status"] as? String ?: "pending").replace(",", " ")
                    sb.append("$id,$nama,$email,$status\n")
                }
                if (tampil.isEmpty()) sb.append("Belum ada data pengajuan member.\n")
            }
        }
        return sb.toString().trimEnd()
    }

    private fun eksporCsv() {
        val csv = buatKontenCsv(previewOnly = false)
        val fileName = "LibSpace_${tabAktif}_${dateFormat.format(Date())}.csv"

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    }
                    Toast.makeText(this, "Berhasil disimpan ke Downloads/$fileName", Toast.LENGTH_LONG).show()
                }
            } else {
                val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                val file = File(dir, fileName)
                FileOutputStream(file).use { out ->
                    out.write(csv.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(this, "Berhasil disimpan: ${file.absolutePath}", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal ekspor CSV: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun formatRupiah(nilai: Long): String {
        return String.format(Locale("id", "ID"), "%,d", nilai).replace(',', '.')
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        loansListener?.remove()
        borrowingsListener?.remove()
        finesListener?.remove()
        membersListener?.remove()
    }
}