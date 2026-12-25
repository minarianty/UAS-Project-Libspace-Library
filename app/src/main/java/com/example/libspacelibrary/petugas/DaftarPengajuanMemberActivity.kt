package com.example.libspacelibrary.petugas

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.example.libspacelibrary.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Locale

class DaftarPengajuanMemberActivity : AppCompatActivity() {

    private val db by lazy { FirebaseFirestore.getInstance() }
    private var usersListener: ListenerRegistration? = null
    private var requestsListener: ListenerRegistration? = null

    private lateinit var etCariPengajuan: EditText
    private lateinit var spinnerPeriodePengajuan: Spinner

    private lateinit var btnFilterSemua: MaterialButton
    private lateinit var btnFilterPending: MaterialButton
    private lateinit var btnFilterDisetujui: MaterialButton
    private lateinit var btnFilterDitolak: MaterialButton

    private lateinit var tvBannerPendingCount: TextView
    private lateinit var tvJumlahPengajuan: TextView
    private lateinit var containerDaftarPengajuan: LinearLayout
    private lateinit var tvEmptyPengajuan: TextView
    private lateinit var btnKembaliDashboard: MaterialButton

    private data class PengajuanMember(
        val id: String,
        val userId: String,
        val nama: String,
        val email: String,
        val tanggal: String,
        val rawTimestamp: Long,
        val status: String,
        val source: String
    )

