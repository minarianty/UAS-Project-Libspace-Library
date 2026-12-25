package com.example.libspacelibrary.user

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.example.libspacelibrary.R
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.UserSession
import com.example.libspacelibrary.auth.FirebaseAuthRepository
import com.example.libspacelibrary.auth.LoginActivity
import com.example.libspacelibrary.borrowing.BorrowingActivity
import com.example.libspacelibrary.catalog.CatalogActivity
import com.example.libspacelibrary.membership.MembershipActivity
import com.example.libspacelibrary.notification.NotificationsActivity
import com.google.android.material.card.MaterialCardView
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.util.Locale

class UserDashboardActivity : AppCompatActivity() {

    private lateinit var tvGreeting: TextView
    private lateinit var cardMemberStatus: MaterialCardView
    private lateinit var layoutHeroCardBg: View
    private lateinit var tvStatus: TextView
    private lateinit var dotHeroStatus: View
    private lateinit var tvHeroStatusRight: TextView
    private lateinit var tvStatusDescription: TextView
    private lateinit var tvMemberCode: TextView
    private lateinit var btnMembership: Button
    private lateinit var tvEbookCount: TextView
    private lateinit var tvPhysicalCount: TextView
    private lateinit var tvDueCount: TextView
    private lateinit var btnOpenNotifications: Button

