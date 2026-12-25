package com.example.libspacelibrary.petugas

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.libspacelibrary.R
import com.example.libspacelibrary.SupabaseStorageHelper
import com.google.android.material.button.MaterialButton
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class DetailVerifikasiMemberActivity : AppCompatActivity() {

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }
    private var memberListener: ListenerRegistration? = null

    private lateinit var tvNamaMember: TextView
    private lateinit var tvNomorRegistrasi: TextView
    private lateinit var tvStatusVerifikasi: TextView
    private lateinit var tvNimMember: TextView
    private lateinit var tvEmailMember: TextView
    private lateinit var tvTeleponMember: TextView
    private lateinit var tvAlamatMember: TextView

    private lateinit var ivPreviewDokumen: ImageView
    private lateinit var tvPlaceholderDokumen: TextView
    private lateinit var tvNamaBerkasDokumen: TextView

    private lateinit var cbIdentitas: CheckBox
    private lateinit var cbDokumen: CheckBox
    private lateinit var cbDataLengkap: CheckBox

    private lateinit var etCatatanVerifikasi: EditText

    private var targetUserId = ""
    private var currentDocPath = ""
    private var currentDocUrl = ""
    private var lastSignedPath = ""
    private var currentNama = "Calon Member"
    private var currentRegNo = "-"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail_verifikasi_member)

        PetugasUi.setup(this, "Verifikasi Member", "member")

        initViews()
        ambilDataIntent()
        setupButtons()
        muatDetailMemberRealtime()
    }

    private fun initViews() {
        tvNamaMember = findViewById(R.id.tvNamaMember)
        tvNomorRegistrasi = findViewById(R.id.tvNomorRegistrasi)
        tvStatusVerifikasi = findViewById(R.id.tvStatusVerifikasi)
        tvNimMember = findViewById(R.id.tvNimMember)
        tvEmailMember = findViewById(R.id.tvEmailMember)
        tvTeleponMember = findViewById(R.id.tvTeleponMember)
        tvAlamatMember = findViewById(R.id.tvAlamatMember)

        ivPreviewDokumen = findViewById(R.id.ivPreviewDokumen)
        tvPlaceholderDokumen = findViewById(R.id.tvPlaceholderDokumen)
        tvNamaBerkasDokumen = findViewById(R.id.tvNamaBerkasDokumen)

        cbIdentitas = findViewById(R.id.cbIdentitas)
        cbDokumen = findViewById(R.id.cbDokumen)
        cbDataLengkap = findViewById(R.id.cbDataLengkap)

        etCatatanVerifikasi = findViewById(R.id.etCatatanVerifikasi)
    }

    private fun ambilDataIntent() {
        targetUserId = intent.getStringExtra("USER_ID")
            ?: intent.getStringExtra("user_id")
                    ?: intent.getStringExtra("REQUEST_ID")
                    ?: ""
        currentNama = intent.getStringExtra("nama_member").orEmpty().ifBlank { "Calon Member" }
        currentRegNo = intent.getStringExtra("nomor_registrasi").orEmpty().ifBlank { "-" }

        tvNamaMember.text = currentNama
        tvNomorRegistrasi.text = currentRegNo
    }

    private fun muatDetailMemberRealtime() {
        if (targetUserId.isBlank()) {
            Toast.makeText(this, "ID calon member tidak ditemukan", Toast.LENGTH_SHORT).show()
            return
        }

        memberListener?.remove()
        memberListener = db.collection("users").document(targetUserId)
            .addSnapshotListener { doc, _ ->
                if (doc == null || !doc.exists()) return@addSnapshotListener

                currentNama = doc.getString("fullName")
                    ?.takeIf { it.isNotBlank() }
                    ?: doc.getString("name")?.takeIf { it.isNotBlank() }
                            ?: currentNama

                currentRegNo = doc.getString("applicationRef")
                    ?.takeIf { it.isNotBlank() }
                    ?: doc.getString("registrationNumber")?.takeIf { it.isNotBlank() }
                            ?: "REG-${doc.id.take(6).uppercase(Locale.ROOT)}"

                val idType = doc.getString("identityType").orEmpty().trim()
                val idNum = doc.getString("identityNumber").orEmpty().trim()
                val nimField = doc.getString("nim").orEmpty().trim()
                val kategoriDisplay = when {
                    idType.isNotBlank() && idNum.isNotBlank() && idNum != "-" -> "$idType • $idNum"
                    idType.isNotBlank() -> idType
                    nimField.isNotBlank() -> nimField
                    else -> "-"
                }

                val email = doc.getString("email")?.takeIf { it.isNotBlank() } ?: "-"
                val telepon = (doc.getString("phone") ?: doc.getString("phoneNumber")).orEmpty()
                    .ifBlank { "-" }
                val alamat = (doc.getString("address") ?: doc.getString("profileAddress")).orEmpty()
                    .ifBlank { "-" }
                val catatan = doc.getString("verificationNote").orEmpty()

                val rawStatus = (doc.getString("membershipStatus")
                    ?: doc.getString("memberStatus")
                    ?: doc.getString("status")
                    ?: "pending").lowercase(Locale.ROOT)

                val photoPath = doc.getString("identityPhotoPath").orEmpty().trim()
                val directUrl = (doc.getString("identityPhotoUrl")
                    ?: doc.getString("documentUrl")
                    ?: doc.getString("ktmUrl")
                    ?: doc.getString("ktpUrl")).orEmpty().trim()

                tvNamaMember.text = currentNama
                tvNomorRegistrasi.text = currentRegNo
                tvNimMember.text = kategoriDisplay
                tvEmailMember.text = email
                tvTeleponMember.text = telepon
                tvAlamatMember.text = alamat

                if (etCatatanVerifikasi.text.isNullOrBlank() && catatan.isNotBlank()) {
                    etCatatanVerifikasi.setText(catatan)
                }

                updateStatusBadge(rawStatus)
                muatDokumenIdentitas(photoPath, directUrl)
            }
    }

    private fun updateStatusBadge(rawStatus: String) {
        when {
            rawStatus == "active" || rawStatus == "approved" || rawStatus == "aktif" || rawStatus == "disetujui" || rawStatus == "member" -> {
                tvStatusVerifikasi.text = "● DISETUJUI"
                tvStatusVerifikasi.setBackgroundResource(R.drawable.bg_pill_lime)
                tvStatusVerifikasi.setTextColor(
                    ContextCompat.getColor(this, R.color.on_tertiary_fixed_variant)
                )
            }
            rawStatus == "rejected" || rawStatus == "ditolak" -> {
                tvStatusVerifikasi.text = "● DITOLAK"
                tvStatusVerifikasi.setBackgroundResource(R.drawable.bg_pill_neutral)
                tvStatusVerifikasi.setTextColor(ContextCompat.getColor(this, R.color.error))
            }
            else -> {
                tvStatusVerifikasi.text = "● MENUNGGU VERIFIKASI"
                tvStatusVerifikasi.setBackgroundResource(R.drawable.bg_pill_lime)
                tvStatusVerifikasi.setTextColor(
                    ContextCompat.getColor(this, R.color.on_tertiary_fixed_variant)
                )
            }
        }
    }

    private fun muatDokumenIdentitas(photoPath: String, directUrl: String) {
        currentDocPath = photoPath

        if (photoPath.isNotBlank()) {
            tvNamaBerkasDokumen.text = "Berkas: ${photoPath.substringAfterLast('/')}"
            if (photoPath != lastSignedPath || currentDocUrl.isBlank()) {
                lastSignedPath = photoPath
                SupabaseStorageHelper.createSignedUrl(
                    bucket = SupabaseStorageHelper.BUCKET_MEMBER_IDENTITIES,
                    objectPath = photoPath,
                    expiresInSeconds = 3600,
                    onSuccess = { signedUrl ->
                        currentDocUrl = signedUrl
                        unduhBitmapPreview(signedUrl)
                    },
                    onError = { err ->
                        ivPreviewDokumen.visibility = View.GONE
                        tvPlaceholderDokumen.visibility = View.VISIBLE
                        tvPlaceholderDokumen.text = "Gagal memuat pratinjau: $err"
                    }
                )
            }
            return
        }

        if (directUrl.isNotBlank()) {
            currentDocUrl = directUrl
            tvNamaBerkasDokumen.text = "Berkas: Dokumen terunggah"
            unduhBitmapPreview(directUrl)
            return
        }

        currentDocUrl = ""
        lastSignedPath = ""
        ivPreviewDokumen.visibility = View.GONE
        tvPlaceholderDokumen.visibility = View.VISIBLE
        tvPlaceholderDokumen.text = "Belum ada foto dokumen diunggah."
        tvNamaBerkasDokumen.text = "Berkas: Belum ada foto dokumen diunggah."
    }

    private fun unduhBitmapPreview(url: String) {
        Thread {
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.doInput = true
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.connect()
                val bitmap = BitmapFactory.decodeStream(connection.inputStream)
                connection.disconnect()
                if (bitmap != null && !isFinishing && !isDestroyed) {
                    runOnUiThread {
                        ivPreviewDokumen.setImageBitmap(bitmap)
                        ivPreviewDokumen.visibility = View.VISIBLE
                        tvPlaceholderDokumen.visibility = View.GONE
                    }
                }
            } catch (_: Exception) {
                if (!isFinishing && !isDestroyed) {
                    runOnUiThread {
                        ivPreviewDokumen.visibility = View.GONE
                        tvPlaceholderDokumen.visibility = View.VISIBLE
                        tvPlaceholderDokumen.text = "Pratinjau tidak dapat dimuat (ketuk Lihat Dokumen)"
                    }
                }
            }
        }.start()
    }

    private fun setupButtons() {
        findViewById<MaterialButton>(R.id.btnLihatDokumen).setOnClickListener {
            val previewView = ImageView(this).apply {
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(32, 24, 32, 16)
                val drawable = ivPreviewDokumen.drawable
                if (drawable != null) setImageDrawable(drawable)
            }

            val builder = AlertDialog.Builder(this)
                .setTitle("Pratinjau Dokumen Identitas")
                .setPositiveButton("Tutup", null)

            if (ivPreviewDokumen.drawable != null) {
                builder.setView(previewView)
            } else {
                val pesan = when {
                    currentDocPath.isNotBlank() -> "Path Dokumen:\n$currentDocPath\n\nSedang menyiapkan akses pratinjau."
                    currentDocUrl.isNotBlank() -> "URL Dokumen:\n$currentDocUrl"
                    else -> "Calon member ini belum mengunggah file gambar dokumen identitas ke server."
                }
                builder.setMessage(pesan)
            }
            builder.show()
        }

        findViewById<MaterialButton>(R.id.btnSetujuiMember).setOnClickListener {
            if (!cbIdentitas.isChecked || !cbDokumen.isChecked || !cbDataLengkap.isChecked) {
                Toast.makeText(
                    this,
                    "Lengkapi semua checklist pemeriksaan terlebih dahulu",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            tampilkanDialogKonfirmasi(
                title = "Setujui Pengajuan?",
                message = "Apakah kamu yakin ingin menyetujui pendaftaran $currentNama?",
                nomorRegistrasi = currentRegNo,
                note = "Member akan mendapatkan status aktif setelah disetujui.",
                confirmText = "Setujui",
                confirmColorRes = R.color.primary_container
            ) {
                simpanStatusVerifikasi(disetujui = true)
            }
        }

        findViewById<MaterialButton>(R.id.btnTolakMember).setOnClickListener {
            val catatan = etCatatanVerifikasi.text.toString().trim()
            if (catatan.isEmpty()) {
                etCatatanVerifikasi.error = "Isi alasan penolakan terlebih dahulu"
                etCatatanVerifikasi.requestFocus()
                return@setOnClickListener
            }

            tampilkanDialogKonfirmasi(
                title = "Tolak Pengajuan?",
                message = "Apakah kamu yakin ingin menolak pendaftaran $currentNama?",
                nomorRegistrasi = currentRegNo,
                note = "Alasan penolakan: $catatan",
                confirmText = "Tolak",
                confirmColorRes = R.color.error
            ) {
                simpanStatusVerifikasi(disetujui = false)
            }
        }

        findViewById<MaterialButton>(R.id.btnKembaliPengajuan).setOnClickListener {
            finish()
        }
    }

    private fun tampilkanDialogKonfirmasi(
        title: String,
        message: String,
        nomorRegistrasi: String?,
        note: String,
        confirmText: String,
        confirmColorRes: Int,
        onConfirm: () -> Unit
    ) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val view = LayoutInflater.from(this)
            .inflate(R.layout.dialog_konfirmasi_verifikasi, null)

        val tvTitle = view.findViewById<TextView>(R.id.tvDialogTitle)
        val tvMessage = view.findViewById<TextView>(R.id.tvDialogMessage)
        val cardReg = view.findViewById<View>(R.id.cardDialogReg)
        val tvRegNumber = view.findViewById<TextView>(R.id.tvDialogRegNumber)
        val tvNote = view.findViewById<TextView>(R.id.tvDialogNote)
        val btnBatal = view.findViewById<MaterialButton>(R.id.btnDialogBatal)
        val btnConfirm = view.findViewById<MaterialButton>(R.id.btnDialogConfirm)

        tvTitle.text = title
        tvMessage.text = message
        tvNote.text = note
        btnConfirm.text = confirmText
        btnConfirm.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, confirmColorRes))

        if (nomorRegistrasi.isNullOrBlank() || nomorRegistrasi == "-") {
            cardReg.visibility = View.GONE
        } else {
            cardReg.visibility = View.VISIBLE
            tvRegNumber.text = nomorRegistrasi
        }

        btnBatal.setOnClickListener { dialog.dismiss() }
        btnConfirm.setOnClickListener {
            dialog.dismiss()
            onConfirm()
        }

        dialog.setContentView(view)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (resources.displayMetrics.widthPixels * 0.90).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        dialog.show()
    }

    private fun simpanStatusVerifikasi(disetujui: Boolean) {
        if (targetUserId.isBlank()) return

        val catatan = etCatatanVerifikasi.text.toString().trim()
        val updates = mutableMapOf<String, Any>(
            "membershipStatus" to if (disetujui) "ACTIVE" else "REJECTED",
            "memberStatus" to if (disetujui) "approved" else "rejected",
            "status" to if (disetujui) "aktif" else "ditolak",
            "isMember" to disetujui,
            "verificationNote" to catatan,
            "verifiedBy" to (auth.currentUser?.uid ?: ""),
            "verifiedAt" to Timestamp.now()
        )
        if (disetujui) {
            updates["role"] = "MEMBER"
        }

        db.collection("users").document(targetUserId)
            .update(updates)
            .addOnSuccessListener {
                Toast.makeText(
                    this,
                    if (disetujui) {
                        "Pengajuan $currentNama berhasil disetujui"
                    } else {
                        "Pengajuan $currentNama ditolak"
                    },
                    Toast.LENGTH_LONG
                ).show()
                finish()
            }
            .addOnFailureListener {
                Toast.makeText(
                    this,
                    "Gagal memperbarui status verifikasi di Firestore",
                    Toast.LENGTH_SHORT
                ).show()
            }
    }

    override fun onDestroy() {
        super.onDestroy()
        memberListener?.remove()
    }
}