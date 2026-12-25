package com.example.libspacelibrary

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.libspacelibrary.auth.FirebaseAuthRepository
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.text.NumberFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class DashboardAdminActivity : AppCompatActivity() {

    private data class EbookEntry(
        val docId: String,
        val bookId: String,
        val fileUrl: String,
        val titleAuthor: String
    )

    private lateinit var cardAdminAvatar: View
    private lateinit var tvAdminInitial: TextView
    private lateinit var ivAdminPhoto: ImageView
    private lateinit var tvAdminName: TextView
    private lateinit var tvAdminRole: TextView

    private lateinit var tvStatBukuValue: TextView
    private lateinit var tvStatBukuBadge: TextView
    private lateinit var tvStatEbookValue: TextView
    private lateinit var tvStatEbookBadge: TextView
    private lateinit var tvStatPenggunaValue: TextView
    private lateinit var tvStatPenggunaBadge: TextView
    private lateinit var tvStatMemberValue: TextView
    private lateinit var tvStatMemberBadge: TextView
    private lateinit var tvStatPetugasValue: TextView
    private lateinit var tvStatPetugasBadge: TextView
    private lateinit var tvStatTransaksiValue: TextView
    private lateinit var tvStatTransaksiBadge: TextView

    private lateinit var tvChartGrowthBadge: TextView
    private lateinit var activityChartView: ActivityChartView

    private lateinit var tvPendingMemberBadge: TextView
    private lateinit var containerPendingMembers: LinearLayout
    private lateinit var tvEmptyPendingMembers: TextView

    private lateinit var containerRecentLoans: LinearLayout
    private lateinit var tvEmptyRecentLoans: TextView

    private lateinit var containerTopBooks: LinearLayout
    private lateinit var tvEmptyTopBooks: TextView

    private lateinit var tvFineUnpaid: TextView
    private lateinit var tvFineVerification: TextView
    private lateinit var tvFinePaid: TextView

    private lateinit var containerStaffActivities: LinearLayout
    private lateinit var tvEmptyStaffActivities: TextView

    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }
    private val listeners = mutableListOf<ListenerRegistration>()

    private val numberFormat: NumberFormat by lazy {
        NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID"))
    }

    private val httpClient = OkHttpClient()
    private var currentPhotoCall: Call? = null
    private var activePhotoUrl: String? = null
    private var loadedPhotoUrl: String? = null
    private var isFirstResume = true
    private var lastErrorToastAt = 0L

    private val physicalBookIds = mutableSetOf<String>()
    private val ebookFromBooksEntries = mutableListOf<EbookEntry>()
    private val ebookCollectionEntries = mutableListOf<EbookEntry>()

    private val localCoverMap: Map<String, Int> by lazy {
        mapOf(
            "cantik_itu_luka" to R.drawable.cover_cantik_itu_luka,
            "janji" to R.drawable.cover_janji,
            "laut_bercerita" to R.drawable.cover_laut_bercerita,
            "lemon_tree" to R.drawable.cover_lemon_tree,
            "namaku_alam" to R.drawable.cover_namaku_alam,
            "perempuan_nol" to R.drawable.cover_perempuan_nol,
            "pulang" to R.drawable.cover_pulang
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dashboard_admin)

        AdminUi.setup(this, "Dashboard", "dashboard")

        initializeViews()
        setupButtons()
        renderLocalAdminProfile()
        renderEmptySections()
    }

    override fun onStart() {
        super.onStart()
        attachRealtimeListeners()
    }

    override fun onResume() {
        super.onResume()
        if (isFirstResume) {
            isFirstResume = false
        } else {
            AdminUi.bindHeaderProfile(this)
        }
        if (listeners.isEmpty()) {
            attachRealtimeListeners()
        }
    }

    override fun onStop() {
        clearRealtimeListeners()
        super.onStop()
    }

    override fun onDestroy() {
        currentPhotoCall?.cancel()
        currentPhotoCall = null
        super.onDestroy()
    }

    private fun initializeViews() {
        cardAdminAvatar = findViewById(R.id.cardDashboardAdminAvatar)
        tvAdminInitial = findViewById(R.id.tvDashboardAdminInitial)
        ivAdminPhoto = findViewById(R.id.ivDashboardAdminPhoto)
        tvAdminName = findViewById(R.id.tvDashboardAdminName)
        tvAdminRole = findViewById(R.id.tvDashboardAdminRole)

        tvStatBukuValue = findViewById(R.id.tvStatBukuValue)
        tvStatBukuBadge = findViewById(R.id.tvStatBukuBadge)
        tvStatEbookValue = findViewById(R.id.tvStatEbookValue)
        tvStatEbookBadge = findViewById(R.id.tvStatEbookBadge)
        tvStatPenggunaValue = findViewById(R.id.tvStatPenggunaValue)
        tvStatPenggunaBadge = findViewById(R.id.tvStatPenggunaBadge)
        tvStatMemberValue = findViewById(R.id.tvStatMemberValue)
        tvStatMemberBadge = findViewById(R.id.tvStatMemberBadge)
        tvStatPetugasValue = findViewById(R.id.tvStatPetugasValue)
        tvStatPetugasBadge = findViewById(R.id.tvStatPetugasBadge)
        tvStatTransaksiValue = findViewById(R.id.tvStatTransaksiValue)
        tvStatTransaksiBadge = findViewById(R.id.tvStatTransaksiBadge)

        tvChartGrowthBadge = findViewById(R.id.tvChartGrowthBadge)
        activityChartView = findViewById(R.id.activityChartView)

        tvPendingMemberBadge = findViewById(R.id.tvPendingMemberBadge)
        containerPendingMembers = findViewById(R.id.containerPendingMembers)
        tvEmptyPendingMembers = findViewById(R.id.tvEmptyPendingMembers)

        containerRecentLoans = findViewById(R.id.containerRecentLoans)
        tvEmptyRecentLoans = findViewById(R.id.tvEmptyRecentLoans)

        containerTopBooks = findViewById(R.id.containerTopBooks)
        tvEmptyTopBooks = findViewById(R.id.tvEmptyTopBooks)

        tvFineUnpaid = findViewById(R.id.tvFineUnpaid)
        tvFineVerification = findViewById(R.id.tvFineVerification)
        tvFinePaid = findViewById(R.id.tvFinePaid)

        containerStaffActivities = findViewById(R.id.containerStaffActivities)
        tvEmptyStaffActivities = findViewById(R.id.tvEmptyStaffActivities)
    }

    private fun setupButtons() {
        cardAdminAvatar.setOnClickListener {
            startActivity(
                Intent(this, AdminProfileActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
            )
        }

        findViewById<Button>(R.id.btnTambahBuku).setOnClickListener {
            open(BukuFisikActivity::class.java, "focus_form")
        }
        findViewById<Button>(R.id.btnTambahEbook).setOnClickListener {
            open(EbookActivity::class.java, "focus_form")
        }
        findViewById<Button>(R.id.btnKelolaPengguna).setOnClickListener {
            open(PenggunaActivity::class.java)
        }
        findViewById<Button>(R.id.btnKelolaPetugas).setOnClickListener {
            open(PetugasActivity::class.java)
        }
        findViewById<Button>(R.id.btnLihatLaporan).setOnClickListener {
            open(LaporanAdminActivity::class.java)
        }
        findViewById<View>(R.id.btnSemuaTransaksi).setOnClickListener {
            open(LaporanAdminActivity::class.java)
        }
    }

    private fun renderEmptySections() {
        tvPendingMemberBadge.text = "0 Pending"
        containerPendingMembers.removeAllViews()
        tvEmptyPendingMembers.visibility = View.VISIBLE

        containerRecentLoans.removeAllViews()
        tvEmptyRecentLoans.visibility = View.VISIBLE

        containerTopBooks.removeAllViews()
        tvEmptyTopBooks.visibility = View.VISIBLE

        tvFineUnpaid.text = "Rp 0"
        tvFineVerification.text = "Rp 0"
        tvFinePaid.text = "Rp 0"

        containerStaffActivities.removeAllViews()
        tvEmptyStaffActivities.visibility = View.VISIBLE
    }

    private fun renderBookAndEbookStats() {
        val totalPhysical = physicalBookIds.size
        val totalEbooks = countUniqueEbooks()
        tvStatBukuValue.text = numberFormat.format(totalPhysical)
        tvStatBukuBadge.text = "Realtime"
        tvStatEbookValue.text = numberFormat.format(totalEbooks)
        tvStatEbookBadge.text = "Realtime"
        Log.d(
            "DashboardAdmin",
            "Stats -> fisik=$totalPhysical, ebookTotal=$totalEbooks " +
                    "(ebooksCol=${ebookCollectionEntries.size}, ebooksFromBooks=${ebookFromBooksEntries.size})"
        )
    }

    private fun countUniqueEbooks(): Int {
        val unique = mutableListOf<EbookEntry>()
        val all = ebookCollectionEntries + ebookFromBooksEntries
        all.forEach { candidate ->
            val isDuplicate = unique.any { existing ->
                existing.docId == candidate.docId ||
                        (existing.bookId.isNotBlank() && existing.bookId == candidate.docId) ||
                        (candidate.bookId.isNotBlank() && candidate.bookId == existing.docId) ||
                        (existing.bookId.isNotBlank() && candidate.bookId.isNotBlank() && existing.bookId == candidate.bookId) ||
                        (existing.fileUrl.isNotBlank() && existing.fileUrl == candidate.fileUrl) ||
                        (existing.titleAuthor.isNotBlank() && existing.titleAuthor == candidate.titleAuthor)
            }
            if (!isDuplicate) {
                unique += candidate
            }
        }
        return unique.size
    }

    private fun buildEbookEntry(doc: DocumentSnapshot, fallbackBookId: String): EbookEntry {
        val bookId = (
                doc.getString("bookId")
                    ?: doc.getString("parentBookId")
                    ?: fallbackBookId
                ).trim()
        val fileUrl = listOf(
            doc.getString("pdfUrl"),
            doc.getString("ebookUrl"),
            doc.getString("fileUrl"),
            doc.getString("pdfPath"),
            doc.getString("ebookPath")
        ).firstOrNull { !it.isNullOrBlank() }
            ?.trim()
            ?.substringBefore("?")
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        val title = (doc.getString("title") ?: "").trim().lowercase(Locale.ROOT)
        val author = (doc.getString("author") ?: "").trim().lowercase(Locale.ROOT)
        val titleAuthor = if (title.isNotBlank()) "$title|$author" else ""
        return EbookEntry(
            docId = doc.id,
            bookId = bookId,
            fileUrl = fileUrl,
            titleAuthor = titleAuthor
        )
    }

    private fun isArchivedDoc(doc: DocumentSnapshot): Boolean {
        if (doc.getBoolean("archived") == true || doc.getBoolean("isArchived") == true) {
            return true
        }
        val status = (doc.getString("status") ?: "").trim().uppercase(Locale.ROOT)
        return status in setOf("ARCHIVED", "ARSIP", "DIARSIPKAN", "DELETED", "NONAKTIF")
    }

    private fun extractMaxLong(doc: DocumentSnapshot, vararg fields: String): Long {
        var maxVal = 0L
        for (field in fields) {
            val parsed = when (val value = doc.get(field)) {
                is Number -> value.toLong()
                is String -> value.trim().toLongOrNull() ?: 0L
                else -> 0L
            }
            if (parsed > maxVal) maxVal = parsed
        }
        return maxVal
    }

    private fun attachRealtimeListeners() {
        clearRealtimeListeners()
        physicalBookIds.clear()
        ebookFromBooksEntries.clear()
        ebookCollectionEntries.clear()

        val currentUser = FirebaseAuthRepository.currentUser() ?: return

        // 1. Profil Admin
        listeners += firestore.collection("users")
            .document(currentUser.uid)
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    handleListenerError("users/{uid}", error)
                    return@addSnapshotListener
                }
                val data = snapshot?.data ?: return@addSnapshotListener
                val name = data["name"]?.toString()?.takeIf { it.isNotBlank() }
                    ?: UserSession.name(this).ifBlank { currentUser.displayName.orEmpty() }
                        .ifBlank { "Administrator LibSpace" }
                val rawRole = data["role"]?.toString().orEmpty()
                val photoUrl = if (data.containsKey("photoUrl")) {
                    data["photoUrl"]?.toString().orEmpty()
                } else {
                    currentUser.photoUrl?.toString().orEmpty()
                }
                renderAdminProfile(name, rawRole, photoUrl)
            }

        // 2. Users + Pengajuan Member Pending
        listeners += firestore.collection("users")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    tvStatPenggunaBadge.text = "Error"
                    tvStatPetugasBadge.text = "Error"
                    handleListenerError("users", error)
                    return@addSnapshotListener
                }
                val docs = snapshot?.documents.orEmpty()
                val calNow = Calendar.getInstance()
                val currentYear = calNow.get(Calendar.YEAR)
                val currentMonth = calNow.get(Calendar.MONTH)

                var regularUsers = 0
                var activeMembers = 0
                var newUsersThisMonth = 0
                var totalPetugas = 0
                val pendingDocs = mutableListOf<DocumentSnapshot>()

                docs.forEach { doc ->
                    val role = doc.getString("role")?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    val status = (
                            doc.getString("membershipStatus")
                                ?: doc.getString("membership_status")
                                ?: doc.getString("status")
                                ?: ""
                            ).trim().uppercase(Locale.ROOT)
                    val isActiveFlag = doc.getBoolean("isMember") == true || doc.getBoolean("memberActive") == true

                    when (role) {
                        "petugas", "staff" -> totalPetugas++
                        "admin", "administrator", "super_admin", "superadmin" -> Unit
                        else -> {
                            regularUsers++
                            if (isActiveFlag || status in setOf("ACTIVE", "AKTIF", "MEMBER_AKTIF", "APPROVED")) {
                                activeMembers++
                            }
                            if (status in setOf("PENDING", "MENUNGGU_VERIFIKASI", "MENUNGGU")) {
                                pendingDocs += doc
                            }
                            val createdAt = extractDate(doc, "createdAt", "updatedAt")
                            if (createdAt != null) {
                                val calDoc = Calendar.getInstance().apply { time = createdAt }
                                if (calDoc.get(Calendar.YEAR) == currentYear &&
                                    calDoc.get(Calendar.MONTH) == currentMonth
                                ) {
                                    newUsersThisMonth++
                                }
                            }
                        }
                    }
                }

                val memberPercent = if (regularUsers > 0) (activeMembers * 100) / regularUsers else 0
                tvStatPenggunaValue.text = numberFormat.format(regularUsers)
                tvStatPenggunaBadge.text = "+$newUsersThisMonth bln ini"
                tvStatMemberValue.text = numberFormat.format(activeMembers)
                tvStatMemberBadge.text = "$memberPercent%"
                tvStatPetugasValue.text = numberFormat.format(totalPetugas)
                tvStatPetugasBadge.text = "Aktif"

                renderPendingMembers(pendingDocs)
            }

        // 3. Books (hitung buku fisik & e-book secara independen + dukungan buku hibrida)
        listeners += firestore.collection("books")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    tvStatBukuBadge.text = "Belum sync"
                    handleListenerError("books", error)
                    return@addSnapshotListener
                }
                val activeDocs = snapshot?.documents.orEmpty().filterNot { isArchivedDoc(it) }
                physicalBookIds.clear()
                ebookFromBooksEntries.clear()

                activeDocs.forEach { doc ->
                    val formatListText = (doc.get("formats") as? List<*>)
                        ?.joinToString(" ") { it?.toString().orEmpty() }
                        .orEmpty()
                    val rawType = listOfNotNull(
                        doc.getString("format"),
                        doc.getString("bookFormat"),
                        doc.getString("type"),
                        doc.getString("bookType"),
                        doc.getString("mode"),
                        doc.getString("jenis"),
                        formatListText.takeIf { it.isNotBlank() }
                    ).joinToString(" ").lowercase(Locale.ROOT)

                    val hasPhysicalFlag = doc.getBoolean("isPhysical") == true ||
                            doc.getBoolean("hasPhysical") == true ||
                            doc.getBoolean("fisik") == true
                    val hasEbookFlag = doc.getBoolean("isEbook") == true ||
                            doc.getBoolean("hasEbook") == true ||
                            doc.getBoolean("digital") == true

                    val ebookUrl = listOf(
                        doc.getString("pdfUrl"),
                        doc.getString("ebookUrl"),
                        doc.getString("fileUrl"),
                        doc.getString("pdfPath"),
                        doc.getString("ebookPath")
                    ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
                    val hasEbookFile = ebookUrl.isNotBlank()

                    val mentionsBoth = rawType.contains("keduanya") ||
                            rawType.contains("both") ||
                            rawType.contains("hybrid") ||
                            rawType.contains("hibrida") ||
                            rawType.contains("fisik +") ||
                            rawType.contains("fisik &") ||
                            rawType.contains("fisik dan") ||
                            rawType.contains("physical &") ||
                            rawType.contains("physical and")
                    val mentionsPhysical = rawType.contains("fisik") ||
                            rawType.contains("physical") ||
                            rawType.contains("cetak") ||
                            rawType.contains("print")
                    val mentionsEbook = rawType.contains("ebook") ||
                            rawType.contains("e-book") ||
                            rawType.contains("pdf") ||
                            rawType.contains("digital")

                    val physicalStockCount = extractMaxLong(
                        doc,
                        "totalStock",
                        "physicalStock",
                        "stock",
                        "availableStock",
                        "totalCopies",
                        "availableCopies",
                        "copies",
                        "jumlahStok",
                        "stok",
                        "jumlahEksemplar"
                    )
                    val shelfLocation = listOf(
                        "shelf",
                        "shelfLocation",
                        "rack",
                        "rak",
                        "lokasiRak",
                        "location"
                    ).firstNotNullOfOrNull { doc.getString(it)?.takeIf { s -> s.isNotBlank() } }.orEmpty()

                    val isEbook = hasEbookFlag || mentionsBoth || mentionsEbook || hasEbookFile
                    val isPhysical = when {
                        hasPhysicalFlag || mentionsBoth || mentionsPhysical -> true
                        physicalStockCount > 0L || shelfLocation.isNotBlank() -> true
                        !isEbook -> true
                        else -> false
                    }

                    if (isPhysical) {
                        physicalBookIds += doc.id
                    }
                    if (isEbook) {
                        ebookFromBooksEntries += buildEbookEntry(doc, fallbackBookId = doc.id)
                    }

                    Log.d(
                        "DashboardAdmin",
                        "Book[${doc.id}] title='${doc.getString("title")}' rawType='$rawType' " +
                                "stock=$physicalStockCount hasPdf=$hasEbookFile -> fisik=$isPhysical ebook=$isEbook"
                    )
                }
                renderBookAndEbookStats()

                val topBooks = activeDocs
                    .sortedByDescending { doc ->
                        (doc.getLong("borrowCount") ?: doc.getLong("loanCount") ?: 0L)
                    }
                    .take(2)
                renderTopBooks(topBooks)
            }

        // 4. Ebooks (digabung dengan fallback e-book dari books tanpa double-count)
        listeners += firestore.collection("ebooks")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    tvStatEbookBadge.text = "Belum sync"
                    handleListenerError("ebooks", error)
                    return@addSnapshotListener
                }
                ebookCollectionEntries.clear()
                snapshot?.documents.orEmpty()
                    .filterNot { isArchivedDoc(it) }
                    .forEach { ebookCollectionEntries += buildEbookEntry(it, fallbackBookId = "") }
                renderBookAndEbookStats()
            }

        // 5. Borrowings (sinkron dengan Pengguna & Petugas)
        listeners += firestore.collection("borrowings")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    tvStatTransaksiBadge.text = "Belum sync"
                    handleListenerError("borrowings", error)
                    return@addSnapshotListener
                }
                val docs = snapshot?.documents.orEmpty()
                val calNow = Calendar.getInstance()
                val currentYear = calNow.get(Calendar.YEAR)
                val currentMonth = calNow.get(Calendar.MONTH)
                var monthCount = 0

                docs.forEach { doc ->
                    val date = extractDate(doc, "createdAt", "requestedAt", "borrowedAt", "loanDate", "borrowDate", "tanggalPinjam", "updatedAt")
                    if (date != null) {
                        val calDoc = Calendar.getInstance().apply { time = date }
                        if (calDoc.get(Calendar.YEAR) == currentYear &&
                            calDoc.get(Calendar.MONTH) == currentMonth
                        ) {
                            monthCount++
                        }
                    }
                }

                val sortedDocs = docs.sortedByDescending { doc ->
                    extractDate(doc, "createdAt", "requestedAt", "borrowedAt", "loanDate", "borrowDate", "tanggalPinjam", "updatedAt")?.time ?: 0L
                }

                tvStatTransaksiValue.text = numberFormat.format(docs.size)
                tvStatTransaksiBadge.text = "$monthCount bln ini"
                tvChartGrowthBadge.text = "${docs.size} tx"

                renderRecentLoans(sortedDocs.take(3))
            }

        // 6. Fines (ringkasan denda)
        listeners += firestore.collection("fines")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    handleListenerError("fines", error)
                    return@addSnapshotListener
                }

                var unpaid = 0L
                var verification = 0L
                var paid = 0L

                snapshot?.documents.orEmpty().forEach { doc ->
                    val amount = doc.getLong("amount") ?: 0L
                    when (doc.getString("status")?.trim()?.uppercase(Locale.ROOT).orEmpty()) {
                        "PAID", "LUNAS" -> paid += amount
                        "PENDING_VERIFICATION", "VERIFICATION", "VERIFIKASI" -> verification += amount
                        else -> unpaid += amount
                    }
                }

                tvFineUnpaid.text = formatRupiahCompact(unpaid)
                tvFineVerification.text = formatRupiahCompact(verification)
                tvFinePaid.text = formatRupiahCompact(paid)
            }

        // 7. Staff Activities
        listeners += firestore.collection("staff_activities")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(4)
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    handleListenerError("staff_activities", error)
                    return@addSnapshotListener
                }
                renderStaffActivities(snapshot?.documents.orEmpty())
            }
    }

    private fun renderPendingMembers(docs: List<DocumentSnapshot>) {
        val limited = docs.take(2)
        tvPendingMemberBadge.text = "${docs.size} Pending"
        containerPendingMembers.removeAllViews()

        if (limited.isEmpty()) {
            tvEmptyPendingMembers.visibility = View.VISIBLE
            return
        }
        tvEmptyPendingMembers.visibility = View.GONE

        val inflater = LayoutInflater.from(this)
        limited.forEachIndexed { index, doc ->
            val name = doc.getString("name")?.takeIf { it.isNotBlank() } ?: "Pengguna Baru"
            val nim = doc.getString("nim")?.takeIf { it.isNotBlank() }.orEmpty()
            val major = doc.getString("major")?.takeIf { it.isNotBlank() }.orEmpty()
            val meta = listOfNotNull(
                nim.takeIf { it.isNotBlank() }?.let { "NIM $it" },
                major.takeIf { it.isNotBlank() }
            ).joinToString(" • ").ifBlank { doc.getString("email").orEmpty() }

            val item = inflater.inflate(R.layout.item_dashboard_pending_member, containerPendingMembers, false)
            if (index > 0) {
                (item.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(8)
            }
            item.findViewById<TextView>(R.id.tvInitial).text =
                name.trim().split(" ").take(2).joinToString("") { it.first().uppercaseChar().toString() }
            item.findViewById<TextView>(R.id.tvName).text = name
            item.findViewById<TextView>(R.id.tvMeta).text = meta
            item.findViewById<View>(R.id.btnReview).setOnClickListener {
                open(PenggunaActivity::class.java)
            }
            containerPendingMembers.addView(item)
        }
    }

    private fun renderRecentLoans(docs: List<DocumentSnapshot>) {
        containerRecentLoans.removeAllViews()
        if (docs.isEmpty()) {
            tvEmptyRecentLoans.visibility = View.VISIBLE
            return
        }
        tvEmptyRecentLoans.visibility = View.GONE

        val inflater = LayoutInflater.from(this)
        docs.forEachIndexed { index, doc ->
            val title = doc.getString("bookTitle") ?: doc.getString("title") ?: "Judul Buku"
            val borrower = doc.getString("userName") ?: doc.getString("borrowerName") ?: "Anggota"
            val statusRaw = doc.getString("status")?.trim()?.uppercase(Locale.ROOT).orEmpty()
            val statusLabel = when (statusRaw) {
                "RETURNED", "DIKEMBALIKAN", "COMPLETED", "SELESAI" -> "Dikembalikan"
                "PENDING", "MENUNGGU" -> "Menunggu"
                "REJECTED", "DITOLAK" -> "Ditolak"
                else -> "Dipinjam"
            }
            val timeText = formatRelativeTime(
                extractDate(doc, "createdAt", "requestedAt", "borrowedAt", "loanDate", "borrowDate", "tanggalPinjam", "updatedAt")
            )

            val item = inflater.inflate(R.layout.item_dashboard_recent_loan, containerRecentLoans, false)
            if (index > 0) {
                (item.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(10)
            }
            item.findViewById<TextView>(R.id.tvTitle).text = title
            item.findViewById<TextView>(R.id.tvSubtitle).text = "Oleh: $borrower • $timeText"
            item.findViewById<TextView>(R.id.tvStatus).text = statusLabel
            containerRecentLoans.addView(item)
        }
    }

    private fun renderTopBooks(docs: List<DocumentSnapshot>) {
        containerTopBooks.removeAllViews()
        if (docs.isEmpty()) {
            tvEmptyTopBooks.visibility = View.VISIBLE
            return
        }
        tvEmptyTopBooks.visibility = View.GONE

        val inflater = LayoutInflater.from(this)
        docs.forEachIndexed { index, doc ->
            val title = doc.getString("title") ?: "Tanpa Judul"
            val author = doc.getString("author") ?: "-"
            val count = doc.getLong("borrowCount") ?: doc.getLong("loanCount") ?: 0L
            val coverKey = doc.getString("coverKey") ?: doc.getString("coverRes") ?: title
            val coverUrl = doc.getString("coverUrl").orEmpty()

            val item = inflater.inflate(R.layout.item_dashboard_top_book, containerTopBooks, false)
            if (index > 0) {
                (item.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(8)
            }
            item.findViewById<TextView>(R.id.tvTitle).text = title
            item.findViewById<TextView>(R.id.tvAuthor).text = author
            item.findViewById<TextView>(R.id.tvCount).text = "${numberFormat.format(count)}×"

            val ivCover = item.findViewById<ImageView>(R.id.ivCover)
            val fallbackRes = resolveLocalCover(coverKey) ?: R.drawable.ic_stat_book
            ivCover.setImageResource(fallbackRes)
            if (coverUrl.isNotBlank()) {
                loadImageUrl(coverUrl, ivCover, dp(84))
            }
            containerTopBooks.addView(item)
        }
    }

    private fun renderStaffActivities(docs: List<DocumentSnapshot>) {
        containerStaffActivities.removeAllViews()
        if (docs.isEmpty()) {
            tvEmptyStaffActivities.visibility = View.VISIBLE
            return
        }
        tvEmptyStaffActivities.visibility = View.GONE

        val inflater = LayoutInflater.from(this)
        docs.forEachIndexed { index, doc ->
            val message = doc.getString("message") ?: doc.getString("description") ?: "Aktivitas petugas"
            val timeText = formatRelativeTime(extractDate(doc, "createdAt"))

            val item = inflater.inflate(R.layout.item_dashboard_staff_activity, containerStaffActivities, false)
            if (index > 0) {
                (item.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(10)
            }
            item.findViewById<TextView>(R.id.tvMessage).text = message
            item.findViewById<TextView>(R.id.tvTime).text = timeText
            containerStaffActivities.addView(item)
        }
    }

    private fun resolveLocalCover(raw: String): Int? {
        val normalized = raw.lowercase(Locale.ROOT)
            .removePrefix("cover_")
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        return localCoverMap.entries.firstOrNull { normalized.contains(it.key) }?.value
    }

    private fun extractDate(doc: DocumentSnapshot, vararg fields: String): Date? {
        for (field in fields) {
            when (val value = doc.get(field)) {
                is Timestamp -> return value.toDate()
                is Date -> return value
                is Long -> if (value > 0L) return Date(value)
            }
        }
        return null
    }

    private fun formatRelativeTime(date: Date?): String {
        if (date == null) return "Baru saja"
        val diffMinutes = TimeUnit.MILLISECONDS.toMinutes((System.currentTimeMillis() - date.time).coerceAtLeast(0L))
        return when {
            diffMinutes < 1 -> "Baru saja"
            diffMinutes < 60 -> "$diffMinutes menit lalu"
            diffMinutes < 1440 -> "${diffMinutes / 60} jam lalu"
            else -> "${diffMinutes / 1440} hari lalu"
        }
    }

    private fun formatRupiahCompact(amount: Long): String {
        return when {
            amount >= 1_000_000L -> String.format(Locale("id", "ID"), "Rp %.1fjt", amount / 1_000_000.0)
            amount >= 1_000L -> "Rp ${amount / 1_000L}rb"
            else -> "Rp ${numberFormat.format(amount)}"
        }
    }

    private fun clearRealtimeListeners() {
        listeners.forEach { it.remove() }
        listeners.clear()
    }

    private fun handleListenerError(source: String, error: Exception) {
        Log.e("DashboardAdmin", "Listener error on $source", error)
        val now = System.currentTimeMillis()
        if (now - lastErrorToastAt < 10_000L) return
        lastErrorToastAt = now
        Toast.makeText(
            this,
            "Sinkronisasi $source tertunda: ${error.localizedMessage ?: "Cek rules & koneksi."}",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun renderLocalAdminProfile() {
        val currentUser = FirebaseAuthRepository.currentUser()
        val localName = UserSession.name(this)
            .ifBlank { currentUser?.displayName.orEmpty() }
            .ifBlank { "Administrator LibSpace" }
        val localPhotoUrl = currentUser?.photoUrl?.toString().orEmpty()
        renderAdminProfile(localName, "", localPhotoUrl)
    }

    private fun renderAdminProfile(name: String, rawRole: String, photoUrl: String) {
        val displayName = name.ifBlank { "Administrator LibSpace" }
        tvAdminName.text = displayName
        tvAdminInitial.text = displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "A"
        tvAdminRole.text = formatRole(rawRole)
        loadAdminPhoto(photoUrl)
    }

    private fun formatRole(rawRole: String): String {
        val label = when (rawRole.trim().uppercase(Locale.ROOT)) {
            "SUPER_ADMIN", "SUPERADMIN" -> "Super Admin"
            "ADMIN", "ADMINISTRATOR" -> "Administrator"
            else -> if (rawRole.isNotBlank()) rawRole.trim() else "Administrator"
        }
        return "$label • LibSpace Pusat"
    }

    private fun loadAdminPhoto(photoUrl: String) {
        if (photoUrl.isBlank()) {
            currentPhotoCall?.cancel()
            currentPhotoCall = null
            activePhotoUrl = null
            loadedPhotoUrl = null
            ivAdminPhoto.setImageDrawable(null)
            ivAdminPhoto.visibility = View.GONE
            tvAdminInitial.visibility = View.VISIBLE
            return
        }
        if (photoUrl == loadedPhotoUrl && ivAdminPhoto.visibility == View.VISIBLE) return
        if (photoUrl == activePhotoUrl && currentPhotoCall != null) return

        currentPhotoCall?.cancel()
        activePhotoUrl = photoUrl
        val request = runCatching { Request.Builder().url(photoUrl).build() }.getOrNull() ?: return
        val call = httpClient.newCall(request)
        currentPhotoCall = call

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (call.isCanceled()) return
                runOnUiThread {
                    if (isFinishing || isDestroyed || activePhotoUrl != photoUrl) return@runOnUiThread
                    currentPhotoCall = null
                    activePhotoUrl = null
                    if (loadedPhotoUrl != photoUrl) {
                        ivAdminPhoto.visibility = View.GONE
                        tvAdminInitial.visibility = View.VISIBLE
                    }
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val bytes = if (res.isSuccessful) runCatching { res.body?.bytes() }.getOrNull() else null
                    val bitmap = bytes?.takeIf { it.isNotEmpty() }?.let { decodeSampledBitmap(it, dp(96), dp(96)) }
                    runOnUiThread {
                        if (isFinishing || isDestroyed || activePhotoUrl != photoUrl) return@runOnUiThread
                        currentPhotoCall = null
                        activePhotoUrl = null
                        if (bitmap != null) {
                            loadedPhotoUrl = photoUrl
                            ivAdminPhoto.setImageBitmap(bitmap)
                            ivAdminPhoto.visibility = View.VISIBLE
                            tvAdminInitial.visibility = View.GONE
                        } else {
                            loadedPhotoUrl = null
                            ivAdminPhoto.visibility = View.GONE
                            tvAdminInitial.visibility = View.VISIBLE
                        }
                    }
                }
            }
        })
    }

    private fun loadImageUrl(url: String, targetView: ImageView, targetSize: Int) {
        val request = runCatching { Request.Builder().url(url).build() }.getOrNull() ?: return
        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val bytes = if (res.isSuccessful) runCatching { res.body?.bytes() }.getOrNull() else null
                    val bitmap = bytes?.takeIf { it.isNotEmpty() }?.let { decodeSampledBitmap(it, targetSize, targetSize) } ?: return
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) targetView.setImageBitmap(bitmap)
                    }
                }
            }
        })
    }

    private fun decodeSampledBitmap(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sampleSize = 1
        var halfHeight = bounds.outHeight / 2
        var halfWidth = bounds.outWidth / 2
        while ((halfHeight / sampleSize) >= reqHeight && (halfWidth / sampleSize) >= reqWidth) {
            sampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sampleSize })
    }

    private fun open(target: Class<out Activity>, extra: String? = null) {
        val intent = Intent(this, target)
        if (extra != null) intent.putExtra(extra, true)
        intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        startActivity(intent)
        finish()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}