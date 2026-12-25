package com.example.libspacelibrary.fines

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.example.libspacelibrary.LocalLibraryStore
import com.example.libspacelibrary.R
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.UserSession
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.max

class FinesActivity : AppCompatActivity() {

    private lateinit var tvAmount: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnPay: Button

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val firestore by lazy { FirebaseFirestore.getInstance() }

    private var finesByUserListener: ListenerRegistration? = null
    private var finesByMemberListener: ListenerRegistration? = null
    private var borrowingsListener: ListenerRegistration? = null
    private var userListener: ListenerRegistration? = null

    private var activeFineDocsMap: LinkedHashMap<String, DocumentSnapshot> = LinkedHashMap()
    private var borrowingFineAmount: Long = 0L
    private var borrowingHasUnpaidFines: Boolean = false
    private var userDocFineAmount: Long = 0L
    private var userDocHasUnpaidFines: Boolean = false
    private var isUpdatingPayment: Boolean = false

    private val prefs by lazy {
        getSharedPreferences("libspace_fines_cache", Context.MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_fines)
        tvAmount = findViewById(R.id.tvFineAmount)
        tvStatus = findViewById(R.id.tvFineStatus)
        btnPay = findViewById(R.id.btnPayFine)

        btnPay.setOnClickListener { handlePayFine() }
        findViewById<Button>(R.id.btnFinesBack).setOnClickListener { finish() }

        UserNavigation.bindHeader(this)
        UserNavigation.bindBottom(this, "profile")

        startRealtimeListeners()
        renderFineStatus()
    }

    override fun onStart() {
        super.onStart()
        if (finesByUserListener == null && userListener == null) {
            startRealtimeListeners()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::tvAmount.isInitialized) {
            startRealtimeListeners()
            renderFineStatus()
        }
    }

    override fun onStop() {
        stopRealtimeListeners()
        super.onStop()
    }

    override fun onDestroy() {
        stopRealtimeListeners()
        super.onDestroy()
    }

    private fun resolveActiveUid(): String {
        val authUid = auth.currentUser?.uid.orEmpty().trim()
        if (authUid.isNotEmpty()) return authUid
        return runCatching {
            val method = UserSession::class.java.methods.firstOrNull {
                it.name in setOf("uid", "userId", "currentUid") && it.parameterCount == 1
            }
            method?.invoke(UserSession, this)?.toString()?.trim().orEmpty()
        }.getOrDefault("")
    }

    private fun startRealtimeListeners() {
        stopRealtimeListeners()
        val uid = resolveActiveUid()
        if (uid.isBlank()) {
            activeFineDocsMap.clear()
            borrowingFineAmount = 0L
            borrowingHasUnpaidFines = false
            userDocFineAmount = 0L
            userDocHasUnpaidFines = false
            return
        }

        val unpaidStatuses = setOf(
            "UNPAID", "PENDING", "BELUM_DIBAYAR", "BELUM DIBAYAR",
            "BELUM_LUNAS", "BELUM LUNAS", "ACTIVE", "OPEN", "OVERDUE"
        )
        val paidStatuses = setOf("PAID", "LUNAS", "DIBAYAR", "SUDAH_DIBAYAR", "SETTLED", "CLEARED")

        fun mergeFineDocs(fieldName: String, docs: List<DocumentSnapshot>) {
            activeFineDocsMap.entries.removeIf { (key, _) -> key.startsWith("$fieldName:") }
            docs.filter { doc ->
                val status = readString(doc, "status", "paymentStatus", "fineStatus").uppercase(Locale.ROOT)
                val paid = doc.getBoolean("paid") == true ||
                        doc.getBoolean("isPaid") == true ||
                        doc.getBoolean("finePaid") == true ||
                        status in paidStatuses
                !paid && (status.isBlank() || status in unpaidStatuses)
            }.forEach { doc ->
                activeFineDocsMap["$fieldName:${doc.id}"] = doc
            }
            syncLocalAndRender()
        }

        finesByUserListener = firestore.collection("fines")
            .whereEqualTo("userId", uid)
            .addSnapshotListener { snapshots, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) {
                    renderFineStatus()
                    return@addSnapshotListener
                }
                mergeFineDocs("userId", snapshots?.documents.orEmpty())
            }

