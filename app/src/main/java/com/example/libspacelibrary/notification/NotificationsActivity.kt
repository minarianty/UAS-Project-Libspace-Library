package com.example.libspacelibrary.notification

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import com.example.libspacelibrary.R
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.auth.FirebaseAuthRepository
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NotificationsActivity : AppCompatActivity() {

    private lateinit var container: LinearLayout
    private lateinit var btnFilterAll: MaterialButton
    private lateinit var btnFilterUnread: MaterialButton
    private lateinit var btnFilterRead: MaterialButton
    private lateinit var btnMarkAllRead: MaterialButton

    private val firestore by lazy { FirebaseFirestore.getInstance() }
    private var notificationListener: ListenerRegistration? = null

    private var allNotifications: List<NotificationItem> = emptyList()
    private var selectedFilter = "ALL"

    private data class NotificationItem(
        val id: String,
        val title: String,
        val body: String,
        val category: String,
        val read: Boolean,
        val createdAt: Long
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_notifications)

        container = findViewById(R.id.notificationContainer)
        btnFilterAll = findViewById(R.id.btnFilterAll)
        btnFilterUnread = findViewById(R.id.btnFilterUnread)
        btnFilterRead = findViewById(R.id.btnFilterRead)
        btnMarkAllRead = findViewById(R.id.btnMarkAllRead)

        btnFilterAll.setOnClickListener { selectedFilter = "ALL"; updateFilterUI(); render() }
        btnFilterUnread.setOnClickListener { selectedFilter = "UNREAD"; updateFilterUI(); render() }
        btnFilterRead.setOnClickListener { selectedFilter = "READ"; updateFilterUI(); render() }
        btnMarkAllRead.setOnClickListener { markAllAsRead() }
        findViewById<MaterialButton>(R.id.btnNotificationsBack).setOnClickListener { finish() }

        UserNavigation.bindHeader(this)
        UserNavigation.bindBottom(this, "notifications")

        updateFilterUI()
        startRealtimeListener()
    }

    override fun onStart() {
        super.onStart()
        if (notificationListener == null) {
            startRealtimeListener()
        }
    }

    override fun onDestroy() {
        notificationListener?.remove()
        notificationListener = null
        super.onDestroy()
    }

    private fun resolveUid(): String {
        val repoUid = FirebaseAuthRepository.currentUser()?.uid?.trim().orEmpty()
        if (repoUid.isNotEmpty()) return repoUid
        return FirebaseAuth.getInstance().currentUser?.uid?.trim().orEmpty()
    }

    private fun startRealtimeListener() {
        val uid = resolveUid()
        if (uid.isBlank()) return

        notificationListener?.remove()
        notificationListener = firestore.collection("notifications")
            .whereEqualTo("userId", uid)
            .addSnapshotListener { snapshots, error ->
                if (error != null || snapshots == null || isFinishing || isDestroyed) return@addSnapshotListener

                allNotifications = snapshots.documents.map { doc ->
                    val createdAt = doc.getLong("createdAt")
                        ?: doc.getTimestamp("createdAt")?.toDate()?.time
                        ?: 0L
                    NotificationItem(
                        id = doc.id,
                        title = doc.getString("title") ?: "Notifikasi",
                        body = doc.getString("body") ?: doc.getString("message").orEmpty(),
                        category = doc.getString("category") ?: "Umum",
                        read = doc.getBoolean("read") ?: false,
                        createdAt = createdAt
                    )
                }.sortedByDescending { it.createdAt }

                render()
            }
    }

    private fun markAsRead(notifId: String) {
        firestore.collection("notifications")
            .document(notifId)
            .update("read", true)
    }

    private fun markAllAsRead() {
        val unreadList = allNotifications.filter { !it.read }
        if (unreadList.isEmpty()) {
            Toast.makeText(this, "Semua notifikasi sudah dibaca.", Toast.LENGTH_SHORT).show()
            return
        }
        val batch = firestore.batch()
        unreadList.forEach { item ->
            val ref = firestore.collection("notifications").document(item.id)
            batch.update(ref, "read", true)
        }
        batch.commit()
            .addOnSuccessListener {
                Toast.makeText(this, "Semua notifikasi ditandai dibaca.", Toast.LENGTH_SHORT).show()
            }
            .addOnFailureListener { e ->
                Toast.makeText(this, "Gagal memperbarui notifikasi: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
    }

    private fun updateFilterUI() {
        val activeBg = getColor(R.color.primary_container)
        val inactiveBg = getColor(R.color.surface_container_high)
        val activeText = Color.WHITE
        val inactiveText = getColor(R.color.primary_container)

        val buttons = listOf(
            btnFilterAll to "ALL",
            btnFilterUnread to "UNREAD",
            btnFilterRead to "READ"
        )
        buttons.forEach { (btn, key) ->
            val isActive = selectedFilter == key
            btn.backgroundTintList = ColorStateList.valueOf(if (isActive) activeBg else inactiveBg)
            btn.setTextColor(if (isActive) activeText else inactiveText)
        }
    }

    private fun render() {
        container.removeAllViews()
        val fontBold = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val fontRegular = ResourcesCompat.getFont(this, R.font.poppins_regular)

        val unreadCount = allNotifications.count { !it.read }
        btnFilterUnread.text = if (unreadCount > 0) "Belum ($unreadCount)" else "Belum Dibaca"

        val visible = allNotifications.filter {
            when (selectedFilter) {
                "UNREAD" -> !it.read
                "READ" -> it.read
                else -> true
            }
        }

        if (visible.isEmpty()) {
            val emptyCard = MaterialCardView(this).apply {
                radius = dp(16).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = getColor(R.color.border_soft)
                setCardBackgroundColor(getColor(R.color.surface_container_lowest))
            }
            emptyCard.addView(
                TextView(this).apply {
                    text = when (selectedFilter) {
                        "UNREAD" -> "Tidak ada notifikasi yang belum dibaca."
                        "READ" -> "Belum ada notifikasi yang dibaca."
                        else -> "Belum ada notifikasi.\nInformasi akun dan transaksi akan muncul di sini."
                    }
                    textSize = 12f
                    typeface = fontRegular
                    setTextColor(getColor(R.color.muted))
                    gravity = Gravity.CENTER
                    setPadding(dp(20), dp(32), dp(20), dp(32))
                }
            )
            container.addView(emptyCard)
            return
        }

        visible.forEach { notice ->
            val isFine = notice.category.equals("Denda", ignoreCase = true)
            val card = MaterialCardView(this).apply {
                radius = dp(16).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = when {
                    !notice.read && isFine -> getColor(R.color.error_container)
                    !notice.read -> getColor(R.color.primary_container)
                    else -> getColor(R.color.border_soft)
                }
                setCardBackgroundColor(
                    when {
                        !notice.read && isFine -> getColor(R.color.danger_surface_strong)
                        !notice.read -> Color.parseColor("#F0F3FF")
                        else -> getColor(R.color.surface_container_lowest)
                    }
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }

            val textBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }

            textBox.addView(
                TextView(this).apply {
                    text = notice.title
                    textSize = 13.5f
                    typeface = fontBold
                    setTextColor(
                        if (isFine && !notice.read) getColor(R.color.danger_text_strong)
                        else getColor(R.color.on_surface)
                    )
                }
            )

            if (notice.body.isNotBlank()) {
                textBox.addView(
                    TextView(this).apply {
                        text = notice.body
                        textSize = 11.5f
                        typeface = fontRegular
                        setTextColor(getColor(R.color.muted))
                        setPadding(0, dp(4), 0, dp(6))
                    }
                )
            }

            val readLabel = if (notice.read) "Dibaca" else "Belum dibaca"
            val dateStr = if (notice.createdAt > 0L) formatDate(notice.createdAt) else "-"
            textBox.addView(
                TextView(this).apply {
                    text = "${notice.category} • $dateStr • $readLabel"
                    textSize = 10f
                    typeface = fontBold
                    setTextColor(
                        if (isFine) getColor(R.color.danger_text_strong)
                        else getColor(R.color.primary_container)
                    )
                }
            )

            card.addView(textBox)
            card.setOnClickListener {
                if (!notice.read) {
                    markAsRead(notice.id)
                }
            }
            container.addView(card)
        }
    }

    private fun formatDate(timestamp: Long): String {
        return SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(timestamp))
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}