package com.example.libspacelibrary.petugas

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.ImageViewCompat
import com.example.libspacelibrary.R
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.util.Locale

object PetugasUi {

    private fun applyPoppins(activity: Activity, view: TextView, active: Boolean) {
        val font = ResourcesCompat.getFont(
            activity,
            if (active) R.font.poppins_bold else R.font.poppins_regular
        )
        if (font != null) {
            view.typeface = font
        } else {
            view.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    fun setup(activity: AppCompatActivity, title: String, activeTab: String) {
        // HEADER BARU (ALA ADMIN)
        activity.findViewById<TextView>(R.id.tvHeaderTitle)?.text = title

        activity.findViewById<View>(R.id.btnHeaderNotification)?.setOnClickListener {
            showPetugasNotificationSheet(activity)
        }

        activity.findViewById<View>(R.id.ivHeaderAvatar)?.setOnClickListener {
            if (activity !is PetugasProfileActivity) {
                val intent = Intent(activity, PetugasProfileActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                activity.startActivity(intent)
            }
        }

        // MUAT FOTO PROFIL PETUGAS DARI FIRESTORE (URL SUPABASE)
        val ivPhoto = activity.findViewById<ImageView>(R.id.ivHeaderAvatar)
        if (ivPhoto != null) {
            loadHeaderProfilePhoto(activity, ivPhoto)
        }

        // BOTTOM NAV BARU (TANPA KOTAK BIRU LEBAR)
        data class Tab(
            val key: String,
            val itemId: Int,
            val iconId: Int,
            val labelId: Int,
            val target: Class<out Activity>
        )

        val tabs = listOf(
            Tab(
                "dashboard",
                R.id.navPetugasDashboard,
                R.id.ivNavPetugasDashboard,
                R.id.tvNavPetugasDashboard,
                PetugasDashboardActivity::class.java
            ),
            Tab(
                "member",
                R.id.navPetugasMember,
                R.id.ivNavPetugasMember,
                R.id.tvNavPetugasMember,
                DaftarPengajuanMemberActivity::class.java
            ),
            Tab(
                "transaksi",
                R.id.navPetugasTransaksi,
                R.id.ivNavPetugasTransaksi,
                R.id.tvNavPetugasTransaksi,
                TransaksiPeminjamanActivity::class.java
            ),
            Tab(
                "denda",
                R.id.navPetugasDenda,
                R.id.ivNavPetugasDenda,
                R.id.tvNavPetugasDenda,
                PengelolaanDendaActivity::class.java
            ),
            Tab(
                "laporan",
                R.id.navPetugasLaporan,
                R.id.ivNavPetugasLaporan,
                R.id.tvNavPetugasLaporan,
                LaporanEksporCsvActivity::class.java
            )
        )

        tabs.forEach { tab ->
            val itemView = activity.findViewById<View>(tab.itemId) ?: return@forEach
            val iconView = activity.findViewById<ImageView>(tab.iconId) ?: return@forEach
            val labelView = activity.findViewById<TextView>(tab.labelId) ?: return@forEach
            val active = tab.key == activeTab

            val color = ContextCompat.getColor(
                activity,
                if (active) R.color.primary_container else R.color.muted
            )
            ImageViewCompat.setImageTintList(iconView, ColorStateList.valueOf(color))
            labelView.setTextColor(color)
            applyPoppins(activity, labelView, active)

            itemView.setOnClickListener {
                if (activity.javaClass != tab.target) {
                    val intent = Intent(activity, tab.target).apply {
                        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    activity.startActivity(intent)
                }
            }
        }
    }

    private fun showPetugasNotificationSheet(activity: AppCompatActivity) {
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val dialog = BottomSheetDialog(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(24))
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(activity, R.color.surface_container_lowest))
                cornerRadii = floatArrayOf(
                    dp(24).toFloat(), dp(24).toFloat(),
                    dp(24).toFloat(), dp(24).toFloat(),
                    0f, 0f, 0f, 0f
                )
            }
        }

        // Handle bar
        val handle = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(16)
            }
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CBD5E1"))
                cornerRadius = dp(2).toFloat()
            }
        }
        root.addView(handle)

        // Header sheet
        val tvSheetTitle = TextView(activity).apply {
            text = "Notifikasi Petugas"
            textSize = 16f
            setTextColor(ContextCompat.getColor(activity, R.color.on_surface))
            applyPoppins(activity, this, true)
        }
        root.addView(tvSheetTitle)

        val tvSheetSub = TextView(activity).apply {
            text = "Memuat ringkasan terbaru dari Firestore..."
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.muted))
            applyPoppins(activity, this, false)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(14)
            }
        }
        root.addView(tvSheetSub)

        val listContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(listContainer)

        fun addNotifCard(title: String, desc: String, target: Class<out Activity>?) {
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable().apply {
                    setColor(ContextCompat.getColor(activity, R.color.surface))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), ContextCompat.getColor(activity, R.color.border_soft))
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(10)
                }
                if (target != null) {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        dialog.dismiss()
                        if (activity.javaClass != target) {
                            activity.startActivity(Intent(activity, target))
                        }
                    }
                }
            }

            val tvTitle = TextView(activity).apply {
                text = title
                textSize = 13f
                setTextColor(ContextCompat.getColor(activity, R.color.on_surface))
                applyPoppins(activity, this, true)
            }
            val tvDesc = TextView(activity).apply {
                text = desc
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(activity, R.color.muted))
                applyPoppins(activity, this, false)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(3)
                }
            }
            card.addView(tvTitle)
            card.addView(tvDesc)
            listContainer.addView(card)
        }

        val db = FirebaseFirestore.getInstance()
        db.collection("users")
            .whereEqualTo("role", "user")
            .get()
            .addOnSuccessListener { userSnap ->
                val pendingMemberCount = userSnap.documents.count { doc ->
                    val status = (doc.getString("memberStatus") ?: doc.getString("status") ?: "")
                        .trim().lowercase(Locale.ROOT)
                    status == "pending" || status == "menunggu" || status == "menunggu verifikasi"
                }

                db.collection("borrowings").get()
                    .addOnSuccessListener { borrowSnap ->
                        var pendingLoanCount = 0
                        var pendingExtCount = 0
                        borrowSnap.documents.forEach { doc ->
                            val status = (doc.getString("status") ?: "")
                                .trim().uppercase(Locale.ROOT)
                            if (status == "PENDING" || status == "MENUNGGU" || status == "MENUNGGU VERIFIKASI") {
                                pendingLoanCount++
                            }
                            val ext = (doc.getString("extensionStatus") ?: "")
                                .trim().lowercase(Locale.ROOT)
                            if (ext == "pending" || ext == "menunggu") {
                                pendingExtCount++
                            }
                        }

                        db.collection("fines").get()
                            .addOnSuccessListener { fineSnap ->
                                var unpaidCount = 0
                                var unpaidTotal = 0L
                                fineSnap.documents.forEach { doc ->
                                    val status = (doc.getString("status") ?: "").lowercase(Locale.ROOT)
                                    if (!status.contains("lunas") && status != "paid") {
                                        unpaidCount++
                                        unpaidTotal += doc.getLong("amount") ?: 0L
                                    }
                                }

                                if (activity.isFinishing || activity.isDestroyed) return@addOnSuccessListener

                                listContainer.removeAllViews()
                                val totalInfo =
                                    (if (pendingLoanCount > 0) 1 else 0) +
                                            (if (pendingExtCount > 0) 1 else 0) +
                                            (if (pendingMemberCount > 0) 1 else 0) +
                                            (if (unpaidCount > 0) 1 else 0)

                                tvSheetSub.text = if (totalInfo > 0) {
                                    "Ada tugas operasional yang perlu ditinjau"
                                } else {
                                    "Semua antrean aman, tidak ada notifikasi baru"
                                }

                                if (pendingLoanCount > 0) {
                                    addNotifCard(
                                        "Pengajuan Peminjaman Baru ($pendingLoanCount)",
                                        "Ketuk untuk memverifikasi di menu Transaksi.",
                                        TransaksiPeminjamanActivity::class.java
                                    )
                                }

                                if (pendingExtCount > 0) {
                                    addNotifCard(
                                        "Permohonan Perpanjangan ($pendingExtCount)",
                                        "Ketuk untuk memproses di menu Pengembalian & Perpanjangan.",
                                        PengembalianPerpanjanganActivity::class.java
                                    )
                                }

                                if (pendingMemberCount > 0) {
                                    addNotifCard(
                                        "Pengajuan Member Baru ($pendingMemberCount)",
                                        "Ketuk untuk membuka daftar verifikasi member.",
                                        DaftarPengajuanMemberActivity::class.java
                                    )
                                }

                                if (unpaidCount > 0) {
                                    val rupiah = NumberFormat.getCurrencyInstance(Locale("in", "ID"))
                                        .format(unpaidTotal).replace(",00", "")
                                    addNotifCard(
                                        "Denda Belum Lunas ($unpaidCount tagihan)",
                                        "Total tagihan berjalan: $rupiah. Ketuk untuk kelola.",
                                        PengelolaanDendaActivity::class.java
                                    )
                                }

                                if (totalInfo == 0) {
                                    addNotifCard(
                                        "Tidak ada notifikasi baru",
                                        "Saat ada pengajuan peminjaman, member, perpanjangan, atau denda baru, akan muncul di sini.",
                                        null
                                    )
                                }
                            }
                            .addOnFailureListener {
                                if (!activity.isFinishing && !activity.isDestroyed) {
                                    tvSheetSub.text = "Gagal memuat data notifikasi."
                                }
                            }
                    }
                    .addOnFailureListener {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            tvSheetSub.text = "Gagal memuat data notifikasi."
                        }
                    }
            }
            .addOnFailureListener {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    tvSheetSub.text = "Gagal memuat data notifikasi."
                }
            }

        dialog.setContentView(root)
        dialog.show()
    }

    private fun loadHeaderProfilePhoto(activity: AppCompatActivity, imageView: ImageView) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseFirestore.getInstance()
            .collection("users")
            .document(uid)
            .get()
            .addOnSuccessListener { doc ->
                val photoUrl = doc.getString("photoUrl")
                    ?: doc.getString("profilePhotoUrl")
                    ?: ""
                if (photoUrl.isBlank()) return@addOnSuccessListener

                Thread {
                    try {
                        val connection = URL(photoUrl).openConnection() as HttpURLConnection
                        connection.doInput = true
                        connection.connectTimeout = 5000
                        connection.readTimeout = 5000
                        connection.connect()
                        val bitmap = BitmapFactory.decodeStream(connection.inputStream)
                        connection.disconnect()
                        if (bitmap != null && !activity.isFinishing && !activity.isDestroyed) {
                            activity.runOnUiThread {
                                imageView.setImageBitmap(bitmap)
                                imageView.imageTintList = null
                            }
                        }
                    } catch (_: Exception) {
                        // Jika gagal muat, tetap pakai ikon default ic_profile
                    }
                }.start()
            }
    }
}