    private val firestore by lazy { FirebaseFirestore.getInstance() }
    private var profileListener: ListenerRegistration? = null
    private var borrowingListener: ListenerRegistration? = null
    private var notificationListener: ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!UserSession.isLoggedIn(this)) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_user_dashboard)

        tvGreeting = findViewById(R.id.tvGreeting)
        cardMemberStatus = findViewById(R.id.cardMemberStatus)
        layoutHeroCardBg = findViewById(R.id.layoutHeroCardBg)
        tvStatus = findViewById(R.id.tvAccountStatus)
        dotHeroStatus = findViewById(R.id.dotHeroStatus)
        tvHeroStatusRight = findViewById(R.id.tvHeroStatusRight)
        tvStatusDescription = findViewById(R.id.tvStatusDescription)
        tvMemberCode = findViewById(R.id.tvMemberCode)
        btnMembership = findViewById(R.id.btnMembership)
        tvEbookCount = findViewById(R.id.tvDashboardEbookCount)
        tvPhysicalCount = findViewById(R.id.tvDashboardPhysicalCount)
        tvDueCount = findViewById(R.id.tvDashboardDueCount)
        btnOpenNotifications = findViewById(R.id.btnOpenNotifications)

        findViewById<Button>(R.id.btnBrowseCatalog).setOnClickListener {
            startActivity(Intent(this, CatalogActivity::class.java))
        }
        findViewById<Button>(R.id.btnOpenBorrowing).setOnClickListener {
            startActivity(Intent(this, BorrowingActivity::class.java))
        }
        btnOpenNotifications.setOnClickListener {
            startActivity(Intent(this, NotificationsActivity::class.java))
        }
        btnMembership.setOnClickListener {
            startActivity(Intent(this, MembershipActivity::class.java))
        }

        UserNavigation.bindHeader(this)
        UserNavigation.bindBottom(this, "home")

        renderHeaderAndStatus(
            name = UserSession.name(this),
            status = UserSession.membershipStatus(this),
            memberCode = "",
            verificationNote = ""
        )
        startRealtimeListeners()
    }

    override fun onDestroy() {
        profileListener?.remove()
        borrowingListener?.remove()
        notificationListener?.remove()
        super.onDestroy()
    }

    private fun startRealtimeListeners() {
        val uid = FirebaseAuthRepository.currentUser()?.uid ?: return

        // 1. Real-time profil & status member (sinkron dengan MembershipActivity & Petugas)
        profileListener?.remove()
        profileListener = firestore.collection("users")
            .document(uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null || !snapshot.exists() || isFinishing || isDestroyed) {
                    return@addSnapshotListener
                }

                val name = snapshot.getString("fullName")?.takeIf { it.isNotBlank() }
                    ?: snapshot.getString("name")?.takeIf { it.isNotBlank() }
                    ?: UserSession.name(this)

                val rawStatus = (snapshot.getString("membershipStatus")?.takeIf { it.isNotBlank() }
                    ?: snapshot.getString("memberStatus")?.takeIf { it.isNotBlank() }
                    ?: snapshot.getString("status")?.takeIf { it.isNotBlank() }
                    ?: "NONE").trim().uppercase(Locale.ROOT)
                val isMember = snapshot.getBoolean("isMember") == true
                val verificationNote = snapshot.getString("verificationNote").orEmpty().trim()

                val normalized = when {
                    rawStatus == "ACTIVE" ||
                            rawStatus == "AKTIF" ||
                            rawStatus == "APPROVED" ||
                            rawStatus == "DISETUJUI" ||
                            rawStatus == "MEMBER" -> "ACTIVE"
                    rawStatus == "PENDING" ||
                            rawStatus == "MENUNGGU" ||
                            rawStatus == "MENUNGGU VERIFIKASI" -> "PENDING"
                    rawStatus == "REJECTED" ||
                            rawStatus == "DITOLAK" -> "REJECTED"
                    rawStatus == "EXPIRED" ||
                            rawStatus == "NONAKTIF" -> "EXPIRED"
                    isMember -> "ACTIVE"
                    else -> "NONE"
                }

                val memberCode = snapshot.getString("memberId")?.takeIf { it.isNotBlank() }
                    ?: snapshot.getString("memberCode")?.takeIf { it.isNotBlank() }
                    ?: snapshot.getString("applicationRef")?.takeIf { it.isNotBlank() }
                    ?: snapshot.getString("registrationNumber")?.takeIf { it.isNotBlank() }
                    ?: ""

                val sessionStatus = if (normalized == "REJECTED") "NONE" else normalized
                UserSession.setMembershipStatus(this, sessionStatus)
                renderHeaderAndStatus(name, normalized, memberCode, verificationNote)
            }

        // 2. Real-time statistik peminjaman
        borrowingListener?.remove()
        borrowingListener = firestore.collection("borrowings")
            .whereEqualTo("userId", uid)
            .addSnapshotListener { snapshots, error ->
                if (error != null || snapshots == null || isFinishing || isDestroyed) return@addSnapshotListener
                var ebookCount = 0
                var physicalCount = 0
                var dueCount = 0
                val now = System.currentTimeMillis()
                val threeDaysMs = 3L * 24 * 60 * 60 * 1000

                for (doc in snapshots.documents) {
                    val status = doc.getString("status")?.uppercase(Locale.ROOT).orEmpty()
                    val format = (doc.getString("format") ?: doc.getString("type")).orEmpty().uppercase(Locale.ROOT)
                    val isEbook = format.contains("EBOOK") || format.contains("E-BOOK") || format.contains("DIGITAL")
                    val isActive = status in setOf("ACTIVE", "BORROWED", "APPROVED", "PENDING", "EXTENSION_PENDING", "RETURN_REQUESTED", "DIPINJAM")

                    if (isActive) {
                        if (isEbook) {
                            if (status in setOf("ACTIVE", "BORROWED", "APPROVED")) ebookCount++
                        } else {
                            physicalCount++
                        }
                        val dueAt = doc.getLong("dueAt") ?: doc.getTimestamp("dueAt")?.toDate()?.time ?: 0L
                        if (dueAt > 0L && dueAt - now <= threeDaysMs) {
                            dueCount++
                        }
                    }
                }

                tvEbookCount.text = "$ebookCount / 3"
                tvPhysicalCount.text = "$physicalCount / 3"
                tvDueCount.text = dueCount.toString()
            }

        // 3. Real-time notifikasi belum dibaca
        notificationListener?.remove()
        notificationListener = firestore.collection("notifications")
            .whereEqualTo("userId", uid)
            .whereEqualTo("read", false)
            .addSnapshotListener { snapshots, error ->
                if (error != null || snapshots == null || isFinishing || isDestroyed) return@addSnapshotListener
                val unread = snapshots.size()
                btnOpenNotifications.text = "Lihat Notifikasi ($unread belum dibaca)"
            }
    }

    private fun renderHeaderAndStatus(
        name: String,
        status: String,
        memberCode: String,
        verificationNote: String
    ) {
        tvGreeting.text = "Halo, $name!"
        val primaryColor = ContextCompat.getColor(this, R.color.primary)
        val primaryFixedColor = ContextCompat.getColor(this, R.color.primary_fixed)
        val limeTextColor = ContextCompat.getColor(this, R.color.on_tertiary_fixed_variant)

        when (status.uppercase(Locale.ROOT)) {
            "ACTIVE" -> {
                cardMemberStatus.setCardBackgroundColor(primaryColor)
                layoutHeroCardBg.setBackgroundResource(R.drawable.bg_profile_card)
                tvStatus.text = "MEMBER AKTIF"
                tvStatus.setBackgroundResource(R.drawable.bg_pill_lime)
                tvStatus.setTextColor(limeTextColor)
                dotHeroStatus.setBackgroundResource(R.drawable.bg_dot_lime)
                ViewCompat.setBackgroundTintList(dotHeroStatus, null)
                tvHeroStatusRight.text = "Status Aktif"
                tvMemberCode.text = memberCode.ifBlank {
                    "LIB-${UserSession.email(this).hashCode().toString().replace("-", "").takeLast(6)}"
                }
                tvStatusDescription.setTextColor(primaryFixedColor)
                tvStatusDescription.text = "Keanggotaan aktif. Anda dapat meminjam buku fisik dan E-book sesuai kuota."
                btnMembership.text = "Lihat Kartu Member"
                btnMembership.setTextColor(primaryColor)
            }
            "PENDING" -> {
                cardMemberStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.primary_container))
                layoutHeroCardBg.setBackgroundColor(Color.TRANSPARENT)
                tvStatus.text = "MENUNGGU VERIFIKASI"
                tvStatus.setBackgroundResource(R.drawable.bg_pill_neutral)
                tvStatus.setTextColor(primaryColor)
                dotHeroStatus.setBackgroundResource(R.drawable.bg_dot_lime)
                ViewCompat.setBackgroundTintList(dotHeroStatus, ColorStateList.valueOf(Color.parseColor("#FDE68A")))
                tvHeroStatusRight.text = "Dalam Proses"
                tvMemberCode.text = memberCode.ifBlank { "Pengajuan Diproses" }
                tvStatusDescription.setTextColor(primaryFixedColor)
                tvStatusDescription.text = "Berkas keanggotaan sedang diperiksa oleh Petugas (maks. 1×24 jam kerja)."
                btnMembership.text = "Cek Status Pengajuan"
                btnMembership.setTextColor(primaryColor)
            }
            "REJECTED" -> {
                val dangerColor = Color.parseColor("#991B1B")
                cardMemberStatus.setCardBackgroundColor(dangerColor)
                layoutHeroCardBg.setBackgroundColor(Color.TRANSPARENT)
                tvStatus.text = "PENGAJUAN DITOLAK"
                tvStatus.setBackgroundResource(R.drawable.bg_pill_neutral)
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.error))
                dotHeroStatus.setBackgroundResource(R.drawable.bg_dot_lime)
                ViewCompat.setBackgroundTintList(dotHeroStatus, ColorStateList.valueOf(Color.parseColor("#FCA5A5")))
                tvHeroStatusRight.text = "Perlu Revisi"
                tvMemberCode.text = "Perlu Pengajuan Ulang"
                tvStatusDescription.setTextColor(Color.parseColor("#FEE2E2"))
                tvStatusDescription.text = if (verificationNote.isNotBlank()) {
                    "Alasan: $verificationNote"
                } else {
                    "Silakan periksa kembali data dan foto identitas Anda sebelum mengajukan ulang."
                }
                btnMembership.text = "Ajukan Ulang Member"
                btnMembership.setTextColor(dangerColor)
            }
            "EXPIRED" -> {
                val dangerColor = Color.parseColor("#991B1B")
                cardMemberStatus.setCardBackgroundColor(dangerColor)
                layoutHeroCardBg.setBackgroundColor(Color.TRANSPARENT)
                tvStatus.text = "MEMBER EXPIRED"
                tvStatus.setBackgroundResource(R.drawable.bg_pill_neutral)
                tvStatus.setTextColor(dangerColor)
                dotHeroStatus.setBackgroundResource(R.drawable.bg_dot_lime)
                ViewCompat.setBackgroundTintList(dotHeroStatus, ColorStateList.valueOf(Color.parseColor("#FCA5A5")))
                tvHeroStatusRight.text = "Kedaluwarsa"
                tvMemberCode.text = "Status: Kedaluwarsa"
                tvStatusDescription.setTextColor(Color.parseColor("#FEE2E2"))
                tvStatusDescription.text = "Masa keanggotaan berakhir. Perpanjang gratis untuk meminjam buku fisik kembali."
                btnMembership.text = "Perpanjang Keanggotaan"
                btnMembership.setTextColor(dangerColor)
            }
            else -> {
                cardMemberStatus.setCardBackgroundColor(primaryColor)
                layoutHeroCardBg.setBackgroundResource(R.drawable.bg_profile_card)
                tvStatus.text = "NON-MEMBER"
                tvStatus.setBackgroundResource(R.drawable.bg_pill_neutral)
                tvStatus.setTextColor(primaryColor)
                dotHeroStatus.setBackgroundResource(R.drawable.bg_dot_lime)
                ViewCompat.setBackgroundTintList(dotHeroStatus, ColorStateList.valueOf(primaryFixedColor))
                tvHeroStatusRight.text = "Akun Standar"
                tvMemberCode.text = "Akun Terdaftar"
                tvStatusDescription.setTextColor(primaryFixedColor)
                tvStatusDescription.text = "Anda tetap dapat meminjam E-book dan mengajukan baca di tempat."
                btnMembership.text = "Daftar Menjadi Member"
                btnMembership.setTextColor(primaryColor)
            }
        }
    }
}