    private var itemsFromUsers = listOf<PengajuanMember>()
    private var itemsFromRequests = listOf<PengajuanMember>()
    private var filterStatus = "Semua"
    private val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_daftar_pengajuan_member)

        PetugasUi.setup(this, "Member", "member")

        initViews()
        setupPeriodeSpinner()
        setupListeners()
        updateTabStyle()
        muatDataRealtime()
    }

    private fun initViews() {
        etCariPengajuan = findViewById(R.id.etCariPengajuan)
        spinnerPeriodePengajuan = findViewById(R.id.spinnerPeriodePengajuan)

        btnFilterSemua = findViewById(R.id.btnFilterSemua)
        btnFilterPending = findViewById(R.id.btnFilterPending)
        btnFilterDisetujui = findViewById(R.id.btnFilterDisetujui)
        btnFilterDitolak = findViewById(R.id.btnFilterDitolak)

        tvBannerPendingCount = findViewById(R.id.tvBannerPendingCount)
        tvJumlahPengajuan = findViewById(R.id.tvJumlahPengajuan)
        containerDaftarPengajuan = findViewById(R.id.containerDaftarPengajuan)
        tvEmptyPengajuan = findViewById(R.id.tvEmptyPengajuan)
        btnKembaliDashboard = findViewById(R.id.btnKembaliDashboard)
    }

    private fun setupPeriodeSpinner() {
        val periode = listOf(
            "Semua Periode",
            "7 Hari Terakhir",
            "30 Hari Terakhir"
        )
        val adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            periode
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent) as TextView
                view.textSize = 12.5f
                view.typeface = ResourcesCompat.getFont(this@DaftarPengajuanMemberActivity, R.font.poppins_regular)
                view.setTextColor(ContextCompat.getColor(this@DaftarPengajuanMemberActivity, R.color.on_surface))
                view.setPadding(dp(4), 0, dp(4), 0)
                return view
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getDropDownView(position, convertView, parent) as TextView
                view.textSize = 12.5f
                view.typeface = ResourcesCompat.getFont(this@DaftarPengajuanMemberActivity, R.font.poppins_regular)
                view.setTextColor(ContextCompat.getColor(this@DaftarPengajuanMemberActivity, R.color.on_surface))
                view.setPadding(dp(14), dp(12), dp(14), dp(12))
                return view
            }
        }
        spinnerPeriodePengajuan.adapter = adapter
    }

    private fun setupListeners() {
        btnFilterSemua.setOnClickListener {
            filterStatus = "Semua"
            updateTabStyle()
            terapkanFilter()
        }
        btnFilterPending.setOnClickListener {
            filterStatus = "Pending"
            updateTabStyle()
            terapkanFilter()
        }
        btnFilterDisetujui.setOnClickListener {
            filterStatus = "Disetujui"
            updateTabStyle()
            terapkanFilter()
        }
        btnFilterDitolak.setOnClickListener {
            filterStatus = "Ditolak"
            updateTabStyle()
            terapkanFilter()
        }

        etCariPengajuan.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                terapkanFilter()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        spinnerPeriodePengajuan.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                terapkanFilter()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        btnKembaliDashboard.setOnClickListener { finish() }
    }

    private fun updateTabStyle() {
        val tabs = listOf(
            btnFilterSemua to "Semua",
            btnFilterPending to "Pending",
            btnFilterDisetujui to "Disetujui",
            btnFilterDitolak to "Ditolak"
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

    private fun normalizeStatus(raw: String): String {
        val s = raw.trim().lowercase(Locale.ROOT)
        return when {
            s.contains("setuju") || s == "approved" || s == "aktif" || s == "member" -> "Disetujui"
            s.contains("tolak") || s == "rejected" -> "Ditolak"
            else -> "Pending"
        }
    }

    private fun mapUserDoc(doc: DocumentSnapshot): PengajuanMember? {
        val membershipStatus = doc.getString("membershipStatus").orEmpty()
        val memberStatus = doc.getString("memberStatus").orEmpty()
        val statusField = doc.getString("status").orEmpty()
        val appRef = doc.getString("applicationRef").orEmpty()
        val identityPhotoPath = doc.getString("identityPhotoPath").orEmpty()

        val hasApplication = appRef.isNotBlank()
                || identityPhotoPath.isNotBlank()
                || membershipStatus.equals("PENDING", true)
                || membershipStatus.equals("APPROVED", true)
                || membershipStatus.equals("REJECTED", true)
                || memberStatus.equals("pending", true)
                || memberStatus.equals("approved", true)
                || memberStatus.equals("rejected", true)

        if (!hasApplication) return null

        val rawStatus = when {
            membershipStatus.isNotBlank() -> membershipStatus
            memberStatus.isNotBlank() -> memberStatus
            else -> statusField
        }
        val statusLabel = normalizeStatus(rawStatus)

        val ts = (doc.getTimestamp("membershipRequestedAt")
            ?: doc.getTimestamp("updatedAt")
            ?: doc.getTimestamp("createdAt"))?.toDate()
        val tglStr = if (ts != null) dateFormat.format(ts) else (doc.getString("submittedDate") ?: "-")
        val rawMillis = ts?.time ?: 0L

        return PengajuanMember(
            id = doc.id,
            userId = doc.id,
            nama = doc.getString("fullName") ?: doc.getString("name") ?: "Calon Member",
            email = doc.getString("email") ?: "-",
            tanggal = tglStr,
            rawTimestamp = rawMillis,
            status = statusLabel,
            source = "users"
        )
    }

    private fun mapRequestDoc(doc: DocumentSnapshot): PengajuanMember {
        val rawStatus = doc.getString("status") ?: "pending"
        val statusLabel = normalizeStatus(rawStatus)
        val ts = doc.getTimestamp("createdAt")?.toDate()
        val tglStr = if (ts != null) dateFormat.format(ts) else (doc.getString("submittedDate") ?: "-")
        val rawMillis = ts?.time ?: 0L
        val uid = doc.getString("userId") ?: doc.id

        return PengajuanMember(
            id = doc.id,
            userId = uid,
            nama = doc.getString("fullName") ?: doc.getString("name") ?: "Calon Member",
            email = doc.getString("email") ?: "-",
            tanggal = tglStr,
            rawTimestamp = rawMillis,
            status = statusLabel,
            source = "member_requests"
        )
    }

    private fun muatDataRealtime() {
        usersListener?.remove()
        requestsListener?.remove()

        usersListener = db.collection("users")
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                itemsFromUsers = snap.documents.mapNotNull { mapUserDoc(it) }
                gabungDanRender()
            }

        requestsListener = db.collection("member_requests")
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                itemsFromRequests = snap.documents.map { mapRequestDoc(it) }
                gabungDanRender()
            }
    }

    private fun gabungDanRender() {
        val byUser = linkedMapOf<String, PengajuanMember>()
        itemsFromRequests.forEach { item ->
            val key = item.userId.ifBlank { item.id }
            byUser[key] = item
        }
        itemsFromUsers.forEach { item ->
            val key = item.userId.ifBlank { item.id }
            byUser[key] = item
        }

        val merged = byUser.values.sortedByDescending { it.rawTimestamp }
        val countPending = merged.count { it.status == "Pending" }
        tvBannerPendingCount.text = "$countPending Pengajuan"

        semuaPengajuanCache = merged
        terapkanFilter()
    }

    private var semuaPengajuanCache: List<PengajuanMember> = emptyList()

    private fun terapkanFilter() {
        val keyword = etCariPengajuan.text.toString().trim().lowercase(Locale.ROOT)
        val periode = spinnerPeriodePengajuan.selectedItem?.toString() ?: "Semua Periode"
        val now = System.currentTimeMillis()

        val hasil = semuaPengajuanCache.filter { item ->
            val cocokStatus = filterStatus == "Semua" || item.status.equals(filterStatus, ignoreCase = true)
            val cocokKeyword = keyword.isEmpty() ||
                    item.nama.lowercase(Locale.ROOT).contains(keyword) ||
                    item.email.lowercase(Locale.ROOT).contains(keyword) ||
                    item.id.lowercase(Locale.ROOT).contains(keyword)
            val cocokPeriode = when (periode) {
                "7 Hari Terakhir" -> item.rawTimestamp == 0L || (now - item.rawTimestamp) <= 7L * 24 * 60 * 60 * 1000
                "30 Hari Terakhir" -> item.rawTimestamp == 0L || (now - item.rawTimestamp) <= 30L * 24 * 60 * 60 * 1000
                else -> true
            }
            cocokStatus && cocokKeyword && cocokPeriode
        }

        tvJumlahPengajuan.text = "Menampilkan ${hasil.size} pengajuan"
        renderDaftar(hasil)
    }

    private fun renderDaftar(list: List<PengajuanMember>) {
        containerDaftarPengajuan.removeAllViews()

        if (list.isEmpty()) {
            tvEmptyPengajuan.visibility = View.VISIBLE
            return
        }
        tvEmptyPengajuan.visibility = View.GONE

        list.forEach { item ->
            val card = MaterialCardView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
                radius = dp(16).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = ContextCompat.getColor(this@DaftarPengajuanMemberActivity, R.color.border_soft)
                setCardBackgroundColor(ContextCompat.getColor(this@DaftarPengajuanMemberActivity, R.color.surface_container_lowest))
            }

            val inner = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }

            val tvNama = TextView(this).apply {
                text = item.nama
                textSize = 14.5f
                setTextColor(ContextCompat.getColor(this@DaftarPengajuanMemberActivity, R.color.primary))
                typeface = ResourcesCompat.getFont(this@DaftarPengajuanMemberActivity, R.font.poppins_bold)
            }

            val tvInfo = TextView(this).apply {
                text = "${item.email}\nDiajukan: ${item.tanggal} • ID: ${item.id.take(8).uppercase(Locale.ROOT)}"
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(this@DaftarPengajuanMemberActivity, R.color.on_surface_variant))
                typeface = ResourcesCompat.getFont(this@DaftarPengajuanMemberActivity, R.font.poppins_regular)
                setPadding(0, dp(4), 0, dp(6))
            }

            val statusColor = when (item.status) {
                "Disetujui" -> R.color.success_text
                "Ditolak" -> R.color.error
                else -> R.color.warning_text_dark
            }
            val tvStatus = TextView(this).apply {
                text = "Status: ${item.status}"
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(this@DaftarPengajuanMemberActivity, statusColor))
                typeface = ResourcesCompat.getFont(this@DaftarPengajuanMemberActivity, R.font.poppins_bold)
            }

            val btnDetail = MaterialButton(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(42)
                ).apply { topMargin = dp(10) }
                text = "Periksa & Verifikasi"
                isAllCaps = false
                textSize = 12f
                typeface = ResourcesCompat.getFont(this@DaftarPengajuanMemberActivity, R.font.poppins_bold)
                cornerRadius = dp(10)
                elevation = 0f
                insetTop = 0
                insetBottom = 0
                setTextColor(ContextCompat.getColor(this@DaftarPengajuanMemberActivity, R.color.white))
                backgroundTintList = ContextCompat.getColorStateList(this@DaftarPengajuanMemberActivity, R.color.primary_container)
                setOnClickListener {
                    val intent = Intent(this@DaftarPengajuanMemberActivity, DetailVerifikasiMemberActivity::class.java)
                    intent.putExtra("REQUEST_ID", item.id)
                    intent.putExtra("USER_ID", item.userId)
                    startActivity(intent)
                }
            }

            inner.addView(tvNama)
            inner.addView(tvInfo)
            inner.addView(tvStatus)
            inner.addView(btnDetail)
            card.addView(inner)
            containerDaftarPengajuan.addView(card)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        usersListener?.remove()
        requestsListener?.remove()
    }
}