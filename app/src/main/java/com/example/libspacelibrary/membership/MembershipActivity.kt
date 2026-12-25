package com.example.libspacelibrary.membership

import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import com.example.libspacelibrary.R
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.UserSession
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.util.Locale

class MembershipActivity : AppCompatActivity() {

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }
    private var userListener: ListenerRegistration? = null

    private lateinit var cardHero: MaterialCardView
    private lateinit var layoutHeroBg: View
    private lateinit var dotStatus: View
    private lateinit var tvStatusRight: TextView
    private lateinit var tvName: TextView
    private lateinit var tvEmail: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvDescription: TextView
    private lateinit var tvValidity: TextView
    private lateinit var btnAction: Button
    private lateinit var btnApplication: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_membership)

        cardHero = findViewById(R.id.cardMembershipHero)
        layoutHeroBg = findViewById(R.id.layoutMembershipHeroBg)
        dotStatus = findViewById(R.id.dotMembershipStatus)
        tvStatusRight = findViewById(R.id.tvMembershipStatusRight)
        tvName = findViewById(R.id.tvMemberName)
        tvEmail = findViewById(R.id.tvMemberEmail)
        tvStatus = findViewById(R.id.tvMembershipStatus)
        tvDescription = findViewById(R.id.tvMembershipDescription)
        tvValidity = findViewById(R.id.tvMembershipValidity)
        btnAction = findViewById(R.id.btnMembershipAction)
        btnApplication = findViewById(R.id.btnApplicationStatus)

        // Tampilkan data lokal dulu sementara Firestore memuat
        tvName.text = UserSession.name(this)
        tvEmail.text = UserSession.email(this)
        renderStatus(UserSession.membershipStatus(this))

        findViewById<Button>(R.id.btnMembershipBack).setOnClickListener { finish() }
        UserNavigation.bindHeader(this)
        UserNavigation.bindBottom(this, "profile")

        pantauStatusKeanggotaanRealtime()
    }

    private fun pantauStatusKeanggotaanRealtime() {
        val uid = auth.currentUser?.uid ?: return
        userListener?.remove()
        userListener = db.collection("users").document(uid)
            .addSnapshotListener { doc, _ ->
                if (isFinishing || isDestroyed || doc == null || !doc.exists()) return@addSnapshotListener

                val name = doc.getString("fullName") ?: doc.getString("name") ?: UserSession.name(this)
                val email = doc.getString("email") ?: UserSession.email(this)
                tvName.text = name
                tvEmail.text = email

                val rawStatus = (doc.getString("membershipStatus")?.takeIf { it.isNotBlank() }
                    ?: doc.getString("memberStatus")?.takeIf { it.isNotBlank() }
                    ?: doc.getString("status")?.takeIf { it.isNotBlank() }
                    ?: "NONE").trim().uppercase(Locale.ROOT)
                val isMember = doc.getBoolean("isMember") == true
                val verificationNote = doc.getString("verificationNote").orEmpty().trim()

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

                // Simpan status standar ke UserSession agar kompatibel dengan layar lain
                val sessionStatus = if (normalized == "REJECTED") "NONE" else normalized
                UserSession.setMembershipStatus(this, sessionStatus)
                renderStatus(normalized, verificationNote)
            }
    }

    private fun renderStatus(status: String, verificationNote: String = "") {
        val primaryColor = ContextCompat.getColor(this, R.color.primary)
        val primaryFixedColor = ContextCompat.getColor(this, R.color.primary_fixed)
        val limeTextColor = ContextCompat.getColor(this, R.color.on_tertiary_fixed_variant)

        when (status.uppercase(Locale.ROOT)) {
            "ACTIVE" -> {
                cardHero.setCardBackgroundColor(primaryColor)
                layoutHeroBg.setBackgroundResource(R.drawable.bg_profile_card)
                tvStatus.text = "MEMBER AKTIF"
                tvStatus.setBackgroundResource(R.drawable.bg_pill_lime)
                tvStatus.setTextColor(limeTextColor)
                dotStatus.setBackgroundResource(R.drawable.bg_dot_lime)
                ViewCompat.setBackgroundTintList(dotStatus, null)
                tvStatusRight.text = "Status Aktif"
                tvEmail.setTextColor(primaryFixedColor)
                tvValidity.setTextColor(primaryFixedColor)
                tvDescription.text = "Keanggotaan aktif. Anda dapat meminjam maksimal 3 buku fisik (7 hari) dan 3 E-book (14 hari) sesuai ketentuan."
                tvValidity.text = "Masa berlaku: 1 tahun sejak disetujui petugas"
                btnAction.text = "Perpanjang Keanggotaan"
                btnAction.setOnClickListener { openApplication() }
                btnApplication.text = "Informasi Masa Berlaku"
                btnApplication.setOnClickListener {
                    tampilkanDialogLibSpace(
                        title = "Masa Berlaku Member",
                        body = "Masa keanggotaan Member berlaku selama 1 tahun sejak disetujui Petugas.\n\nPerpanjangan dapat diajukan sebelum atau setelah masa berlaku berakhir."
                    )
                }
            }
            "PENDING" -> {
                cardHero.setCardBackgroundColor(ContextCompat.getColor(this, R.color.primary_container))
                layoutHeroBg.setBackgroundColor(Color.TRANSPARENT)
                tvStatus.text = "MENUNGGU VERIFIKASI"
                tvStatus.setBackgroundResource(R.drawable.bg_pill_neutral)
                tvStatus.setTextColor(primaryColor)
                dotStatus.setBackgroundResource(R.drawable.bg_dot_lime)
                ViewCompat.setBackgroundTintList(dotStatus, ColorStateList.valueOf(Color.parseColor("#FDE68A")))
                tvStatusRight.text = "Dalam Proses"
                tvEmail.setTextColor(primaryFixedColor)
                tvValidity.setTextColor(primaryFixedColor)
                tvDescription.text = "Pengajuan keanggotaan sedang diperiksa oleh Petugas/Admin."
                tvValidity.text = "Estimasi pemeriksaan maksimal 1 × 24 jam kerja"
                btnAction.text = "Lihat Status Pengajuan"
                btnAction.setOnClickListener {
                    startActivity(Intent(this, MembershipSubmittedActivity::class.java))
                }
                btnApplication.text = "Hubungi Petugas"
                btnApplication.setOnClickListener {
                    tampilkanDialogLibSpace(
                        title = "Verifikasi Keanggotaan",
                        body = "Pengajuan Anda sedang menunggu pemeriksaan Petugas.\n\nStatus di halaman ini akan berubah otomatis menjadi Member Aktif begitu disetujui."
                    )
                }
            }
            "REJECTED" -> {
                val dangerColor = Color.parseColor("#991B1B")
                val softDangerText = Color.parseColor("#FEE2E2")
                cardHero.setCardBackgroundColor(dangerColor)
                layoutHeroBg.setBackgroundColor(Color.TRANSPARENT)
                tvStatus.text = "PENGAJUAN DITOLAK"
                tvStatus.setBackgroundResource(R.drawable.bg_pill_neutral)
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.error))
                dotStatus.setBackgroundResource(R.drawable.bg_dot_lime)
                ViewCompat.setBackgroundTintList(dotStatus, ColorStateList.valueOf(Color.parseColor("#FCA5A5")))
                tvStatusRight.text = "Perlu Revisi"
                tvEmail.setTextColor(softDangerText)
                tvValidity.setTextColor(softDangerText)
                val alasan = if (verificationNote.isNotBlank()) {
                    "Pengajuan keanggotaan ditolak.\nAlasan: $verificationNote"
                } else {
                    "Pengajuan keanggotaan Anda belum disetujui. Silakan periksa kembali data dan dokumen identitas."
                }
                tvDescription.text = alasan
                tvValidity.text = "Silakan perbaiki data dan ajukan ulang"
                btnAction.text = "Ajukan Ulang Menjadi Anggota"
                btnAction.setOnClickListener { openApplication() }
                btnApplication.text = "Lihat Catatan Petugas"
                btnApplication.setOnClickListener {
                    tampilkanDialogLibSpace(
                        title = "Catatan Penolakan",
                        body = if (verificationNote.isNotBlank()) {
                            verificationNote
                        } else {
                            "Belum ada catatan tambahan dari Petugas. Pastikan data pendaftaran dan foto identitas terlihat jelas sebelum mengajukan ulang."
                        }
                    )
                }
            }
            "EXPIRED" -> {
                val dangerColor = Color.parseColor("#991B1B")
                val softDangerText = Color.parseColor("#FEE2E2")
                cardHero.setCardBackgroundColor(dangerColor)
                layoutHeroBg.setBackgroundColor(Color.TRANSPARENT)
                tvStatus.text = "MEMBER EXPIRED"
                tvStatus.setBackgroundResource(R.drawable.bg_pill_neutral)
                tvStatus.setTextColor(dangerColor)
                dotStatus.setBackgroundResource(R.drawable.bg_dot_lime)
                ViewCompat.setBackgroundTintList(dotStatus, ColorStateList.valueOf(Color.parseColor("#FCA5A5")))
                tvStatusRight.text = "Kedaluwarsa"
                tvEmail.setTextColor(softDangerText)
                tvValidity.setTextColor(softDangerText)
                tvDescription.text = "Masa keanggotaan telah berakhir. Ajukan perpanjangan untuk mengaktifkan kembali fasilitas Member."
                tvValidity.text = "Masa berlaku telah berakhir"
                btnAction.text = "Perpanjang Keanggotaan Sekarang"
                btnAction.setOnClickListener { openApplication() }
                btnApplication.text = "Riwayat Keanggotaan Sebelumnya"
                btnApplication.setOnClickListener {
                    tampilkanDialogLibSpace(
                        title = "Perpanjangan Keanggotaan",
                        body = "Ajukan perpanjangan melalui tombol di atas.\n\nPersetujuan dan tanggal aktif kembali ditetapkan oleh Petugas."
                    )
                }
            }
            else -> {
                cardHero.setCardBackgroundColor(primaryColor)
                layoutHeroBg.setBackgroundResource(R.drawable.bg_profile_card)
                tvStatus.text = "NON-MEMBER"
                tvStatus.setBackgroundResource(R.drawable.bg_pill_neutral)
                tvStatus.setTextColor(primaryColor)
                dotStatus.setBackgroundResource(R.drawable.bg_dot_lime)
                ViewCompat.setBackgroundTintList(dotStatus, ColorStateList.valueOf(primaryFixedColor))
                tvStatusRight.text = "Akun Standar"
                tvEmail.setTextColor(primaryFixedColor)
                tvValidity.setTextColor(primaryFixedColor)
                tvDescription.text = "Akun terdaftar sebagai Non-Member. Anda tetap dapat meminjam E-book dan membaca buku fisik di tempat."
                tvValidity.text = "Pendaftaran Member gratis"
                btnAction.text = "Daftar Menjadi Anggota Sekarang"
                btnAction.setOnClickListener { openApplication() }
                btnApplication.text = "Syarat & Ketentuan"
                btnApplication.setOnClickListener {
                    tampilkanDialogLibSpace(
                        title = "Syarat & Ketentuan Member",
                        body = "• Pendaftaran Member gratis dan berlaku 1 tahun sejak disetujui Petugas.\n" +
                                "• Wajib melengkapi identitas valid (KTM / KTP / Kartu Pelajar).\n" +
                                "• Member Aktif dapat meminjam maksimal 3 buku fisik selama 7 hari (perpanjangan 1x 7 hari).\n" +
                                "• Semua akun terdaftar dapat meminjam maksimal 3 E-book selama 14 hari."
                    )
                }
            }
        }
    }

    private fun tampilkanDialogLibSpace(title: String, body: String) {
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
            textSize = 15.5f
            setTextColor(ContextCompat.getColor(context, R.color.on_surface))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
        }

        val tvBody = TextView(this).apply {
            text = body
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.muted))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_regular)
            setLineSpacing(dp(3).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }

        val btnOk = MaterialButton(this).apply {
            text = "Mengerti"
            isAllCaps = false
            textSize = 12.5f
            cornerRadius = dp(12)
            insetTop = 0
            insetBottom = 0
            setTextColor(ContextCompat.getColor(context, R.color.white))
            setBackgroundColor(ContextCompat.getColor(context, R.color.primary_container))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply { topMargin = dp(18) }
            setOnClickListener { dialog.dismiss() }
        }

        inner.addView(tvTitle)
        inner.addView(tvBody)
        inner.addView(btnOk)
        card.addView(inner)
        dialog.setContentView(card)

        val width = (resources.displayMetrics.widthPixels * 0.88f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun openApplication() {
        startActivity(Intent(this, MembershipApplicationActivity::class.java))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        userListener?.remove()
    }
}