package com.example.libspacelibrary

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.ImageViewCompat
import com.example.libspacelibrary.auth.FirebaseAuthRepository
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.card.MaterialCardView
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.lang.ref.WeakReference
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Komponen navigasi & umum yang dipakai bersama seluruh halaman Admin.
 * Mengikuti header, bottom navigation, dan sub-navigasi pada desain referensi.
 */
object AdminUi {

    private data class NotifItem(
        val title: String,
        val subtitle: String,
        val badge: String,
        val badgeBgRes: Int,
        val badgeTextColorRes: Int,
        val dotColorRes: Int,
        val priority: Int,
        val timeMs: Long,
        val target: Class<out Activity>?
    )

    private val httpClient = OkHttpClient()
    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }
    private val numberFormat: NumberFormat by lazy {
        NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID"))
    }

    private var cachedUid: String? = null
    private var cachedPhotoUrl: String? = null
    private var cachedBitmap: Bitmap? = null

    fun toast(activity: Activity, message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(activity: Activity, value: Int): Int {
        return (value * activity.resources.displayMetrics.density).toInt()
    }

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

    private fun styleChip(activity: Activity, view: TextView, active: Boolean) {
        view.setBackgroundResource(
            if (active) R.drawable.bg_pill_primary else R.drawable.bg_pill_neutral
        )
        view.setTextColor(
            ContextCompat.getColor(
                activity,
                if (active) R.color.white else R.color.on_surface_variant
            )
        )
        applyPoppins(activity, view, active)
    }

    fun setActiveChip(activity: Activity, chips: List<Int>, activeId: Int) {
        chips.forEach { id ->
            val view = activity.findViewById<TextView>(id) ?: return@forEach
            styleChip(activity, view, id == activeId)
        }
    }

    private fun styleSegmentedTab(activity: Activity, view: TextView, active: Boolean) {
        if (active) {
            view.setBackgroundResource(R.drawable.bg_segmented_active)
        } else {
            view.background = null
        }
        view.setTextColor(
            ContextCompat.getColor(
                activity,
                if (active) R.color.primary else R.color.on_surface_variant
            )
        )
        applyPoppins(activity, view, active)
    }

    fun setActiveSegmentedTab(activity: Activity, tabs: List<Int>, activeId: Int) {
        tabs.forEach { id ->
            val view = activity.findViewById<TextView>(id) ?: return@forEach
            styleSegmentedTab(activity, view, id == activeId)
        }
    }

    private fun navigate(activity: Activity, target: Class<out Activity>) {
        val intent = Intent(activity, target)
        intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        activity.startActivity(intent)
        activity.finish()
    }

    fun setup(activity: AppCompatActivity, title: String, activeTab: String) {
        activity.findViewById<TextView>(R.id.tvHeaderTitle)?.text = title

        activity.findViewById<View>(R.id.btnNotifikasi)?.setOnClickListener {
            showNotificationsSheet(activity)
        }
        activity.findViewById<View>(R.id.btnProfil)?.setOnClickListener {
            if (activity !is AdminProfileActivity) {
                val intent = Intent(activity, AdminProfileActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                activity.startActivity(intent)
            }
        }

        updateNotificationBadge(activity)
        bindHeaderProfile(activity)

        data class Tab(
            val key: String,
            val itemId: Int,
            val iconId: Int,
            val labelId: Int,
            val target: Class<out Activity>
        )

        val tabs = listOf(
            Tab(
                "dashboard", R.id.navDashboard, R.id.navDashboardIcon, R.id.navDashboardLabel,
                DashboardAdminActivity::class.java
            ),
            Tab(
                "koleksi", R.id.navKoleksi, R.id.navKoleksiIcon, R.id.navKoleksiLabel,
                BukuFisikActivity::class.java
            ),
            Tab(
                "pengguna", R.id.navPengguna, R.id.navPenggunaIcon, R.id.navPenggunaLabel,
                PenggunaActivity::class.java
            ),
            Tab(
                "laporan", R.id.navLaporan, R.id.navLaporanIcon, R.id.navLaporanLabel,
                LaporanAdminActivity::class.java
            ),
            Tab(
                "pengaturan", R.id.navPengaturan, R.id.navPengaturanIcon, R.id.navPengaturanLabel,
                PengaturanActivity::class.java
            )
        )

        tabs.forEach { tab ->
            val itemView = activity.findViewById<View>(tab.itemId) ?: return@forEach
            val iconView = activity.findViewById<ImageView>(tab.iconId) ?: return@forEach
            val labelView = activity.findViewById<TextView>(tab.labelId) ?: return@forEach
            val active = tab.key == activeTab

            val color = ContextCompat.getColor(
                activity,
                if (active) R.color.primary else R.color.muted
            )
            ImageViewCompat.setImageTintList(iconView, ColorStateList.valueOf(color))
            labelView.setTextColor(color)
            applyPoppins(activity, labelView, active)

            itemView.setOnClickListener {
                if (!active) navigate(activity, tab.target)
            }
        }
    }

    private fun updateNotificationBadge(activity: AppCompatActivity) {
        val badgeView = activity.findViewById<View>(R.id.vNotifBadge) ?: return
        badgeView.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(activity, R.color.error))
        }
        badgeView.visibility = View.GONE

        if (FirebaseAuthRepository.currentUser() == null) return

        var pendingMembers = 0
        var activeFineAlerts = 0
        var pendingBorrowings = 0

        fun refreshBadge() {
            if (activity.isFinishing || activity.isDestroyed) return
            badgeView.visibility =
                if (pendingMembers > 0 || activeFineAlerts > 0 || pendingBorrowings > 0) View.VISIBLE else View.GONE
        }

        firestore.collection("users")
            .get()
            .addOnSuccessListener(activity) { snapshot ->
                pendingMembers = snapshot.documents.count { isPendingRegularUser(it) }
                refreshBadge()
            }

        firestore.collection("fines")
            .get()
            .addOnSuccessListener(activity) { snapshot ->
                activeFineAlerts = snapshot.documents.count { doc ->
                    val amount = doc.getLong("amount") ?: 0L
                    val status = doc.getString("status")?.trim()?.uppercase(Locale.ROOT).orEmpty()
                    amount > 0L && status != "PAID" && status != "LUNAS"
                }
                refreshBadge()
            }

        firestore.collection("borrowings")
            .get()
            .addOnSuccessListener(activity) { snapshot ->
                pendingBorrowings = snapshot.documents.count { doc ->
                    val status = (doc.getString("status") ?: "").trim().uppercase(Locale.ROOT)
                    val ext = (doc.getString("extensionStatus") ?: "").trim().lowercase(Locale.ROOT)
                    status == "PENDING" || status == "MENUNGGU" || status == "MENUNGGU VERIFIKASI" ||
                            ext == "pending" || ext == "menunggu"
                }
                refreshBadge()
            }
    }

    private fun showNotificationsSheet(activity: AppCompatActivity) {
        if (activity.isFinishing || activity.isDestroyed) return

        val dialog = BottomSheetDialog(activity)
        val radiusTop = dp(activity, 20).toFloat()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(ContextCompat.getColor(activity, R.color.surface_container_lowest))
                cornerRadii = floatArrayOf(radiusTop, radiusTop, radiusTop, radiusTop, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 20))
        }

        // Handle bar
        val handle = View(activity).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(activity, 4).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.border))
            }
            layoutParams = LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(activity, 14)
            }
        }
        root.addView(handle)

        // Header row
        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val tvTitle = TextView(activity).apply {
            text = "Notifikasi Admin"
            textSize = 16f
            setTextColor(ContextCompat.getColor(activity, R.color.on_surface))
            includeFontPadding = false
            applyPoppins(activity, this, true)
        }
        val tvSubtitle = TextView(activity).apply {
            text = "Memuat pembaruan dari Firestore..."
            textSize = 11.5f
            setTextColor(ContextCompat.getColor(activity, R.color.muted))
            includeFontPadding = false
            setPadding(0, dp(activity, 3), 0, 0)
            applyPoppins(activity, this, false)
        }
        titleCol.addView(tvTitle)
        titleCol.addView(tvSubtitle)

        val btnClose = TextView(activity).apply {
            text = "Tutup"
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.primary))
            setPadding(dp(activity, 10), dp(activity, 6), dp(activity, 4), dp(activity, 6))
            isClickable = true
            isFocusable = true
            applyPoppins(activity, this, true)
            setOnClickListener { dialog.dismiss() }
        }

        headerRow.addView(titleCol)
        headerRow.addView(btnClose)
        root.addView(headerRow)

        val divider = View(activity).apply {
            setBackgroundColor(ContextCompat.getColor(activity, R.color.border))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(activity, 1)
            ).apply {
                topMargin = dp(activity, 12)
                bottomMargin = dp(activity, 12)
            }
        }
        root.addView(divider)

        val progressBar = ProgressBar(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(activity, 32), dp(activity, 32)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(activity, 16)
                bottomMargin = dp(activity, 16)
            }
        }
        root.addView(progressBar)

        val tvEmpty = TextView(activity).apply {
            text = "Tidak ada notifikasi baru.\nSemua pengajuan member, peminjaman, denda, dan aktivitas petugas sudah terpantau."
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.muted))
            setPadding(dp(activity, 12), dp(activity, 20), dp(activity, 12), dp(activity, 20))
            visibility = View.GONE
            applyPoppins(activity, this, false)
        }
        root.addView(tvEmpty)

        val listContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val maxScrollHeight = (activity.resources.displayMetrics.heightPixels * 0.55f).toInt()
        val scrollView = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
            visibility = View.GONE
            addView(listContainer)
        }
        root.addView(scrollView)

        dialog.setContentView(root)
        dialog.show()

        if (FirebaseAuthRepository.currentUser() == null) {
            progressBar.visibility = View.GONE
            tvSubtitle.text = "Sesi belum aktif"
            tvEmpty.text = "Silakan login terlebih dahulu untuk melihat notifikasi."
            tvEmpty.visibility = View.VISIBLE
            return
        }

        val items = mutableListOf<NotifItem>()
        var remainingCalls = 4
        var hasPartialError = false

        fun finishOneCall(hasError: Boolean) {
            if (hasError) hasPartialError = true
            remainingCalls--
            if (remainingCalls > 0) return
            if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return

            progressBar.visibility = View.GONE

            val sorted = items.sortedWith(
                compareBy<NotifItem> { it.priority }.thenByDescending { it.timeMs }
            )

            val badgeView = activity.findViewById<View>(R.id.vNotifBadge)
            val actionableCount = sorted.count { it.priority <= 1 }
            badgeView?.visibility = if (actionableCount > 0) View.VISIBLE else View.GONE

            if (sorted.isEmpty()) {
                tvSubtitle.text = if (hasPartialError) {
                    "Sebagian data belum tersinkron"
                } else {
                    "Tidak ada notifikasi baru"
                }
                tvEmpty.visibility = View.VISIBLE
                scrollView.visibility = View.GONE
                return
            }

            tvSubtitle.text = buildString {
                append("${sorted.size} notifikasi terbaru")
                if (actionableCount > 0) append(" • $actionableCount perlu ditinjau")
                if (hasPartialError) append(" • sebagian tertunda")
            }

            listContainer.removeAllViews()
            sorted.forEachIndexed { index, notif ->
                val card = buildNotificationCard(activity, notif) {
                    dialog.dismiss()
                    val target = notif.target
                    if (target != null && activity::class.java != target) {
                        navigate(activity, target)
                    }
                }
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (index > 0) topMargin = dp(activity, 8)
                }
                listContainer.addView(card, lp)
            }

            scrollView.visibility = View.VISIBLE
            scrollView.post {
                if (scrollView.height > maxScrollHeight) {
                    scrollView.layoutParams = scrollView.layoutParams.apply {
                        height = maxScrollHeight
                    }
                }
            }
        }

        // 1. Pengajuan member pending
        firestore.collection("users")
            .get()
            .addOnSuccessListener(activity) { snapshot ->
                snapshot.documents.filter { isPendingRegularUser(it) }.take(5).forEach { doc ->
                    val name = doc.getString("name")?.takeIf { it.isNotBlank() } ?: "Pengguna Baru"
                    val email = doc.getString("email").orEmpty()
                    val createdAt = extractDate(doc, "createdAt")
                    val timeLabel = formatRelativeTime(createdAt)
                    val meta = listOfNotNull(
                        email.takeIf { it.isNotBlank() },
                        timeLabel
                    ).joinToString(" • ")

                    items += NotifItem(
                        title = "Pengajuan member: $name",
                        subtitle = meta.ifBlank { "Menunggu verifikasi admin/staf" },
                        badge = "Pending",
                        badgeBgRes = R.drawable.bg_pill_secondary,
                        badgeTextColorRes = R.color.primary,
                        dotColorRes = R.color.primary,
                        priority = 0,
                        timeMs = createdAt?.time ?: 0L,
                        target = PenggunaActivity::class.java
                    )
                }
                finishOneCall(false)
            }
            .addOnFailureListener(activity) {
                finishOneCall(true)
            }

        // 2. Pengajuan peminjaman / perpanjangan pending
        firestore.collection("borrowings")
            .get()
            .addOnSuccessListener(activity) { snapshot ->
                snapshot.documents.forEach { doc ->
                    val status = (doc.getString("status") ?: "").trim().uppercase(Locale.ROOT)
                    val ext = (doc.getString("extensionStatus") ?: "").trim().lowercase(Locale.ROOT)
                    val userName = doc.getString("userName")
                        ?: doc.getString("borrowerName")
                        ?: "Anggota"
                    val bookTitle = doc.getString("bookTitle")
                        ?: doc.getString("title")
                        ?: "Buku Perpustakaan"
                    val date = extractDate(doc, "updatedAt", "createdAt", "requestedAt")

                    if (status == "PENDING" || status == "MENUNGGU" || status == "MENUNGGU VERIFIKASI") {
                        items += NotifItem(
                            title = "Pengajuan pinjam: $bookTitle",
                            subtitle = "$userName • ${formatRelativeTime(date)}",
                            badge = "Pinjam",
                            badgeBgRes = R.drawable.bg_pill_secondary,
                            badgeTextColorRes = R.color.primary,
                            dotColorRes = R.color.primary_container,
                            priority = 0,
                            timeMs = date?.time ?: 0L,
                            target = BukuFisikActivity::class.java
                        )
                    } else if (ext == "pending" || ext == "menunggu") {
                        items += NotifItem(
                            title = "Perpanjangan: $bookTitle",
                            subtitle = "$userName • ${formatRelativeTime(date)}",
                            badge = "Perpanjang",
                            badgeBgRes = R.drawable.bg_pill_lime,
                            badgeTextColorRes = R.color.on_tertiary_fixed_variant,
                            dotColorRes = R.color.on_tertiary_fixed_variant,
                            priority = 1,
                            timeMs = date?.time ?: 0L,
                            target = LaporanAdminActivity::class.java
                        )
                    }
                }
                finishOneCall(false)
            }
            .addOnFailureListener(activity) {
                finishOneCall(true)
            }

        // 3. Denda menunggu verifikasi atau belum lunas
        firestore.collection("fines")
            .get()
            .addOnSuccessListener(activity) { snapshot ->
                snapshot.documents.forEach { doc ->
                    val amount = doc.getLong("amount") ?: 0L
                    if (amount <= 0L) return@forEach
                    val status = doc.getString("status")?.trim()?.uppercase(Locale.ROOT).orEmpty()
                    if (status == "PAID" || status == "LUNAS") return@forEach

                    val userName = doc.getString("userName")
                        ?: doc.getString("borrowerName")
                        ?: "Anggota"
                    val date = extractDate(doc, "updatedAt", "createdAt")
                    val isVerification = status == "PENDING_VERIFICATION" ||
                            status == "VERIFICATION" ||
                            status == "VERIFIKASI"
                    val formattedAmount = "Rp ${numberFormat.format(amount)}"

                    items += NotifItem(
                        title = if (isVerification) {
                            "Verifikasi denda: $userName"
                        } else {
                            "Denda belum lunas: $userName"
                        },
                        subtitle = "$formattedAmount • ${formatRelativeTime(date)}",
                        badge = if (isVerification) "Verifikasi" else "Belum Bayar",
                        badgeBgRes = if (isVerification) R.drawable.bg_pill_secondary else R.drawable.bg_pill_error,
                        badgeTextColorRes = if (isVerification) R.color.primary else R.color.error,
                        dotColorRes = if (isVerification) R.color.primary_container else R.color.error,
                        priority = 1,
                        timeMs = date?.time ?: 0L,
                        target = LaporanAdminActivity::class.java
                    )
                }
                finishOneCall(false)
            }
            .addOnFailureListener(activity) {
                finishOneCall(true)
            }

        // 4. Log aktivitas petugas terbaru
        firestore.collection("staff_activities")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(5)
            .get()
            .addOnSuccessListener(activity) { snapshot ->
                snapshot.documents.forEach { doc ->
                    val message = doc.getString("message")
                        ?: doc.getString("description")
                        ?: "Aktivitas petugas tercatat"
                    val date = extractDate(doc, "createdAt")

                    items += NotifItem(
                        title = message,
                        subtitle = "Log petugas • ${formatRelativeTime(date)}",
                        badge = "Petugas",
                        badgeBgRes = R.drawable.bg_pill_lime,
                        badgeTextColorRes = R.color.on_tertiary_fixed_variant,
                        dotColorRes = R.color.on_tertiary_fixed_variant,
                        priority = 2,
                        timeMs = date?.time ?: 0L,
                        target = DashboardAdminActivity::class.java
                    )
                }
                finishOneCall(false)
            }
            .addOnFailureListener(activity) {
                finishOneCall(true)
            }
    }

    private fun buildNotificationCard(
        activity: AppCompatActivity,
        notif: NotifItem,
        onClick: () -> Unit
    ): MaterialCardView {
        val card = MaterialCardView(activity).apply {
            setCardBackgroundColor(ContextCompat.getColor(activity, R.color.surface_container_lowest))
            strokeColor = ContextCompat.getColor(activity, R.color.border_soft)
            strokeWidth = dp(activity, 1)
            radius = dp(activity, 14).toFloat()
            cardElevation = 0f
            isClickable = true
            isFocusable = true
            val outValue = TypedValue()
            if (activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true) &&
                outValue.resourceId != 0
            ) {
                foreground = ContextCompat.getDrawable(activity, outValue.resourceId)
            }
            setOnClickListener { onClick() }
        }

        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(dp(activity, 12), dp(activity, 11), dp(activity, 12), dp(activity, 11))
        }

        val dot = View(activity).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(activity, notif.dotColorRes))
            }
            layoutParams = LinearLayout.LayoutParams(dp(activity, 8), dp(activity, 8)).apply {
                topMargin = dp(activity, 5)
            }
        }

        val textCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(activity, 10)
                marginEnd = dp(activity, 8)
            }
        }

        val tvTitle = TextView(activity).apply {
            text = notif.title
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(activity, R.color.on_surface))
            includeFontPadding = false
            applyPoppins(activity, this, true)
        }

        val tvSubtitle = TextView(activity).apply {
            text = notif.subtitle
            textSize = 10.5f
            setTextColor(ContextCompat.getColor(activity, R.color.muted))
            includeFontPadding = false
            setPadding(0, dp(activity, 3), 0, 0)
            applyPoppins(activity, this, false)
        }

        textCol.addView(tvTitle)
        textCol.addView(tvSubtitle)

        val badge = TextView(activity).apply {
            text = notif.badge
            textSize = 9.5f
            includeFontPadding = false
            setBackgroundResource(notif.badgeBgRes)
            setTextColor(ContextCompat.getColor(activity, notif.badgeTextColorRes))
            setPadding(dp(activity, 8), dp(activity, 3), dp(activity, 8), dp(activity, 3))
            applyPoppins(activity, this, true)
        }

        row.addView(dot)
        row.addView(textCol)
        row.addView(badge)
        card.addView(row)
        return card
    }

    private fun isPendingRegularUser(doc: DocumentSnapshot): Boolean {
        val role = doc.getString("role")?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (role in setOf("petugas", "staff", "admin", "administrator", "super_admin", "superadmin")) {
            return false
        }
        val status = doc.getString("membershipStatus")?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return status == "PENDING" || status == "MENUNGGU_VERIFIKASI"
    }

    private fun extractDate(doc: DocumentSnapshot, vararg fields: String): Date? {
        for (field in fields) {
            val value = doc.get(field)
            if (value is Timestamp) return value.toDate()
            if (value is Date) return value
            if (value is Number && value.toLong() > 0L) return Date(value.toLong())
        }
        return null
    }

    private fun formatRelativeTime(date: Date?): String {
        if (date == null) return "Baru saja"
        val diffMinutes = TimeUnit.MILLISECONDS.toMinutes(
            (System.currentTimeMillis() - date.time).coerceAtLeast(0L)
        )
        return when {
            diffMinutes < 1 -> "Baru saja"
            diffMinutes < 60 -> "$diffMinutes menit lalu"
            diffMinutes < 1440 -> "${diffMinutes / 60} jam lalu"
            else -> "${diffMinutes / 1440} hari lalu"
        }
    }

    fun bindHeaderProfile(activity: AppCompatActivity) {
        val tvInitial = activity.findViewById<TextView>(R.id.tvHeaderProfileInitial) ?: return
        val ivPhoto = activity.findViewById<ImageView>(R.id.ivHeaderProfilePhoto) ?: return

        val currentUser = FirebaseAuthRepository.currentUser()
        val uid = currentUser?.uid

        if (uid != cachedUid) {
            cachedUid = uid
            cachedPhotoUrl = null
            cachedBitmap = null
        }

        val localName = UserSession.name(activity)
            .ifBlank { currentUser?.displayName.orEmpty() }
        tvInitial.text = extractInitial(localName)

        val localPhotoUrl = currentUser?.photoUrl?.toString().orEmpty()
        loadHeaderPhoto(activity, uid, localPhotoUrl, ivPhoto, tvInitial)

        if (currentUser == null) return

        val activityRef = WeakReference(activity)
        val ivRef = WeakReference(ivPhoto)
        val tvRef = WeakReference(tvInitial)

        FirebaseAuthRepository.getCurrentProfile(
            onSuccess = { profile ->
                val act = activityRef.get() ?: return@getCurrentProfile
                if (act.isFinishing || act.isDestroyed) return@getCurrentProfile
                val iv = ivRef.get() ?: return@getCurrentProfile
                val tv = tvRef.get() ?: return@getCurrentProfile

                val remoteName = profile["name"]?.toString()?.takeIf { it.isNotBlank() }
                if (remoteName != null) {
                    tv.text = extractInitial(remoteName)
                }

                if (profile.containsKey("photoUrl")) {
                    val remotePhotoUrl = profile["photoUrl"]?.toString().orEmpty()
                    loadHeaderPhoto(act, uid, remotePhotoUrl, iv, tv)
                }
            },
            onError = {
                // Pertahankan foto/inisial lokal tanpa memunculkan pesan error berulang.
            }
        )
    }

    private fun extractInitial(name: String): String {
        return name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "A"
    }

    private fun loadHeaderPhoto(
        activity: AppCompatActivity,
        uid: String?,
        photoUrl: String,
        ivPhoto: ImageView,
        tvInitial: TextView
    ) {
        if (photoUrl.isBlank()) {
            ivPhoto.tag = null
            ivPhoto.setImageDrawable(null)
            ivPhoto.visibility = View.GONE
            tvInitial.visibility = View.VISIBLE
            return
        }

        if (uid != null && uid == cachedUid && photoUrl == cachedPhotoUrl && cachedBitmap != null) {
            ivPhoto.tag = photoUrl
            ivPhoto.setImageBitmap(cachedBitmap)
            ivPhoto.visibility = View.VISIBLE
            tvInitial.visibility = View.GONE
            return
        }

        if (ivPhoto.tag == photoUrl) {
            return
        }

        val request = runCatching {
            Request.Builder().url(photoUrl).build()
        }.getOrNull() ?: run {
            ivPhoto.tag = null
            ivPhoto.setImageDrawable(null)
            ivPhoto.visibility = View.GONE
            tvInitial.visibility = View.VISIBLE
            return
        }

        ivPhoto.tag = photoUrl
        val targetSize = (72 * activity.resources.displayMetrics.density).toInt().coerceAtLeast(72)
        val activityRef = WeakReference(activity)
        val ivRef = WeakReference(ivPhoto)
        val tvRef = WeakReference(tvInitial)

        httpClient.newCall(request).enqueue(object : Callback {

            override fun onFailure(call: Call, e: IOException) {
                if (call.isCanceled()) return
                val act = activityRef.get() ?: return
                act.runOnUiThread {
                    if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                    val iv = ivRef.get() ?: return@runOnUiThread
                    val tv = tvRef.get() ?: return@runOnUiThread
                    if (iv.tag != photoUrl) return@runOnUiThread

                    iv.tag = null
                    iv.setImageDrawable(null)
                    iv.visibility = View.GONE
                    tv.visibility = View.VISIBLE
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val bytes = if (res.isSuccessful) {
                        runCatching { res.body?.bytes() }.getOrNull()
                    } else {
                        null
                    }

                    val bitmap = if (bytes != null && bytes.isNotEmpty()) {
                        decodeSampledBitmap(bytes, targetSize, targetSize)
                    } else {
                        null
                    }

                    val act = activityRef.get() ?: return
                    act.runOnUiThread {
                        if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                        val iv = ivRef.get() ?: return@runOnUiThread
                        val tv = tvRef.get() ?: return@runOnUiThread
                        if (iv.tag != photoUrl) return@runOnUiThread

                        if (bitmap != null) {
                            if (uid != null && FirebaseAuthRepository.currentUser()?.uid == uid) {
                                cachedUid = uid
                                cachedPhotoUrl = photoUrl
                                cachedBitmap = bitmap
                            }
                            iv.setImageBitmap(bitmap)
                            iv.visibility = View.VISIBLE
                            tv.visibility = View.GONE
                        } else {
                            iv.tag = null
                            iv.setImageDrawable(null)
                            iv.visibility = View.GONE
                            tv.visibility = View.VISIBLE
                        }
                    }
                }
            }
        })
    }

    private fun decodeSampledBitmap(
        bytes: ByteArray,
        reqWidth: Int,
        reqHeight: Int
    ): Bitmap? {
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)

        var sampleSize = 1
        val height = boundsOptions.outHeight
        val width = boundsOptions.outWidth

        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (
                (halfHeight / sampleSize) >= reqHeight &&
                (halfWidth / sampleSize) >= reqWidth
            ) {
                sampleSize *= 2
            }
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
    }

    fun setupKoleksiSubnav(activity: AppCompatActivity, active: String) {
        val items = listOf(
            Triple(R.id.subnavBukuFisik, "buku", BukuFisikActivity::class.java),
            Triple(R.id.subnavEbook, "ebook", EbookActivity::class.java),
            Triple(R.id.subnavKategori, "kategori", KategoriActivity::class.java)
        )
        items.forEach { (id, key, target) ->
            val view = activity.findViewById<TextView>(id) ?: return@forEach
            styleSegmentedTab(activity, view, key == active)
            view.setOnClickListener {
                if (key != active) navigate(activity, target)
            }
        }
    }

    fun setupPenggunaSubnav(activity: AppCompatActivity, active: String) {
        val items = listOf(
            Triple(R.id.subnavPenggunaMember, "pengguna", PenggunaActivity::class.java),
            Triple(R.id.subnavPetugas, "petugas", PetugasActivity::class.java),
            Triple(R.id.subnavBlacklist, "blacklist", BlacklistActivity::class.java)
        )
        items.forEach { (id, key, target) ->
            val view = activity.findViewById<TextView>(id) ?: return@forEach
            styleChip(activity, view, key == active)
            view.setOnClickListener {
                if (key != active) navigate(activity, target)
            }
        }
    }
}