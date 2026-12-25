package com.example.libspacelibrary

import android.app.DatePickerDialog
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class LaporanAdminActivity : AppCompatActivity() {

    private data class ReportData(
        val transaksi: String,
        val pengguna: String,
        val buku: String,
        val tanggalMillis: Long,
        val status: String,
        val kategori: String
    )

    private data class BookFlags(
        val includePhysical: Boolean,
        val includeEbook: Boolean
    )

    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }
    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    private val listeners = mutableListOf<ListenerRegistration>()

    private val booksRows = mutableListOf<ReportData>()
    private val ebooksRows = mutableListOf<ReportData>()
    private val usersRows = mutableListOf<ReportData>()
    private val staffActivitiesRows = mutableListOf<ReportData>()
    private val loansRows = mutableListOf<ReportData>()
    private val returnsRows = mutableListOf<ReportData>()
    private val finesRows = mutableListOf<ReportData>()
    private val blacklistRows = mutableListOf<ReportData>()

    private var isAdminUser = false
    private var roleChecked = false
    private var hasShownSyncError = false

    private var filteredData = listOf<ReportData>()

    private lateinit var spFilterKategori: Spinner
    private lateinit var spFilterStatus: Spinner
    private lateinit var etCariLaporan: EditText
    private lateinit var tvPeriode: TextView
    private lateinit var tvJumlahBaris: TextView
    private lateinit var tvBadgeSumberData: TextView
    private lateinit var tablePreview: TableLayout

    private lateinit var tvTotalTransaksi: TextView
    private lateinit var tvSedangDipinjam: TextView
    private lateinit var tvTepatWaktu: TextView
    private lateinit var tvTerlambat: TextView

    private lateinit var tvCsvFileName: TextView
    private lateinit var tvCsvRowSummary: TextView
    private lateinit var tvCsvDate: TextView

    private val localeId = Locale.forLanguageTag("id-ID")
    private val dateFormat = SimpleDateFormat("dd MMM yyyy", localeId)
    private val timestampFormat = SimpleDateFormat("dd MMM yyyy, HH:mm", localeId)

    private var isAllTime = true
    private var startDate = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, -30)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    private var endDate = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        set(Calendar.MILLISECOND, 999)
    }

    private val kategori = arrayOf(
        "Semua Kategori", "Koleksi Buku", "Koleksi E-book", "Pengguna & Member",
        "Aktivitas Petugas", "Transaksi Peminjaman", "Pengembalian",
        "Denda & Pembayaran", "Blacklist"
    )
    private val status = arrayOf(
        "Semua Status", "Selesai", "Dipinjam", "Terlambat", "Dibatalkan"
    )

    private val chipIds = intArrayOf(
        R.id.btnKategoriSemua,
        R.id.btnKategoriBuku,
        R.id.btnKategoriEbook,
        R.id.btnKategoriPengguna,
        R.id.btnKategoriPetugas,
        R.id.btnKategoriTransaksi,
        R.id.btnKategoriPengembalian,
        R.id.btnKategoriDenda,
        R.id.btnKategoriBlacklist
    )

    private val csvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            exportCSV(uri)
        } else {
            AdminUi.toast(this, "Ekspor dibatalkan")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_laporan_admin)

        AdminUi.setup(this, "Laporan", "laporan")

        spFilterKategori = findViewById(R.id.spFilterKategori)
        spFilterStatus = findViewById(R.id.spFilterStatus)
        etCariLaporan = findViewById(R.id.etCariLaporan)
        tvPeriode = findViewById(R.id.tvPeriode)
        tvJumlahBaris = findViewById(R.id.tvJumlahBaris)
        tvBadgeSumberData = findViewById(R.id.tvBadgeSumberData)
        tablePreview = findViewById(R.id.tablePreview)

        tvTotalTransaksi = findViewById(R.id.tvTotalTransaksi)
        tvSedangDipinjam = findViewById(R.id.tvSedangDipinjam)
        tvTepatWaktu = findViewById(R.id.tvTepatWaktu)
        tvTerlambat = findViewById(R.id.tvTerlambat)

        tvCsvFileName = findViewById(R.id.tvCsvFileName)
        tvCsvRowSummary = findViewById(R.id.tvCsvRowSummary)
        tvCsvDate = findViewById(R.id.tvCsvDate)

        setupSpinners()
        setupChips()
        setupSearch()

        tvPeriode.setOnClickListener { showStartDatePicker() }
        findViewById<View>(R.id.btnResetFilter).setOnClickListener { resetFilter() }
        findViewById<View>(R.id.btnExportCSV).setOnClickListener { showExportConfirmation() }

        setActiveCategoryChip(chipIds[0])
        updateDateLabel()
        applyFilters()
    }

    override fun onStart() {
        super.onStart()
        attachRealtimeListeners()
    }

    override fun onStop() {
        clearRealtimeListeners()
        super.onStop()
    }

    private fun clearRealtimeListeners() {
        listeners.forEach { it.remove() }
        listeners.clear()
    }

    private fun setActiveCategoryChip(activeId: Int) {
        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val activeBg = R.drawable.bg_subnav_active
        val activeText = ContextCompat.getColor(this, R.color.primary_container)
        val inactiveText = ContextCompat.getColor(this, R.color.on_surface_variant)

        chipIds.forEach { id ->
            val tv = findViewById<TextView>(id) ?: return@forEach
            val isSelected = id == activeId
            tv.setBackgroundResource(if (isSelected) activeBg else 0)
            tv.setTextColor(if (isSelected) activeText else inactiveText)
            tv.typeface = if (isSelected) boldFont else regularFont
        }
    }

    private fun attachRealtimeListeners() {
        clearRealtimeListeners()
        hasShownSyncError = false

        val uid = auth.currentUser?.uid
        if (uid == null) {
            isAdminUser = false
            roleChecked = true
            startOperationalListeners()
            return
        }

        firestore.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val roleRaw = (doc.getString("role") ?: "").trim().uppercase(Locale.ROOT)
                isAdminUser = roleRaw in setOf(
                    "ADMIN", "ADMINISTRATOR", "SUPER_ADMIN", "SUPERADMIN"
                )
                roleChecked = true
                startOperationalListeners()
                if (isAdminUser) {
                    startAdminListeners()
                } else {
                    usersRows.clear()
                    blacklistRows.clear()
                    applyFilters()
                }
            }
            .addOnFailureListener {
                if (isFinishing || isDestroyed) return@addOnFailureListener
                isAdminUser = false
                roleChecked = true
                startOperationalListeners()
            }
    }

    private fun isStaffOrAdminRole(roleRaw: String): Boolean {
        val normalized = roleRaw.trim().uppercase(Locale.ROOT)
        return normalized in setOf(
            "ADMIN",
            "ADMINISTRATOR",
            "SUPER_ADMIN",
            "SUPERADMIN",
            "PETUGAS",
            "STAFF",
            "LIBRARIAN"
        )
    }

    private fun resolveBookFlags(doc: DocumentSnapshot): BookFlags {
        val formatRaw = (doc.getString("format") ?: "").trim().uppercase(Locale.ROOT)
        val hasPhysicalFlag = doc.getBoolean("hasPhysical")
        val hasEbookFlag = doc.getBoolean("hasEbook")
        val hasPdf = !(doc.getString("pdfUrl").isNullOrBlank())

        val isCombinedFormat = formatRaw == "FISIK_EBOOK" ||
                formatRaw.contains("FISIK_EBOOK") ||
                formatRaw.contains("BOTH") ||
                formatRaw.contains("HYBRID") ||
                formatRaw.contains("COMBO") ||
                formatRaw.contains("GABUNGAN") ||
                (formatRaw.contains("FISIK") && formatRaw.contains("EBOOK"))

        val includePhysical = when {
            hasPhysicalFlag != null -> hasPhysicalFlag
            isCombinedFormat -> true
            formatRaw.contains("EBOOK") || formatRaw == "PDF" -> false
            else -> true
        }

        val includeEbook = when {
            hasEbookFlag != null -> hasEbookFlag
            isCombinedFormat -> true
            formatRaw.contains("EBOOK") || formatRaw == "PDF" || hasPdf -> true
            else -> false
        }

        return BookFlags(
            includePhysical = includePhysical || (!includePhysical && !includeEbook),
            includeEbook = includeEbook
        )
    }

    private fun resolveBookStatus(doc: DocumentSnapshot, isEbook: Boolean): String {
        val isArchived = doc.getBoolean("isArchived") == true || doc.getBoolean("archived") == true
        if (isArchived) return "Dibatalkan"

        val rawStatus = (doc.getString("status") ?: doc.getString("availability") ?: "")
            .trim()
            .lowercase(Locale.ROOT)
        if (rawStatus.contains("cancel") || rawStatus.contains("batal") || rawStatus.contains("arsip")) {
            return "Dibatalkan"
        }
        if (rawStatus.contains("habis") || rawStatus.contains("empty") || rawStatus.contains("out")) {
            return "Terlambat"
        }
        if (rawStatus.contains("tersedia") || rawStatus.contains("available") || rawStatus.contains("aktif")) {
            return "Selesai"
        }

        if (isEbook) {
            return "Selesai"
        }

        val stockField = extractLong(
            doc,
            "stock",
            "availableCopies",
            "totalStock",
            "stok",
            "totalCopies",
            "quantity",
            "copies"
        )
        if (stockField != null) {
            return if (stockField > 0L) "Selesai" else "Terlambat"
        }

        return if (rawStatus.isNotEmpty()) normalizeStatus(rawStatus) else "Selesai"
    }

    private fun extractLong(doc: DocumentSnapshot, vararg fields: String): Long? {
        for (field in fields) {
            val raw = doc.get(field) ?: continue
            when (raw) {
                is Long -> return raw
                is Int -> return raw.toLong()
                is Double -> return raw.toLong()
                is String -> raw.trim().toLongOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun startOperationalListeners() {
        listeners += firestore.collection("books")
            .addSnapshotListener { snap, err ->
                if (handleSnapshotError(err)) return@addSnapshotListener
                booksRows.clear()
                ebooksRows.clear()
                snap?.documents?.forEach { d ->
                    val code = (d.getString("bookCode") ?: d.getString("code") ?: d.id).take(14)
                    val title = (d.getString("title") ?: d.getString("judul") ?: code).take(18)
                    val flags = resolveBookFlags(d)
                    val tanggalMillis = extractMillis(d, "updatedAt", "createdAt")

                    if (flags.includePhysical) {
                        booksRows += ReportData(
                            transaksi = "COL-${code.take(8)}",
                            pengguna = "ADM",
                            buku = title,
                            tanggalMillis = tanggalMillis,
                            status = resolveBookStatus(d, isEbook = false),
                            kategori = "Koleksi Buku"
                        )
                    }
                    if (flags.includeEbook) {
                        ebooksRows += ReportData(
                            transaksi = "EBK-${code.take(8)}",
                            pengguna = "ADM",
                            buku = title,
                            tanggalMillis = tanggalMillis,
                            status = resolveBookStatus(d, isEbook = true),
                            kategori = "Koleksi E-book"
                        )
                    }
                }
                applyFilters()
            }

        listeners += firestore.collection("ebooks")
            .addSnapshotListener { snap, err ->
                if (handleSnapshotError(err)) return@addSnapshotListener
                snap?.documents?.forEach { d ->
                    val code = (d.getString("ebookCode") ?: d.getString("code") ?: d.id).take(14)
                    val title = (d.getString("title") ?: d.getString("judul") ?: code).take(18)
                    val trx = "EBK-${code.take(8)}"
                    if (ebooksRows.none { it.transaksi == trx && it.buku == title }) {
                        ebooksRows += ReportData(
                            transaksi = trx,
                            pengguna = "ADM",
                            buku = title,
                            tanggalMillis = extractMillis(d, "updatedAt", "createdAt"),
                            status = resolveBookStatus(d, isEbook = true),
                            kategori = "Koleksi E-book"
                        )
                    }
                }
                applyFilters()
            }

        listeners += firestore.collection("staff_activities")
            .addSnapshotListener { snap, err ->
                if (handleSnapshotError(err)) return@addSnapshotListener
                staffActivitiesRows.clear()
                snap?.documents?.forEach { d ->
                    val actor = (d.getString("staffName") ?: d.getString("userId") ?: d.getString("actorId") ?: "PTG").take(14)
                    val target = (d.getString("targetId") ?: d.getString("action") ?: "-").take(18)
                    staffActivitiesRows += ReportData(
                        transaksi = "PTG-${d.id.take(7)}",
                        pengguna = actor,
                        buku = target,
                        tanggalMillis = extractMillis(d, "timestamp", "createdAt"),
                        status = "Selesai",
                        kategori = "Aktivitas Petugas"
                    )
                }
                applyFilters()
            }

        listeners += firestore.collection("loans")
            .addSnapshotListener { snap, err ->
                if (handleSnapshotError(err)) return@addSnapshotListener
                loansRows.clear()
                returnsRows.clear()
                snap?.documents?.forEach { d ->
                    val user = (d.getString("userCode") ?: d.getString("userId") ?: "-").take(14)
                    val book = (d.getString("bookCode") ?: d.getString("bookId") ?: d.getString("bookTitle") ?: "-").take(18)
                    val rawStatus = (d.getString("status") ?: "Dipinjam").trim()
                    val normStatus = normalizeStatus(rawStatus)
                    val trxCode = (d.getString("loanCode") ?: d.id).take(14)

                    loansRows += ReportData(
                        transaksi = trxCode,
                        pengguna = user,
                        buku = book,
                        tanggalMillis = extractMillis(d, "borrowedAt", "createdAt", "updatedAt"),
                        status = normStatus,
                        kategori = "Transaksi Peminjaman"
                    )

                    val returnedAt = extractMillis(d, "returnedAt")
                    if (returnedAt > 0L || rawStatus.equals("RETURNED", true) || rawStatus.equals("SELESAI", true)) {
                        returnsRows += ReportData(
                            transaksi = "RTN-${d.id.take(7)}",
                            pengguna = user,
                            buku = book,
                            tanggalMillis = if (returnedAt > 0L) returnedAt else extractMillis(d, "updatedAt", "createdAt"),
                            status = "Selesai",
                            kategori = "Pengembalian"
                        )
                    }
                }
                applyFilters()
            }

        listeners += firestore.collection("fines")
            .addSnapshotListener { snap, err ->
                if (handleSnapshotError(err)) return@addSnapshotListener
                finesRows.clear()
                snap?.documents?.forEach { d ->
                    val user = (d.getString("userCode") ?: d.getString("userId") ?: "-").take(14)
                    val loanRef = (d.getString("loanId") ?: d.getString("bookId") ?: "-").take(18)
                    val paid = d.getBoolean("paid") == true ||
                            (d.getString("status") ?: "").equals("PAID", true) ||
                            (d.getString("status") ?: "").equals("LUNAS", true)
                    finesRows += ReportData(
                        transaksi = "DND-${d.id.take(7)}",
                        pengguna = user,
                        buku = loanRef,
                        tanggalMillis = extractMillis(d, "createdAt", "updatedAt"),
                        status = if (paid) "Selesai" else "Terlambat",
                        kategori = "Denda & Pembayaran"
                    )
                }
                applyFilters()
            }
    }

    private fun startAdminListeners() {
        listeners += firestore.collection("users")
            .addSnapshotListener { snap, err ->
                if (handleSnapshotError(err)) return@addSnapshotListener
                usersRows.clear()
                snap?.documents?.forEach { d ->
                    val roleRaw = d.getString("role") ?: ""
                    if (isStaffOrAdminRole(roleRaw)) return@forEach

                    val code = (d.getString("memberCode") ?: d.getString("userCode") ?: d.id).take(14)
                    val name = (d.getString("name") ?: d.getString("email") ?: "-").take(18)
                    val active = d.getBoolean("isActive") ?: true
                    usersRows += ReportData(
                        transaksi = "MBR-${code.take(7)}",
                        pengguna = name,
                        buku = "-",
                        tanggalMillis = extractMillis(d, "createdAt", "joinedAt", "updatedAt"),
                        status = if (active) "Selesai" else "Dibatalkan",
                        kategori = "Pengguna & Member"
                    )
                }
                applyFilters()
            }

        listeners += firestore.collection("blacklist")
            .addSnapshotListener { snap, err ->
                if (handleSnapshotError(err)) return@addSnapshotListener
                blacklistRows.clear()
                snap?.documents?.forEach { d ->
                    val user = (d.getString("userName") ?: d.getString("userId") ?: d.id).take(14)
                    val reason = (d.getString("reason") ?: "-").take(18)
                    val active = d.getBoolean("active") ?: true
                    blacklistRows += ReportData(
                        transaksi = "BLK-${d.id.take(7)}",
                        pengguna = user,
                        buku = reason,
                        tanggalMillis = extractMillis(d, "createdAt", "updatedAt"),
                        status = if (active) "Dibatalkan" else "Selesai",
                        kategori = "Blacklist"
                    )
                }
                applyFilters()
            }
    }

    private fun handleSnapshotError(err: FirebaseFirestoreException?): Boolean {
        if (err == null || isFinishing || isDestroyed) return false
        tvBadgeSumberData.text = "Gagal Sinkron"
        if (!hasShownSyncError) {
            hasShownSyncError = true
            AdminUi.toast(this, "Sinkron laporan: ${err.localizedMessage ?: "Cek rules"}")
        }
        return true
    }

    private fun extractMillis(doc: DocumentSnapshot, vararg fields: String): Long {
        for (field in fields) {
            val v = doc.get(field) ?: continue
            when (v) {
                is Timestamp -> return v.toDate().time
                is Date -> return v.time
                is Long -> return v
            }
        }
        return 0L
    }

    private fun normalizeStatus(raw: String): String {
        val u = raw.trim().uppercase(Locale.ROOT)
        return when {
            u.contains("LATE") || u.contains("OVERDUE") || u.contains("TERLAMBAT") || u.contains("HABIS") -> "Terlambat"
            u.contains("RETURN") || u.contains("DONE") || u.contains("SELESAI") || u.contains("LUNAS") || u.contains("TERSEDIA") || u.contains("AVAILABLE") -> "Selesai"
            u.contains("CANCEL") || u.contains("BATAL") || u.contains("BLACKLIST") || u.contains("ARSIP") -> "Dibatalkan"
            else -> "Dipinjam"
        }
    }

    private fun allReportRows(): List<ReportData> {
        val list = mutableListOf<ReportData>()
        list += loansRows
        list += returnsRows
        list += finesRows
        list += booksRows
        list += ebooksRows
        list += staffActivitiesRows
        if (roleChecked && isAdminUser) {
            list += usersRows
            list += blacklistRows
        }
        return list.sortedByDescending { it.tanggalMillis }
    }

    private fun createSpinnerAdapter(items: Array<String>): ArrayAdapter<String> {
        return object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            items
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = super.getView(position, convertView, parent) as TextView
                tv.textSize = 12f
                tv.setTextColor(ContextCompat.getColor(context, R.color.on_surface))
                tv.typeface = ResourcesCompat.getFont(context, R.font.poppins_regular)
                tv.maxLines = 1
                tv.ellipsize = TextUtils.TruncateAt.END
                tv.setPadding(0, 0, dp(4), 0)
                return tv
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = super.getDropDownView(position, convertView, parent) as TextView
                tv.textSize = 12f
                tv.setTextColor(ContextCompat.getColor(context, R.color.on_surface))
                tv.typeface = ResourcesCompat.getFont(context, R.font.poppins_regular)
                tv.setPadding(dp(14), dp(12), dp(14), dp(12))
                return tv
            }
        }.apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
    }

    private fun setupSpinners() {
        spFilterKategori.adapter = createSpinnerAdapter(kategori)
        spFilterStatus.adapter = createSpinnerAdapter(status)

        val listener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selectedPos = spFilterKategori.selectedItemPosition
                val activeChipId = if (selectedPos in chipIds.indices) chipIds[selectedPos] else chipIds[0]
                setActiveCategoryChip(activeChipId)
                applyFilters()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        spFilterKategori.onItemSelectedListener = listener
        spFilterStatus.onItemSelectedListener = listener
    }

    private fun setupChips() {
        chipIds.forEachIndexed { index, id ->
            findViewById<View>(id)?.setOnClickListener {
                if (spFilterKategori.selectedItemPosition != index) {
                    spFilterKategori.setSelection(index)
                } else {
                    setActiveCategoryChip(id)
                    applyFilters()
                }
            }
        }
    }

    private fun setupSearch() {
        etCariLaporan.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun showStartDatePicker() {
        DatePickerDialog(
            this,
            { _, year, month, day ->
                isAllTime = false
                startDate.set(year, month, day, 0, 0, 0)
                startDate.set(Calendar.MILLISECOND, 0)
                if (startDate.after(endDate)) {
                    endDate = startDate.clone() as Calendar
                    endDate.set(Calendar.HOUR_OF_DAY, 23)
                    endDate.set(Calendar.MINUTE, 59)
                    endDate.set(Calendar.SECOND, 59)
                    endDate.set(Calendar.MILLISECOND, 999)
                }
                updateDateLabel()
                applyFilters()
                showEndDatePicker()
            },
            startDate.get(Calendar.YEAR),
            startDate.get(Calendar.MONTH),
            startDate.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun showEndDatePicker() {
        val picker = DatePickerDialog(
            this,
            { _, year, month, day ->
                isAllTime = false
                endDate.set(year, month, day, 23, 59, 59)
                endDate.set(Calendar.MILLISECOND, 999)
                updateDateLabel()
                applyFilters()
            },
            endDate.get(Calendar.YEAR),
            endDate.get(Calendar.MONTH),
            endDate.get(Calendar.DAY_OF_MONTH)
        )
        picker.datePicker.minDate = startDate.timeInMillis
        picker.show()
    }

    private fun updateDateLabel() {
        tvPeriode.text = if (isAllTime) {
            "Rentang Periode\nSemua Waktu"
        } else {
            "Rentang Periode\n${dateFormat.format(startDate.time)} - ${dateFormat.format(endDate.time)}"
        }
    }

    private fun resetFilter() {
        spFilterKategori.setSelection(0)
        spFilterStatus.setSelection(0)
        etCariLaporan.text.clear()
        isAllTime = true
        updateDateLabel()
        setActiveCategoryChip(chipIds[0])
        applyFilters()
        AdminUi.toast(this, "Filter berhasil direset")
    }

    private fun applyFilters() {
        val source = allReportRows()
        val kategoriFilter = spFilterKategori.selectedItem?.toString() ?: "Semua Kategori"
        val statusFilter = spFilterStatus.selectedItem?.toString() ?: "Semua Status"
        val kataKunci = etCariLaporan.text.toString().trim().lowercase(Locale.ROOT)

        filteredData = source.filter { data ->
            val cocokTanggal = isAllTime ||
                    data.tanggalMillis == 0L ||
                    data.tanggalMillis in startDate.timeInMillis..endDate.timeInMillis
            val cocokKategori = kategoriFilter == "Semua Kategori" || data.kategori == kategoriFilter
            val cocokStatus = statusFilter == "Semua Status" || data.status == statusFilter
            val cocokCari = kataKunci.isEmpty() ||
                    data.transaksi.lowercase(Locale.ROOT).contains(kataKunci) ||
                    data.pengguna.lowercase(Locale.ROOT).contains(kataKunci) ||
                    data.buku.lowercase(Locale.ROOT).contains(kataKunci) ||
                    data.kategori.lowercase(Locale.ROOT).contains(kataKunci) ||
                    data.status.lowercase(Locale.ROOT).contains(kataKunci)
            cocokTanggal && cocokKategori && cocokStatus && cocokCari
        }

        if (!hasShownSyncError) {
            tvBadgeSumberData.text = "Sinkron Firestore"
        }

        tvTotalTransaksi.text = filteredData.size.toString()
        tvSedangDipinjam.text = filteredData.count { it.status == "Dipinjam" }.toString()
        tvTepatWaktu.text = filteredData.count { it.status == "Selesai" }.toString()
        tvTerlambat.text = filteredData.count { it.status == "Terlambat" }.toString()

        tvJumlahBaris.text =
            "Menampilkan ${filteredData.size} dari ${source.size} baris (realtime Firestore)"
        tvCsvFileName.text = currentFileName()
        tvCsvRowSummary.text = "6 Kolom • ${filteredData.size} Baris"
        tvCsvDate.text = "${timestampFormat.format(Calendar.getInstance().time)} WIB"

        displayTable()
    }

    private fun displayTable() {
        if (tablePreview.childCount > 1) {
            tablePreview.removeViews(1, tablePreview.childCount - 1)
        }

        if (filteredData.isEmpty()) {
            val row = TableRow(this)
            val empty = TextView(this).apply {
                text = "Tidak ada data laporan sesuai filter"
                textSize = 12f
                typeface = ResourcesCompat.getFont(this@LaporanAdminActivity, R.font.poppins_regular)
                setTextColor(ContextCompat.getColor(this@LaporanAdminActivity, R.color.muted))
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(20), dp(16), dp(20))
            }
            val emptyParams = TableRow.LayoutParams(
                TableRow.LayoutParams.MATCH_PARENT,
                TableRow.LayoutParams.WRAP_CONTENT
            ).apply { span = 5 }
            row.addView(empty, emptyParams)
            tablePreview.addView(row)
            return
        }

        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val rowEvenColor = ContextCompat.getColor(this, R.color.surface)
        val rowOddColor = ContextCompat.getColor(this, R.color.surface_container_lowest)
        val idColor = ContextCompat.getColor(this, R.color.primary_container)
        val defaultTextColor = ContextCompat.getColor(this, R.color.on_surface)

        filteredData.take(50).forEachIndexed { index, data ->
            val row = TableRow(this)
            row.setBackgroundColor(if (index % 2 == 0) rowEvenColor else rowOddColor)

            val tanggalLabel = if (data.tanggalMillis > 0L) {
                dateFormat.format(Date(data.tanggalMillis))
            } else {
                "-"
            }
            val values = listOf(data.transaksi, data.pengguna, data.buku, tanggalLabel, data.status)

            values.forEachIndexed { colIndex, value ->
                val textColor = when (colIndex) {
                    0 -> idColor
                    4 -> statusColor(value)
                    else -> defaultTextColor
                }
                row.addView(TextView(this).apply {
                    text = value
                    textSize = 11f
                    typeface = if (colIndex == 0 || colIndex == 4) boldFont else regularFont
                    setTextColor(textColor)
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                })
            }
            tablePreview.addView(row)
        }
    }

    private fun statusColor(statusValue: String): Int {
        val colorRes = when (statusValue) {
            "Selesai" -> R.color.tertiary
            "Dipinjam" -> R.color.secondary
            "Terlambat" -> R.color.error
            "Dibatalkan" -> R.color.muted
            else -> R.color.on_surface
        }
        return ContextCompat.getColor(this, colorRes)
    }

    private fun currentFileName(): String {
        val selected = spFilterKategori.selectedItem?.toString() ?: "Semua Kategori"
        val slug = when (selected) {
            "Semua Kategori" -> "semua"
            else -> selected.lowercase(Locale.ROOT)
                .replace("&", "dan")
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
        }
        val todayStamp = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Calendar.getInstance().time)
        return "laporan_admin_libspace_${slug}_$todayStamp.csv"
    }

    private fun showExportConfirmation() {
        if (filteredData.isEmpty()) {
            AdminUi.toast(this, "Tidak ada data untuk diekspor")
            return
        }
        val fileName = currentFileName()
        val kategoriAktif = spFilterKategori.selectedItem?.toString() ?: "Semua Kategori"
        val statusAktif = spFilterStatus.selectedItem?.toString() ?: "Semua Status"

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Ekspor Laporan CSV")
            .setMessage(
                "Kategori: $kategoriAktif\n" +
                        "Status: $statusAktif\n" +
                        "Jumlah baris: ${filteredData.size} data (6 kolom)\n\n" +
                        "Berkas:\n$fileName"
            )
            .setNegativeButton("Batal", null)
            .setPositiveButton("Ya, Ekspor") { _, _ -> csvLauncher.launch(fileName) }
            .create()

        dialog.setOnShowListener {
            val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)
            val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)

            dialog.findViewById<TextView>(android.R.id.title)?.apply {
                typeface = boldFont
                setTextColor(ContextCompat.getColor(this@LaporanAdminActivity, R.color.on_surface))
            }

            dialog.findViewById<TextView>(android.R.id.message)?.apply {
                typeface = regularFont
                textSize = 13f
                setLineSpacing(dp(3).toFloat(), 1.15f)
                setTextColor(ContextCompat.getColor(this@LaporanAdminActivity, R.color.on_surface_variant))
            }

            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
                typeface = boldFont
                isAllCaps = false
                setTextColor(ContextCompat.getColor(this@LaporanAdminActivity, R.color.error))
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                typeface = boldFont
                isAllCaps = false
                setTextColor(ContextCompat.getColor(this@LaporanAdminActivity, R.color.primary_container))
                setPadding(dp(18), dp(8), dp(14), dp(8))
            }
        }

        dialog.show()
    }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') ||
                value.contains('\n') || value.contains('\r')
        return if (needsQuotes) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    private fun exportCSV(uri: Uri) {
        try {
            val out = contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("File tidak dapat dibuka")
            OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                writer.write("ID Transaksi,ID Pengguna,ID Buku,Kategori,Tanggal,Status\n")
                filteredData.forEach { data ->
                    val tanggalLabel = if (data.tanggalMillis > 0L) {
                        dateFormat.format(Date(data.tanggalMillis))
                    } else {
                        "-"
                    }
                    val line = listOf(
                        data.transaksi,
                        data.pengguna,
                        data.buku,
                        data.kategori,
                        tanggalLabel,
                        data.status
                    ).joinToString(",") { escapeCsv(it) }
                    writer.write("$line\n")
                }
            }
            AdminUi.toast(this, "Berhasil mengekspor ${filteredData.size} baris data")
        } catch (e: Exception) {
            AdminUi.toast(this, "Gagal mengekspor laporan: ${e.message}")
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}