        finesByMemberListener = firestore.collection("fines")
            .whereEqualTo("memberId", uid)
            .addSnapshotListener { snapshots, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) return@addSnapshotListener
                mergeFineDocs("memberId", snapshots?.documents.orEmpty())
            }

        borrowingsListener = firestore.collection("borrowings")
            .whereEqualTo("userId", uid)
            .addSnapshotListener { snapshots, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null) return@addSnapshotListener

                var total = 0L
                var hasUnpaid = false
                snapshots?.documents.orEmpty().forEach { doc ->
                    val finePaid = doc.getBoolean("finePaid") == true ||
                            doc.getBoolean("isFinePaid") == true ||
                            readString(doc, "fineStatus").uppercase(Locale.ROOT) in paidStatuses
                    if (finePaid) return@forEach

                    val amount = readLong(
                        doc,
                        "fineAmount", "fine", "penalty", "penaltyAmount", "denda", "lateFee"
                    ).coerceAtLeast(0L)
                    val flagUnpaid = doc.getBoolean("hasUnpaidFine") == true ||
                            doc.getBoolean("hasFine") == true ||
                            readString(doc, "status").uppercase(Locale.ROOT) in setOf("OVERDUE", "TERLAMBAT")

                    if (amount > 0L || flagUnpaid) {
                        hasUnpaid = true
                        total += amount
                    }
                }
                borrowingFineAmount = total
                borrowingHasUnpaidFines = hasUnpaid
                syncLocalAndRender()
            }

        userListener = firestore.collection("users")
            .document(uid)
            .addSnapshotListener { doc, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null || doc == null || !doc.exists()) {
                    renderFineStatus()
                    return@addSnapshotListener
                }
                userDocFineAmount = readLong(
                    doc,
                    "fineAmount", "unpaidFineAmount", "totalFine", "fine", "denda"
                ).coerceAtLeast(0L)
                userDocHasUnpaidFines = doc.getBoolean("hasUnpaidFines") == true ||
                        doc.getBoolean("hasUnpaidFine") == true ||
                        userDocFineAmount > 0L
                syncLocalAndRender()
            }
    }

    private fun stopRealtimeListeners() {
        finesByUserListener?.remove()
        finesByUserListener = null
        finesByMemberListener?.remove()
        finesByMemberListener = null
        borrowingsListener?.remove()
        borrowingsListener = null
        userListener?.remove()
        userListener = null
    }

    private fun syncLocalAndRender() {
        val uniqueDocs = activeFineDocsMap.values.associateBy { it.id }.values
        val docsAmount = uniqueDocs.sumOf { doc ->
            readLong(
                doc,
                "amount", "fineAmount", "fine", "nominal", "remainingAmount", "denda"
            ).coerceAtLeast(0L)
        }
        val hasDocsUnpaid = uniqueDocs.isNotEmpty() || docsAmount > 0L
        val effectiveUnpaid = hasDocsUnpaid || borrowingHasUnpaidFines || userDocHasUnpaidFines
        val effectiveAmount = max(max(docsAmount, borrowingFineAmount), userDocFineAmount)

        if (effectiveUnpaid) {
            prefs.edit().putLong("cached_fine_amount", effectiveAmount).apply()
        } else {
            prefs.edit().remove("cached_fine_amount").apply()
            LocalLibraryStore.clearFine(this)
        }
        renderFineStatus(effectiveUnpaid, effectiveAmount, uniqueDocs.firstOrNull())
    }

    private fun handlePayFine() {
        if (isUpdatingPayment) return
        val unpaid = UserSession.hasUnpaidFines(this) ||
                activeFineDocsMap.isNotEmpty() ||
                borrowingHasUnpaidFines ||
                userDocHasUnpaidFines
        if (!unpaid) {
            Toast.makeText(this, "Tidak ada denda yang perlu dibayar.", Toast.LENGTH_SHORT).show()
            return
        }

        val currentAmount = max(
            LocalLibraryStore.fineAmount(this),
            prefs.getLong("cached_fine_amount", 0L)
        )
        val currency = NumberFormat.getCurrencyInstance(Locale("id", "ID")).apply {
            maximumFractionDigits = 0
        }
        val amountLabel = if (currentAmount > 0L) currency.format(currentAmount) else "tagihan denda"

        showPaymentConfirmDialog(amountLabel) {
            markFinesPaidRealtime()
        }
    }

    private fun showPaymentConfirmDialog(amountLabel: String, onConfirm: () -> Unit) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)

        val card = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(ContextCompat.getColor(context, R.color.white))
            strokeColor = ContextCompat.getColor(context, R.color.border_soft)
            strokeWidth = dp(1)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
        }

        root.addView(TextView(this).apply {
            text = "Konfirmasi Pelunasan"
            textSize = 16.5f
            setTextColor(ContextCompat.getColor(this@FinesActivity, R.color.on_surface))
            if (boldFont != null) typeface = boldFont
            includeFontPadding = false
        })

        root.addView(TextView(this).apply {
            text = "Tandai tagihan $amountLabel sebagai lunas dan sinkronkan statusnya ke Firestore?"
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@FinesActivity, R.color.muted))
            if (regularFont != null) typeface = regularFont
            setLineSpacing(dp(3).toFloat(), 1f)
            includeFontPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        })

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }

        actionRow.addView(MaterialButton(this).apply {
            text = "Batal"
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textSize = 12f
            cornerRadius = dp(12)
            insetTop = 0
            insetBottom = 0
            elevation = 0f
            setPadding(dp(10), 0, dp(10), 0)
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.surface_container_high)
            )
            setTextColor(ContextCompat.getColor(context, R.color.primary))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) }
            setOnClickListener { dialog.dismiss() }
        })

        actionRow.addView(MaterialButton(this).apply {
            text = "Tandai Lunas"
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textSize = 12f
            cornerRadius = dp(12)
            insetTop = 0
            insetBottom = 0
            elevation = 0f
            setPadding(dp(10), 0, dp(10), 0)
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.primary_container)
            )
            setTextColor(Color.WHITE)
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1.25f).apply { marginStart = dp(8) }
            setOnClickListener {
                dialog.dismiss()
                onConfirm()
            }
        })

        root.addView(actionRow)
        card.addView(root)
        dialog.setContentView(card)

        val width = (resources.displayMetrics.widthPixels * 0.88f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun markFinesPaidRealtime() {
        val uid = resolveActiveUid()
        isUpdatingPayment = true
        btnPay.isEnabled = false
        btnPay.text = "Menyimpan..."

        if (uid.isBlank()) {
            prefs.edit().remove("cached_fine_amount").apply()
            LocalLibraryStore.clearFine(this)
            isUpdatingPayment = false
            renderFineStatus(unpaid = false, amount = 0L)
            Toast.makeText(this, "Status denda lokal telah diperbarui menjadi lunas.", Toast.LENGTH_LONG).show()
            return
        }

        val uniqueFineDocs = activeFineDocsMap.values.associateBy { it.id }.values.toList()
        val finePaidPayload = mapOf(
            "status" to "PAID",
            "paymentStatus" to "PAID",
            "fineStatus" to "PAID",
            "paid" to true,
            "isPaid" to true,
            "finePaid" to true,
            "paidAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        if (uniqueFineDocs.isEmpty()) {
            resetUserDocIfAllowed(uid, finesSucceeded = false)
            return
        }

        val batch = firestore.batch()
        uniqueFineDocs.forEach { doc ->
            batch.set(doc.reference, finePaidPayload, SetOptions.merge())
        }

        batch.commit()
            .addOnSuccessListener {
                resetUserDocIfAllowed(uid, finesSucceeded = true)
            }
            .addOnFailureListener { fineErr ->
                isUpdatingPayment = false
                renderFineStatus()
                Toast.makeText(
                    this,
                    "Gagal update fines: ${fineErr.localizedMessage ?: "Cek Firestore Rules"}",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    private fun resetUserDocIfAllowed(uid: String, finesSucceeded: Boolean) {
        val userPayload = mapOf(
            "hasUnpaidFines" to false,
            "hasUnpaidFine" to false,
            "fineAmount" to 0L,
            "unpaidFineAmount" to 0L,
            "totalFine" to 0L,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        firestore.collection("users").document(uid)
            .set(userPayload, SetOptions.merge())
            .addOnSuccessListener {
                finishPaymentSuccess(null)
            }
            .addOnFailureListener { userErr ->
                if (finesSucceeded) {
                    finishPaymentSuccess("Denda lunas di Firestore (reset profil ditolak rules).")
                } else {
                    isUpdatingPayment = false
                    renderFineStatus()
                    Toast.makeText(
                        this,
                        "Gagal sinkron ke Firestore: ${userErr.localizedMessage ?: "Cek rules/koneksi"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
    }

    private fun finishPaymentSuccess(warning: String?) {
        isUpdatingPayment = false
        activeFineDocsMap.clear()
        borrowingFineAmount = 0L
        borrowingHasUnpaidFines = false
        userDocFineAmount = 0L
        userDocHasUnpaidFines = false
        prefs.edit().remove("cached_fine_amount").apply()
        LocalLibraryStore.clearFine(this)
        renderFineStatus(unpaid = false, amount = 0L)
        val msg = warning ?: "Status denda berhasil diperbarui menjadi lunas."
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun renderFineStatus(
        unpaid: Boolean = UserSession.hasUnpaidFines(this) ||
                activeFineDocsMap.isNotEmpty() ||
                borrowingHasUnpaidFines ||
                userDocHasUnpaidFines,
        amount: Long = max(
            LocalLibraryStore.fineAmount(this),
            prefs.getLong("cached_fine_amount", 0L)
        ),
        sampleDoc: DocumentSnapshot? = activeFineDocsMap.values.firstOrNull()
    ) {
        val currency = NumberFormat.getCurrencyInstance(Locale("id", "ID")).apply {
            maximumFractionDigits = 0
        }
        tvAmount.text = when {
            amount > 0L -> currency.format(amount)
            unpaid -> "Menunggu nominal dari Petugas"
            else -> "Rp 0"
        }

        val bookTitle = sampleDoc?.let { readString(it, "bookTitle", "title") }.orEmpty()
        val reason = sampleDoc?.let { readString(it, "reason", "note") }.orEmpty()
        val detail = listOf(bookTitle, reason).filter { it.isNotBlank() }.joinToString(" • ")

        tvStatus.text = when {
            unpaid && detail.isNotBlank() -> "Belum lunas • $detail"
            unpaid -> "Belum lunas • Akses peminjaman baru diblokir"
            else -> "Tidak ada denda aktif • Sinkron Firestore"
        }
        btnPay.isEnabled = unpaid && !isUpdatingPayment
        btnPay.alpha = if (btnPay.isEnabled) 1f else 0.5f
        btnPay.text = when {
            isUpdatingPayment -> "Menyimpan..."
            unpaid -> "Tandai Lunas"
            else -> "Tidak Ada Tagihan"
        }
    }

    private fun readString(doc: DocumentSnapshot, vararg keys: String): String {
        for (key in keys) {
            val v = doc.getString(key)?.trim().orEmpty()
            if (v.isNotEmpty()) return v
        }
        return ""
    }

    private fun readLong(doc: DocumentSnapshot, vararg keys: String): Long {
        for (key in keys) {
            when (val v = doc.get(key)) {
                is Number -> return v.toLong()
                is String -> v.trim().toLongOrNull()?.let { return it }
            }
        }
        return 0L
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}