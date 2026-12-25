package com.example.libspacelibrary

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class PenggunaActivity : AppCompatActivity() {

    private data class Pengguna(
        val docId: String,
        val uid: String,
        val nama: String,
        val userId: String,
        val role: String,
        val statusMember: String,
        val email: String,
        val phone: String,
        val tanggalDaftar: String,
        val photoUrl: String,
        val aktif: Boolean,
        val blacklisted: Boolean,
        val blacklistReason: String,
        val loanCount: Long,
        val fineAmount: Long,
        val finePaid: Boolean,
        val createdAtMs: Long
    )

    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }
    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    private var usersListener: ListenerRegistration? = null
    private val avatarExecutor = Executors.newFixedThreadPool(3)
    private val avatarCache = object : LruCache<String, Bitmap>(4 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    private val semuaPengguna = mutableListOf<Pengguna>()
    private val tampil = mutableListOf<Pengguna>()

    private lateinit var etCari: EditText
    private lateinit var btnClearCari: ImageButton
    private lateinit var tvJudulSection: TextView
    private lateinit var tvSubjudul: TextView
    private lateinit var filterBarMember: LinearLayout
    private lateinit var rvPengguna: RecyclerView
    private lateinit var emptyState: LinearLayout
    private lateinit var tvEmptyTitle: TextView
    private lateinit var tvEmptyDesc: TextView
    private lateinit var btnResetFilter: MaterialButton
    private lateinit var btnTambah: MaterialButton
    private lateinit var adapter: PenggunaAdapter

    private var activeTab = "member" // "member" | "petugas" | "blacklist"
    private var filterChip = "all" // "all" | "member-aktif" | "non-member"
    private var query = ""
    private var isFirstResume = true
    private var hasShownSyncError = false

    private val subnavIds = listOf(
        R.id.tabPenggunaMember,
        R.id.tabPetugas,
        R.id.tabBlacklist
    )

    private val chipIds = listOf(
        R.id.chipSemuaPengguna,
        R.id.chipMemberAktif,
        R.id.chipNonMember
    )

    private val blacklistRecoveryBgColor: Int by lazy { Color.parseColor("#DCFCE7") }
    private val blacklistRecoveryFgColor: Int by lazy { Color.parseColor("#15803D") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pengguna)

        AdminUi.setup(this, "Pengguna", "pengguna")

        bindViews()
        setupSubnav()
        setupChips()
        setupSearch()

        adapter = PenggunaAdapter(tampil)
        rvPengguna.layoutManager = LinearLayoutManager(this)
        rvPengguna.adapter = adapter

        btnResetFilter.setOnClickListener { resetFilters() }
        btnTambah.setOnClickListener { showAddUserSheet() }

        syncSectionHeader()
        applyFilters()
    }

    override fun onStart() {
        super.onStart()
        attachListener()
    }

    override fun onResume() {
        super.onResume()
        if (isFirstResume) {
            isFirstResume = false
        } else {
            AdminUi.bindHeaderProfile(this)
        }
        if (usersListener == null) {
            attachListener()
        }
    }

    override fun onStop() {
        usersListener?.remove()
        usersListener = null
        super.onStop()
    }

    override fun onDestroy() {
        avatarExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun bindViews() {
        etCari = findViewById(R.id.etCariPengguna)
        btnClearCari = findViewById(R.id.btnClearCariPengguna)
        tvJudulSection = findViewById(R.id.tvJudulSectionPengguna)
        tvSubjudul = findViewById(R.id.tvSubjudulPengguna)
        filterBarMember = findViewById(R.id.filterBarMember)
        rvPengguna = findViewById(R.id.rvPengguna)
        emptyState = findViewById(R.id.emptyStatePengguna)
        tvEmptyTitle = findViewById(R.id.tvEmptyTitlePengguna)
        tvEmptyDesc = findViewById(R.id.tvEmptyPengguna)
        btnResetFilter = findViewById(R.id.btnResetFilterPengguna)
        btnTambah = findViewById(R.id.btnTambahPengguna)
    }

    private fun attachListener() {
        usersListener?.remove()
        usersListener = firestore.collection("users")
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    tvSubjudul.text = "Gagal sinkron Firestore"
                    if (!hasShownSyncError) {
                        hasShownSyncError = true
                        AdminUi.toast(this, "Sinkron pengguna gagal: ${error.localizedMessage ?: "Cek rules"}")
                    }
                    return@addSnapshotListener
                }

                hasShownSyncError = false
                val docs = snapshot?.documents.orEmpty()
                semuaPengguna.clear()
                semuaPengguna.addAll(
                    docs.map { mapDocToPengguna(it) }
                        .sortedWith(
                            compareByDescending<Pengguna> { it.createdAtMs }
                                .thenBy { it.nama.lowercase(Locale.ROOT) }
                        )
                )
                applyFilters()
            }
    }

    private fun mapDocToPengguna(doc: DocumentSnapshot): Pengguna {
        val nama = (doc.getString("name") ?: doc.getString("nama") ?: doc.getString("fullName") ?: "Tanpa Nama")
            .trim()
        val email = (doc.getString("email") ?: "-").trim()
        val phone = (doc.getString("phone") ?: doc.getString("telepon") ?: doc.getString("noHp") ?: "-")
            .trim()
        val roleRaw = (doc.getString("role") ?: "USER").trim().uppercase(Locale.ROOT)
        val role = when {
            roleRaw.contains("PETUGAS") || roleRaw.contains("STAFF") || roleRaw.contains("LIBRARIAN") -> "PETUGAS"
            roleRaw.contains("ADMIN") -> "ADMIN"
            else -> "USER"
        }

        val statusRaw = (doc.getString("status") ?: doc.getString("accountStatus") ?: "Aktif").trim()
        val blacklisted = doc.getBoolean("isBlacklisted") == true ||
                doc.getBoolean("blacklisted") == true ||
                statusRaw.equals("Blacklist", ignoreCase = true) ||
                statusRaw.equals("Diblokir", ignoreCase = true)

        val aktif = if (blacklisted) {
            false
        } else {
            doc.getBoolean("isActive") ?: doc.getBoolean("aktif") ?: !(
                    statusRaw.equals("Nonaktif", ignoreCase = true) ||
                            statusRaw.equals("Inactive", ignoreCase = true) ||
                            statusRaw.equals("Suspended", ignoreCase = true)
                    )
        }

        val memberRaw = (doc.getString("membershipStatus")?.takeIf { it.isNotBlank() }
            ?: doc.getString("memberStatus")?.takeIf { it.isNotBlank() }
            ?: doc.getString("statusMember")?.takeIf { it.isNotBlank() }
            ?: "").trim()
        val memberUpper = memberRaw.uppercase(Locale.ROOT)
        val isMemberFlag = doc.getBoolean("isMember") == true

        val statusMember = when {
            blacklisted -> "Blacklist"
            memberUpper == "MEMBER AKTIF" ||
                    memberUpper == "ACTIVE" ||
                    memberUpper == "AKTIF" ||
                    memberUpper == "APPROVED" ||
                    memberUpper == "DISETUJUI" ||
                    memberUpper == "MEMBER" -> "Member Aktif"
            memberUpper == "PENDING" ||
                    memberUpper == "MENUNGGU" ||
                    memberUpper == "MENUNGGU VERIFIKASI" -> "Menunggu Verifikasi"
            memberUpper == "REJECTED" ||
                    memberUpper == "DITOLAK" -> "Ditolak"
            memberUpper == "EXPIRED" ||
                    memberUpper == "NONAKTIF" ||
                    memberUpper == "KEDALUWARSA" -> "Expired"
            isMemberFlag || roleRaw == "MEMBER" -> "Member Aktif"
            else -> "Non-Member"
        }

        val rawUid = (doc.getString("uid") ?: doc.id).trim()
        val userId = (doc.getString("memberCode") ?: doc.getString("userCode") ?: doc.getString("uid") ?: doc.id)
            .trim()
            .take(18)

        val createdAtMs = extractTimestampMs(doc, "createdAt", "joinedAt", "updatedAt")
        val tanggalDaftar = if (createdAtMs > 0L) {
            SimpleDateFormat("dd MMM yyyy", Locale("id", "ID")).format(Date(createdAtMs))
        } else {
            (doc.getString("joinedDate") ?: "-").trim().ifBlank { "-" }
        }

        val photoUrl = listOf(
            "photoUrl",
            "photoURL",
            "avatarUrl",
            "profilePhotoUrl",
            "fotoProfil",
            "profileImageUrl"
        ).firstNotNullOfOrNull { field ->
            (doc.get(field) as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }.orEmpty()

        return Pengguna(
            docId = doc.id,
            uid = rawUid,
            nama = nama,
            userId = userId,
            role = role,
            statusMember = statusMember,
            email = email,
            phone = phone,
            tanggalDaftar = tanggalDaftar,
            photoUrl = photoUrl,
            aktif = aktif,
            blacklisted = blacklisted,
            blacklistReason = (doc.getString("blacklistReason") ?: "").trim(),
            loanCount = doc.getLong("loanCount") ?: doc.getLong("borrowCount") ?: 0L,
            fineAmount = doc.getLong("fineAmount") ?: doc.getLong("denda") ?: 0L,
            finePaid = doc.getBoolean("finePaid") ?: true,
            createdAtMs = createdAtMs
        )
    }

    private fun extractTimestampMs(doc: DocumentSnapshot, vararg fields: String): Long {
        for (field in fields) {
            val value = doc.get(field) ?: continue
            when (value) {
                is Timestamp -> return value.toDate().time
                is Date -> return value.time
                is Long -> return value
            }
        }
        return 0L
    }

    private fun loadAvatar(imageView: ImageView, photoUrl: String) {
        imageView.tag = photoUrl
        imageView.setImageResource(R.drawable.profile_kosong)

        if (photoUrl.isBlank() || (!photoUrl.startsWith("https://") && !photoUrl.startsWith("http://"))) {
            return
        }

        avatarCache.get(photoUrl)?.let { cached ->
            imageView.setImageBitmap(cached)
            return
        }

        if (avatarExecutor.isShutdown || isFinishing || isDestroyed) return

        avatarExecutor.execute {
            val bitmap = fetchAvatarBitmap(photoUrl) ?: return@execute
            avatarCache.put(photoUrl, bitmap)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (imageView.tag == photoUrl) {
                    imageView.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun fetchAvatarBitmap(urlString: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
                doInput = true
            }
            connection.connect()
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { it.readBytes() }
            if (bytes.isEmpty() || bytes.size > 5 * 1024 * 1024) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxDim / sampleSize > 256) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun setupSubnav() {
        AdminUi.setActiveSegmentedTab(this, subnavIds, R.id.tabPenggunaMember)

        findViewById<View>(R.id.tabPenggunaMember).setOnClickListener {
            activeTab = "member"
            AdminUi.setActiveSegmentedTab(this, subnavIds, R.id.tabPenggunaMember)
            syncSectionHeader()
            applyFilters()
        }
        findViewById<View>(R.id.tabPetugas).setOnClickListener {
            activeTab = "petugas"
            AdminUi.setActiveSegmentedTab(this, subnavIds, R.id.tabPetugas)
            syncSectionHeader()
            applyFilters()
        }
        findViewById<View>(R.id.tabBlacklist).setOnClickListener {
            activeTab = "blacklist"
            AdminUi.setActiveSegmentedTab(this, subnavIds, R.id.tabBlacklist)
            syncSectionHeader()
            applyFilters()
        }
    }

    private fun setupChips() {
        AdminUi.setActiveSegmentedTab(this, chipIds, R.id.chipSemuaPengguna)

        findViewById<View>(R.id.chipSemuaPengguna).setOnClickListener {
            filterChip = "all"
            AdminUi.setActiveSegmentedTab(this, chipIds, R.id.chipSemuaPengguna)
            applyFilters()
        }
        findViewById<View>(R.id.chipMemberAktif).setOnClickListener {
            filterChip = "member-aktif"
            AdminUi.setActiveSegmentedTab(this, chipIds, R.id.chipMemberAktif)
            applyFilters()
        }
        findViewById<View>(R.id.chipNonMember).setOnClickListener {
            filterChip = "non-member"
            AdminUi.setActiveSegmentedTab(this, chipIds, R.id.chipNonMember)
            applyFilters()
        }
    }

    private fun setupSearch() {
        etCari.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val raw = s?.toString().orEmpty()
                query = raw.trim().lowercase(Locale.ROOT)
                btnClearCari.visibility = if (raw.isNotEmpty()) View.VISIBLE else View.GONE
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        btnClearCari.setOnClickListener {
            etCari.text.clear()
            AdminUi.toast(this, "Pencarian dihapus")
        }
    }

    private fun syncSectionHeader() {
        when (activeTab) {
            "petugas" -> {
                tvJudulSection.text = "Manajemen Petugas"
                filterBarMember.visibility = View.GONE
                btnTambah.visibility = View.GONE
            }
            "blacklist" -> {
                tvJudulSection.text = "Daftar Blacklist"
                filterBarMember.visibility = View.GONE
                btnTambah.visibility = View.GONE
            }
            else -> {
                tvJudulSection.text = "Manajemen Pengguna & Member"
                filterBarMember.visibility = View.VISIBLE
                btnTambah.visibility = View.VISIBLE
            }
        }
    }

    private fun resetFilters() {
        query = ""
        filterChip = "all"
        AdminUi.setActiveSegmentedTab(this, chipIds, R.id.chipSemuaPengguna)
        if (etCari.text.isNotEmpty()) {
            etCari.text.clear()
        } else {
            applyFilters()
        }
    }

    private fun applyFilters() {
        val pool = when (activeTab) {
            "petugas" -> semuaPengguna.filter { !it.blacklisted && it.role == "PETUGAS" }
            "blacklist" -> semuaPengguna.filter { it.blacklisted }
            else -> semuaPengguna.filter { !it.blacklisted && it.role != "PETUGAS" && it.role != "ADMIN" }
        }

        val filteredByChip = if (activeTab == "member") {
            pool.filter { user ->
                when (filterChip) {
                    "member-aktif" -> user.statusMember.equals("Member Aktif", ignoreCase = true)
                    "non-member" -> !user.statusMember.equals("Member Aktif", ignoreCase = true)
                    else -> true
                }
            }
        } else {
            pool
        }

        tampil.clear()
        tampil.addAll(
            filteredByChip.filter { user ->
                if (query.isEmpty()) true
                else {
                    val hay = "${user.nama} ${user.userId} ${user.email} ${user.phone} ${user.blacklistReason}"
                        .lowercase(Locale.ROOT)
                    hay.contains(query)
                }
            }
        )

        adapter.notifyDataSetChanged()

        val hasFilter = query.isNotEmpty() || (activeTab == "member" && filterChip != "all")
        tvSubjudul.text = if (hasFilter) {
            "${tampil.size} dari ${pool.size} akun • Terfilter"
        } else {
            "${pool.size} akun • Sinkron Firestore"
        }

        if (tampil.isEmpty()) {
            rvPengguna.visibility = View.GONE
            emptyState.visibility = View.VISIBLE
            if (pool.isEmpty()) {
                tvEmptyTitle.text = when (activeTab) {
                    "petugas" -> "Belum Ada Petugas"
                    "blacklist" -> "Tidak Ada Akun Blacklist"
                    else -> "Belum Ada Data Pengguna"
                }
                tvEmptyDesc.text = "Data akun akan muncul otomatis setelah tersinkron dengan Firestore."
                btnResetFilter.visibility = View.GONE
            } else {
                tvEmptyTitle.text = "Akun Tidak Ditemukan"
                tvEmptyDesc.text = "Coba ubah kata kunci pencarian atau reset filter yang aktif."
                btnResetFilter.visibility = if (hasFilter) View.VISIBLE else View.GONE
            }
        } else {
            rvPengguna.visibility = View.VISIBLE
            emptyState.visibility = View.GONE
            btnResetFilter.visibility = View.GONE
        }
    }

    private fun showDetailSheet(user: Pengguna) {
        val isPetugas = user.role == "PETUGAS"
        val isAdmin = user.role == "ADMIN"
        val (dialog, root) = createSheetContainer(
            title = user.nama,
            subtitle = if (isPetugas) "Detail akun petugas" else if (isAdmin) "Detail akun admin" else "Detail akun pemustaka"
        )

        val rows = buildList {
            add("User ID" to user.userId)
            add("Role" to user.role)
            if (!isPetugas && !isAdmin) add("Keanggotaan" to user.statusMember)
            add("Status Akun" to if (user.blacklisted) "Blacklist" else if (user.aktif) "Aktif" else "Nonaktif")
            add("Email" to user.email)
            add("Telepon" to user.phone)
            add("Terdaftar" to user.tanggalDaftar)
            if (user.blacklistReason.isNotBlank()) add("Alasan Blacklist" to user.blacklistReason)
        }

        rows.forEach { (label, value) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, dp(8))
            }
            row.addView(
                poppinsText(label, 11.5f, bold = false, colorRes = R.color.muted).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.42f)
                }
            )
            row.addView(
                poppinsText(value, 12f, bold = true, colorRes = R.color.on_surface).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.58f)
                    textAlignment = View.TEXT_ALIGNMENT_VIEW_END
                }
            )
            root.addView(row)
        }

        if (!isPetugas && !isAdmin) {
            val btnBlacklistAction = MaterialButton(this).apply {
                text = if (user.blacklisted) "✓ Cabut Blacklist" else "Masukkan ke Blacklist"
                isAllCaps = false
                cornerRadius = dp(12)
                if (user.blacklisted) {
                    backgroundTintList = ColorStateList.valueOf(blacklistRecoveryBgColor)
                    setTextColor(blacklistRecoveryFgColor)
                } else {
                    backgroundTintList = ContextCompat.getColorStateList(this@PenggunaActivity, R.color.error_container)
                    setTextColor(ContextCompat.getColor(this@PenggunaActivity, R.color.error))
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
                    topMargin = dp(14)
                }
                setOnClickListener {
                    dialog.dismiss()
                    if (user.blacklisted) showRemoveBlacklistSheet(user) else showBlacklistSheet(user)
                }
            }
            root.addView(btnBlacklistAction)
        }

        val btnClose = MaterialButton(this).apply {
            text = "Tutup"
            isAllCaps = false
            cornerRadius = dp(12)
            backgroundTintList = ContextCompat.getColorStateList(this@PenggunaActivity, R.color.primary)
            setTextColor(ContextCompat.getColor(this@PenggunaActivity, R.color.white))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
                topMargin = dp(8)
            }
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(btnClose)

        dialog.setContentView(root)
        dialog.show()
    }

    private fun showBlacklistSheet(user: Pengguna) {
        val (dialog, root) = createSheetContainer(
            title = "Blacklist Akun",
            subtitle = user.nama,
            badgeDanger = true,
            centerMessage = "Blacklist \"${user.nama}\"?",
            centerDescription = "Akun akan diblokir dan dipindahkan ke tab Blacklist."
        )

        val etReason = buildInput("Alasan blacklist (wajib) *", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES).apply {
            if (user.blacklistReason.isNotBlank()) setText(user.blacklistReason)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(88)).apply {
                topMargin = dp(12)
            }
            gravity = Gravity.TOP or Gravity.START
            maxLines = 3
            isSingleLine = false
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        root.addView(etReason)

        val (btnCancel, btnConfirm) = createActionRow(
            dialog = dialog,
            saveText = "Blacklist",
            confirmTintRes = R.color.error
        )
        root.addView(btnCancel.parent as View)

        btnConfirm.setOnClickListener {
            val reason = etReason.text.toString().trim()
            if (reason.isEmpty()) {
                etReason.error = "Alasan blacklist wajib diisi"
                return@setOnClickListener
            }

            btnConfirm.isEnabled = false
            btnCancel.isEnabled = false
            btnConfirm.text = "Menyimpan..."

            val adminUid = auth.currentUser?.uid.orEmpty()
            val blacklistPayload = hashMapOf<String, Any>(
                "userId" to user.docId,
                "userName" to user.nama,
                "email" to user.email,
                "reason" to reason,
                "active" to true,
                "blacklistedBy" to adminUid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            firestore.collection("blacklist").document(user.docId)
                .set(blacklistPayload, SetOptions.merge())
                .continueWithTask {
                    firestore.collection("users").document(user.docId)
                        .update(
                            mapOf(
                                "isBlacklisted" to true,
                                "blacklisted" to true,
                                "isActive" to false,
                                "status" to "Blacklist",
                                "blacklistReason" to reason,
                                "blacklistedAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                }
                .addOnSuccessListener {
                    dialog.dismiss()
                    AdminUi.toast(this, "${user.nama} dimasukkan ke Blacklist")
                }
                .addOnFailureListener { e ->
                    btnConfirm.isEnabled = true
                    btnCancel.isEnabled = true
                    btnConfirm.text = "Blacklist"
                    AdminUi.toast(this, "Gagal blacklist: ${e.localizedMessage}")
                }
        }

        dialog.setContentView(root)
        dialog.show()
    }

    private fun showRemoveBlacklistSheet(user: Pengguna) {
        val desc = if (user.blacklistReason.isNotBlank()) {
            "Alasan: ${user.blacklistReason}\nKembalikan akun ${user.nama} menjadi Aktif?"
        } else {
            "Kembalikan akun ${user.nama} dari Blacklist menjadi Aktif?"
        }

        val (dialog, root) = createSheetContainer(
            title = "Cabut Blacklist",
            subtitle = user.nama,
            badgeDanger = false,
            centerMessage = "Pulihkan \"${user.nama}\"?",
            centerDescription = desc
        )

        val (btnCancel, btnConfirm) = createActionRow(
            dialog = dialog,
            saveText = "Pulihkan Akun",
            confirmTintRes = R.color.primary
        )
        btnConfirm.backgroundTintList = ColorStateList.valueOf(blacklistRecoveryFgColor)
        btnConfirm.setTextColor(Color.WHITE)
        root.addView(btnCancel.parent as View)

        btnConfirm.setOnClickListener {
            btnConfirm.isEnabled = false
            btnCancel.isEnabled = false
            btnConfirm.text = "Memulihkan..."

            firestore.collection("blacklist").document(user.docId)
                .set(
                    mapOf(
                        "active" to false,
                        "unblacklistedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
                .continueWithTask {
                    firestore.collection("users").document(user.docId)
                        .update(
                            mapOf(
                                "isBlacklisted" to false,
                                "blacklisted" to false,
                                "isActive" to true,
                                "status" to "Aktif",
                                "blacklistReason" to FieldValue.delete(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                }
                .addOnSuccessListener {
                    dialog.dismiss()
                    AdminUi.toast(this, "Blacklist ${user.nama} dicabut")
                }
                .addOnFailureListener { e ->
                    btnConfirm.isEnabled = true
                    btnCancel.isEnabled = true
                    btnConfirm.text = "Pulihkan Akun"
                    AdminUi.toast(this, "Gagal cabut blacklist: ${e.localizedMessage}")
                }
        }

        dialog.setContentView(root)
        dialog.show()
    }

    private fun showEditSheet(user: Pengguna) {
        val (dialog, root) = createSheetContainer(
            title = "Edit Akun Petugas",
            subtitle = "Perbarui nama dan nomor kontak petugas di Firestore"
        )

        val etNama = buildInput("Nama lengkap *", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS).apply {
            setText(user.nama)
        }
        val etPhone = buildInput("No. HP / WhatsApp", InputType.TYPE_CLASS_PHONE).apply {
            if (user.phone != "-") setText(user.phone)
        }

        root.addView(etNama)
        root.addView(etPhone.apply {
            layoutParams = (layoutParams as LinearLayout.LayoutParams).apply { topMargin = dp(8) }
        })

        val (btnCancel, btnSave) = createActionRow(dialog, saveText = "Simpan")
        root.addView(btnCancel.parent as View)

        btnSave.setOnClickListener {
            val baru = etNama.text.toString().trim()
            val phoneBaru = etPhone.text.toString().trim()
            if (baru.isEmpty()) {
                etNama.error = "Nama wajib diisi"
                return@setOnClickListener
            }

            btnSave.isEnabled = false
            btnCancel.isEnabled = false
            btnSave.text = "Menyimpan..."

            firestore.collection("users").document(user.docId)
                .update(
                    mapOf(
                        "name" to baru,
                        "phone" to phoneBaru,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .addOnSuccessListener {
                    dialog.dismiss()
                    AdminUi.toast(this, "Akun petugas diperbarui")
                }
                .addOnFailureListener { e ->
                    btnSave.isEnabled = true
                    btnCancel.isEnabled = true
                    btnSave.text = "Simpan"
                    AdminUi.toast(this, "Gagal update: ${e.localizedMessage}")
                }
        }

        dialog.setContentView(root)
        dialog.show()
    }

    private fun showRiwayatPinjamSheet(user: Pengguna) {
        val (dialog, root) = createSheetContainer(
            title = "Riwayat Peminjaman",
            subtitle = "${user.nama} • ${user.userId}"
        )

        val tvStatus = poppinsText("Memuat riwayat peminjaman...", 12f, bold = false, colorRes = R.color.muted).apply {
            setPadding(0, dp(2), 0, dp(10))
        }
        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scrollContainer = ScrollView(this).apply {
            isNestedScrollingEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(listContainer)
        }
        root.addView(tvStatus)
        root.addView(scrollContainer)

        val btnClose = MaterialButton(this).apply {
            text = "Tutup"
            isAllCaps = false
            cornerRadius = dp(12)
            backgroundTintList = ContextCompat.getColorStateList(this@PenggunaActivity, R.color.primary)
            setTextColor(ContextCompat.getColor(this@PenggunaActivity, R.color.white))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
                topMargin = dp(14)
            }
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(btnClose)

        dialog.setContentView(root)
        dialog.show()

        fun showEmpty() {
            if (isFinishing || isDestroyed || !dialog.isShowing) return
            tvStatus.text = if (user.loanCount > 0L) {
                "Total tercatat di profil: ${user.loanCount} peminjaman"
            } else {
                "Belum ada riwayat peminjaman."
            }
        }

        fun renderDocs(docs: List<DocumentSnapshot>) {
            if (isFinishing || isDestroyed || !dialog.isShowing) return
            val recentDocs = docs
                .sortedByDescending {
                    extractTimestampMs(it, "borrowedAt", "borrowDate", "createdAt", "requestedAt", "updatedAt")
                }
                .take(10)

            listContainer.removeAllViews()
            tvStatus.text = "${recentDocs.size} transaksi terbaru ditemukan:"

            if (recentDocs.size > 4) {
                scrollContainer.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(320)
                )
            }

            val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))
            recentDocs.forEach { d ->
                val judul = d.getString("bookTitle")
                    ?: d.getString("title")
                    ?: d.getString("judul")
                    ?: d.getString("namaBuku")
                    ?: "Buku"
                val formatRaw = (d.getString("format") ?: d.getString("type")).orEmpty().trim()
                val formatLabel = when {
                    formatRaw.contains("EBOOK", ignoreCase = true) ||
                            formatRaw.contains("E-BOOK", ignoreCase = true) ||
                            formatRaw.contains("DIGITAL", ignoreCase = true) -> "E-book"
                    formatRaw.isNotBlank() -> "Buku Fisik"
                    else -> ""
                }
                val dateMs = extractTimestampMs(d, "borrowedAt", "borrowDate", "createdAt", "requestedAt", "updatedAt")
                val metaText = buildList {
                    if (formatLabel.isNotBlank()) add(formatLabel)
                    if (dateMs > 0L) add(dateFmt.format(Date(dateMs)))
                }.joinToString(" • ").ifBlank { "-" }

                val rawLoanStatus = (d.getString("status") ?: "DIPINJAM").trim()
                val (statusLabel, badgeBg, badgeFg) = formatLoanStatus(rawLoanStatus)

                val card = MaterialCardView(this).apply {
                    radius = dp(12).toFloat()
                    cardElevation = 0f
                    strokeWidth = dp(1)
                    strokeColor = ContextCompat.getColor(this@PenggunaActivity, R.color.border_soft)
                    setCardBackgroundColor(ContextCompat.getColor(this@PenggunaActivity, R.color.surface))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }

                val leftCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(10)
                    }
                }
                leftCol.addView(
                    poppinsText(judul, 12.5f, bold = true, colorRes = R.color.on_surface).apply {
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    }
                )
                leftCol.addView(
                    poppinsText(metaText, 10.5f, bold = false, colorRes = R.color.muted).apply {
                        setPadding(0, dp(3), 0, 0)
                    }
                )

                val badge = poppinsText(statusLabel, 10f, bold = true, colorRes = badgeFg).apply {
                    setBackgroundResource(badgeBg)
                    setPadding(dp(9), dp(4), dp(9), dp(4))
                    maxLines = 1
                }

                row.addView(leftCol)
                row.addView(badge)
                card.addView(row)
                listContainer.addView(card)
            }
        }

        val lookupIds = listOf(user.docId, user.uid).filter { it.isNotBlank() }.distinct()
        if (lookupIds.isEmpty()) {
            showEmpty()
            return
        }

        fun fetchCollection(
            collectionName: String,
            onResult: (List<DocumentSnapshot>) -> Unit,
            onError: () -> Unit
        ) {
            val col = firestore.collection(collectionName)
            val task = if (lookupIds.size == 1) {
                col.whereEqualTo("userId", lookupIds.first()).get()
            } else {
                col.whereIn("userId", lookupIds).get()
            }
            task.addOnSuccessListener { snap -> onResult(snap.documents) }
                .addOnFailureListener { onError() }
        }

        fetchCollection(
            collectionName = "borrowings",
            onResult = { borrowingDocs ->
                if (borrowingDocs.isNotEmpty()) {
                    renderDocs(borrowingDocs)
                } else {
                    fetchCollection(
                        collectionName = "loans",
                        onResult = { loanDocs ->
                            if (loanDocs.isNotEmpty()) renderDocs(loanDocs) else showEmpty()
                        },
                        onError = { showEmpty() }
                    )
                }
            },
            onError = {
                fetchCollection(
                    collectionName = "loans",
                    onResult = { loanDocs ->
                        if (loanDocs.isNotEmpty()) renderDocs(loanDocs) else showEmpty()
                    },
                    onError = { showEmpty() }
                )
            }
        )
    }

    private fun formatLoanStatus(raw: String): Triple<String, Int, Int> {
        return when (raw.trim().uppercase(Locale.ROOT)) {
            "ACTIVE", "BORROWED", "DIPINJAM" ->
                Triple("Dipinjam", R.drawable.bg_pill_lime, R.color.on_tertiary_fixed_variant)
            "APPROVED", "DISETUJUI" ->
                Triple("Disetujui", R.drawable.bg_pill_lime, R.color.on_tertiary_fixed_variant)
            "PENDING", "MENUNGGU" ->
                Triple("Menunggu", R.drawable.bg_pill_neutral, R.color.primary)
            "EXTENSION_PENDING" ->
                Triple("Ajuan Perpanjang", R.drawable.bg_pill_neutral, R.color.primary)
            "RETURN_REQUESTED" ->
                Triple("Ajuan Kembali", R.drawable.bg_pill_neutral, R.color.primary)
            "RETURNED", "DIKEMBALIKAN", "COMPLETED", "SELESAI" ->
                Triple("Dikembalikan", R.drawable.bg_pill_neutral, R.color.primary)
            "OVERDUE", "TERLAMBAT" ->
                Triple("Terlambat", R.drawable.bg_pill_error, R.color.error)
            "REJECTED", "DITOLAK", "CANCELLED", "DIBATALKAN" ->
                Triple("Ditolak", R.drawable.bg_pill_error, R.color.error)
            else ->
                Triple(raw.ifBlank { "Dipinjam" }, R.drawable.bg_pill_neutral, R.color.primary)
        }
    }

    private fun showRiwayatDendaSheet(user: Pengguna) {
        val (dialog, root) = createSheetContainer(
            title = "Riwayat Denda",
            subtitle = "${user.nama} • ${user.userId}"
        )

        val formatter = NumberFormat.getCurrencyInstance(Locale("id", "ID")).apply {
            maximumFractionDigits = 0
        }
        val nominalText = formatter.format(user.fineAmount)
        val statusText = if (user.fineAmount <= 0L) "Bersih" else if (user.finePaid) "Lunas" else "Belum Lunas"

        root.addView(
            poppinsText("Total Denda: $nominalText", 15f, bold = true, colorRes = R.color.on_surface).apply {
                setPadding(0, dp(4), 0, dp(4))
            }
        )
        root.addView(
            poppinsText("Status: $statusText", 12f, bold = false, colorRes = R.color.muted).apply {
                setPadding(0, 0, 0, dp(12))
            }
        )

        val btnClose = MaterialButton(this).apply {
            text = "Tutup"
            isAllCaps = false
            cornerRadius = dp(12)
            backgroundTintList = ContextCompat.getColorStateList(this@PenggunaActivity, R.color.primary)
            setTextColor(ContextCompat.getColor(this@PenggunaActivity, R.color.white))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
                topMargin = dp(14)
            }
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(btnClose)

        dialog.setContentView(root)
        dialog.show()
    }

    private fun showAddUserSheet() {
        val (dialog, root) = createSheetContainer(
            title = "Tambah Pengguna / Member",
            subtitle = "Simpan profil pemustaka ke Firestore users"
        )

        val etNama = buildInput("Nama lengkap *", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val etEmail = buildInput("Email *", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val etPhone = buildInput("No. HP / WhatsApp", InputType.TYPE_CLASS_PHONE)

        root.addView(etNama)
        root.addView(etEmail.apply { layoutParams = (layoutParams as LinearLayout.LayoutParams).apply { topMargin = dp(8) } })
        root.addView(etPhone.apply { layoutParams = (layoutParams as LinearLayout.LayoutParams).apply { topMargin = dp(8) } })

        val (btnCancel, btnSave) = createActionRow(dialog, saveText = "Simpan")
        root.addView(btnCancel.parent as View)

        btnSave.setOnClickListener {
            val nama = etNama.text.toString().trim()
            val email = etEmail.text.toString().trim()
            val phone = etPhone.text.toString().trim()
            if (nama.isEmpty()) {
                etNama.error = "Nama wajib diisi"
                return@setOnClickListener
            }
            if (email.isEmpty()) {
                etEmail.error = "Email wajib diisi"
                return@setOnClickListener
            }

            btnSave.isEnabled = false
            btnCancel.isEnabled = false
            btnSave.text = "Menyimpan..."

            val payload = hashMapOf<String, Any>(
                "name" to nama,
                "email" to email,
                "phone" to phone,
                "role" to "USER",
                "membershipStatus" to "ACTIVE",
                "memberStatus" to "Member Aktif",
                "isMember" to true,
                "status" to "Aktif",
                "isActive" to true,
                "isBlacklisted" to false,
                "loanCount" to 0L,
                "fineAmount" to 0L,
                "finePaid" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection("users").add(payload)
                .addOnSuccessListener {
                    dialog.dismiss()
                    AdminUi.toast(this, "Akun $nama ditambahkan")
                }
                .addOnFailureListener { e ->
                    btnSave.isEnabled = true
                    btnCancel.isEnabled = true
                    btnSave.text = "Simpan"
                    AdminUi.toast(this, "Gagal simpan: ${e.localizedMessage}")
                }
        }

        dialog.setContentView(root)
        dialog.show()
    }

    private fun toggleStatus(user: Pengguna) {
        if (user.blacklisted) {
            showRemoveBlacklistSheet(user)
            return
        }

        val nextActive = !user.aktif
        val nextStatus = if (nextActive) "Aktif" else "Nonaktif"
        val (dialog, root) = createSheetContainer(
            title = if (user.aktif) "Nonaktifkan Akun" else "Aktifkan Akun",
            subtitle = user.nama,
            badgeDanger = user.aktif,
            centerMessage = if (user.aktif) "Nonaktifkan \"${user.nama}\"?" else "Aktifkan kembali \"${user.nama}\"?",
            centerDescription = if (user.aktif) {
                "Akun tidak akan bisa login atau memproses transaksi sampai diaktifkan kembali."
            } else {
                "Akun akan kembali aktif dan dapat digunakan sesuai perannya."
            }
        )

        val (btnCancel, btnConfirm) = createActionRow(
            dialog = dialog,
            saveText = if (user.aktif) "Nonaktifkan" else "Aktifkan",
            confirmTintRes = if (user.aktif) R.color.error else R.color.primary
        )
        root.addView(btnCancel.parent as View)

        btnConfirm.setOnClickListener {
            btnConfirm.isEnabled = false
            btnCancel.isEnabled = false
            btnConfirm.text = "Memproses..."
            firestore.collection("users").document(user.docId)
                .update(
                    mapOf(
                        "isActive" to nextActive,
                        "status" to nextStatus,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .addOnSuccessListener {
                    dialog.dismiss()
                    AdminUi.toast(this, "Akun ${user.nama} diubah jadi $nextStatus")
                }
                .addOnFailureListener { e ->
                    btnConfirm.isEnabled = true
                    btnCancel.isEnabled = true
                    btnConfirm.text = if (user.aktif) "Nonaktifkan" else "Aktifkan"
                    AdminUi.toast(this, "Gagal update status: ${e.localizedMessage}")
                }
        }

        dialog.setContentView(root)
        dialog.show()
    }

    private fun createSheetContainer(
        title: String,
        subtitle: String,
        badgeDanger: Boolean? = null,
        centerMessage: String? = null,
        centerDescription: String? = null
    ): Pair<BottomSheetDialog, LinearLayout> {
        val dialog = BottomSheetDialog(this)
        val radiusTop = dp(22).toFloat()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(ContextCompat.getColor(this@PenggunaActivity, R.color.surface_container_lowest))
                cornerRadii = floatArrayOf(radiusTop, radiusTop, radiusTop, radiusTop, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(18), dp(12), dp(18), dp(18))
        }

        root.addView(View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(ContextCompat.getColor(this@PenggunaActivity, R.color.border))
            }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
        })

        root.addView(poppinsText(title, 16f, bold = true, colorRes = R.color.on_surface, keepFontPadding = true))
        root.addView(
            poppinsText(subtitle, 11.5f, bold = false, colorRes = R.color.muted, keepFontPadding = true).apply {
                setPadding(0, dp(2), 0, dp(12))
            }
        )

        root.addView(View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@PenggunaActivity, R.color.border_soft))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                bottomMargin = dp(14)
            }
        })

        if (badgeDanger != null) {
            val badgeCard = MaterialCardView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(54), dp(54)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                radius = dp(27).toFloat()
                cardElevation = 0f
                strokeWidth = 0
                if (badgeDanger) {
                    setCardBackgroundColor(ContextCompat.getColor(this@PenggunaActivity, R.color.error_container))
                } else {
                    setCardBackgroundColor(blacklistRecoveryBgColor)
                }
            }
            badgeCard.addView(ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER)
                setPadding(dp(2), dp(2), dp(2), dp(2))
                setImageResource(R.drawable.ic_sheet_account_status)
                if (badgeDanger) {
                    ImageViewCompat.setImageTintList(
                        this,
                        ContextCompat.getColorStateList(this@PenggunaActivity, R.color.error)
                    )
                } else {
                    ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(blacklistRecoveryFgColor))
                }
            })
            root.addView(badgeCard)
        }

        if (!centerMessage.isNullOrBlank()) {
            root.addView(
                poppinsText(centerMessage, 14f, bold = true, colorRes = R.color.on_surface, keepFontPadding = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(12), dp(8), dp(6))
                }
            )
        }

        if (!centerDescription.isNullOrBlank()) {
            root.addView(
                poppinsText(centerDescription, 12f, bold = false, colorRes = R.color.muted, keepFontPadding = true).apply {
                    gravity = Gravity.CENTER
                    setLineSpacing(dp(3).toFloat(), 1f)
                    setPadding(dp(8), 0, dp(8), dp(6))
                }
            )
        }

        dialog.setOnShowListener {
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
            sheet?.setBackgroundColor(Color.TRANSPARENT)
            sheet?.let {
                val behavior = BottomSheetBehavior.from(it)
                behavior.isFitToContents = true
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
            }
        }
        return dialog to root
    }

    private fun createActionRow(
        dialog: BottomSheetDialog,
        saveText: String,
        confirmTintRes: Int = R.color.primary
    ): Pair<MaterialButton, MaterialButton> {
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }
        val btnCancel = MaterialButton(this).apply {
            text = "Batal"
            isAllCaps = false
            textSize = 12f
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(12)
            backgroundTintList = ContextCompat.getColorStateList(this@PenggunaActivity, R.color.surface_container)
            setTextColor(ContextCompat.getColor(this@PenggunaActivity, R.color.on_surface))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        val btnSave = MaterialButton(this).apply {
            text = saveText
            isAllCaps = false
            textSize = 12f
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(12)
            backgroundTintList = ContextCompat.getColorStateList(this@PenggunaActivity, confirmTintRes)
            setTextColor(ContextCompat.getColor(this@PenggunaActivity, R.color.white))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.25f).apply { marginStart = dp(10) }
        }
        row.addView(btnCancel)
        row.addView(btnSave)
        return btnCancel to btnSave
    }

    private fun buildInput(hint: String, inputType: Int): EditText {
        val font = ResourcesCompat.getFont(this, R.font.poppins_regular)
        return EditText(this).apply {
            this.hint = hint
            this.inputType = inputType
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@PenggunaActivity, R.color.on_surface))
            setHintTextColor(ContextCompat.getColor(this@PenggunaActivity, R.color.outline))
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(12), 0, dp(12), 0)
            maxLines = 1
            isSingleLine = true
            if (font != null) typeface = font
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46))
        }
    }

    private fun poppinsText(
        text: String,
        sizeSp: Float,
        bold: Boolean,
        colorRes: Int,
        keepFontPadding: Boolean = false
    ): TextView {
        val font = ResourcesCompat.getFont(
            this,
            if (bold) R.font.poppins_bold else R.font.poppins_regular
        )
        return TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(ContextCompat.getColor(this@PenggunaActivity, colorRes))
            includeFontPadding = keepFontPadding
            if (font != null) typeface = font
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private inner class PenggunaAdapter(private val items: MutableList<Pengguna>) :
        RecyclerView.Adapter<PenggunaAdapter.PenggunaViewHolder>() {

        inner class PenggunaViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val avatar: ImageView = view.findViewById(R.id.ivAvatarPengguna)
            val nama: TextView = view.findViewById(R.id.tvNamaPengguna)
            val statusAkun: TextView = view.findViewById(R.id.tvStatusAkun)
            val id: TextView = view.findViewById(R.id.tvIdPengguna)
            val statusMember: TextView = view.findViewById(R.id.tvStatusMember)
            val tanggal: TextView = view.findViewById(R.id.tvTanggalDaftar)
            val email: TextView = view.findViewById(R.id.tvEmailPengguna)
            val phone: TextView = view.findViewById(R.id.tvTeleponPengguna)
            val detail: Button = view.findViewById(R.id.btnDetailPengguna)
            val edit: Button = view.findViewById(R.id.btnEditPengguna)
            val pinjam: Button = view.findViewById(R.id.btnRiwayatPinjam)
            val denda: Button = view.findViewById(R.id.btnRiwayatDenda)
            val toggle: Button = view.findViewById(R.id.btnTogglePengguna)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PenggunaViewHolder =
            PenggunaViewHolder(layoutInflater.inflate(R.layout.item_pengguna, parent, false))

        override fun onBindViewHolder(holder: PenggunaViewHolder, position: Int) {
            val user = items[position]
            val isPetugas = user.role == "PETUGAS"

            loadAvatar(holder.avatar, user.photoUrl)
            holder.nama.text = user.nama
            holder.statusAkun.text = if (user.blacklisted) "Blacklist" else if (user.aktif) "Aktif" else "Nonaktif"
            holder.statusAkun.setBackgroundResource(
                if (user.aktif && !user.blacklisted) R.drawable.bg_pill_lime else R.drawable.bg_pill_error
            )
            holder.id.text = user.userId
            holder.statusMember.visibility = if (isPetugas || user.blacklisted) View.GONE else View.VISIBLE
            holder.statusMember.text = user.statusMember
            holder.tanggal.text = "Daftar: ${user.tanggalDaftar}"
            holder.email.text = user.email
            holder.phone.text = user.phone

            holder.edit.visibility = if (isPetugas && !user.blacklisted) View.VISIBLE else View.GONE
            holder.pinjam.visibility = if (isPetugas || user.blacklisted) View.GONE else View.VISIBLE
            holder.denda.visibility = if (isPetugas || user.blacklisted) View.GONE else View.VISIBLE

            val toggleParams = holder.toggle.layoutParams as LinearLayout.LayoutParams
            toggleParams.marginStart = if (isPetugas || user.blacklisted) 0 else dp(8)
            holder.toggle.layoutParams = toggleParams

            holder.toggle.text = when {
                user.blacklisted -> "✓ Cabut Blacklist"
                user.aktif -> "⊘ Nonaktifkan"
                else -> "✓ Aktifkan"
            }

            if (user.blacklisted) {
                holder.toggle.backgroundTintList = ColorStateList.valueOf(blacklistRecoveryBgColor)
                holder.toggle.setTextColor(blacklistRecoveryFgColor)
            } else {
                holder.toggle.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(
                        this@PenggunaActivity,
                        if (user.aktif) R.color.error_container else R.color.secondary_container
                    )
                )
                holder.toggle.setTextColor(
                    ContextCompat.getColor(
                        this@PenggunaActivity,
                        if (user.aktif) R.color.error else R.color.primary
                    )
                )
            }

            holder.detail.setOnClickListener { showDetailSheet(user) }
            holder.edit.setOnClickListener { showEditSheet(user) }
            holder.pinjam.setOnClickListener { showRiwayatPinjamSheet(user) }
            holder.denda.setOnClickListener { showRiwayatDendaSheet(user) }
            holder.toggle.setOnClickListener { toggleStatus(user) }
        }

        override fun getItemCount() = items.size
    }
}