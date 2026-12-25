package com.example.libspacelibrary.membership

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.libspacelibrary.R
import com.example.libspacelibrary.SupabaseStorageHelper
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.UserSession
import com.google.firebase.auth.FirebaseAuth
import java.util.Locale

class MembershipApplicationActivity : AppCompatActivity() {

    private var selectedIdentityUri: Uri? = null
    private lateinit var ivPreview: ImageView
    private lateinit var tvFileStatus: TextView
    private lateinit var btnPick: Button
    private lateinit var btnNext: Button

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedIdentityUri = uri
            ivPreview.setImageURI(uri)
            ivPreview.visibility = View.VISIBLE
            tvFileStatus.text = "Foto siap diunggah ke penyimpanan terproteksi"
            btnPick.text = "Ganti Foto Identitas"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_membership_application)

        UserNavigation.bindBottom(this, "profile")
        val name = findViewById<EditText>(R.id.etApplicationName)
        val email = findViewById<EditText>(R.id.etApplicationEmail)
        val phone = findViewById<EditText>(R.id.etApplicationPhone)
        val address = findViewById<EditText>(R.id.etApplicationAddress)
        val tvIdentityLabel = findViewById<TextView?>(R.id.tvIdentityNumberLabel)
        val identityNumber = findViewById<EditText>(R.id.etIdentityNumber)
        val identityType = findViewById<RadioGroup>(R.id.rgIdentityType)
        val terms = findViewById<CheckBox>(R.id.cbApplicationTerms)

        ivPreview = findViewById(R.id.ivIdentityPreview)
        tvFileStatus = findViewById(R.id.tvIdentityFileStatus)
        btnPick = findViewById(R.id.btnPickIdentity)
        btnNext = findViewById(R.id.btnApplicationNext)

        name.setText(UserSession.name(this))
        email.setText(UserSession.email(this))
        phone.setText(UserSession.phone(this))

        fun applyIdentityFieldState(checkedId: Int) {
            identityNumber.error = null
            val showNumberField = checkedId == R.id.rbKtp
            tvIdentityLabel?.visibility = if (showNumberField) View.VISIBLE else View.GONE
            identityNumber.visibility = if (showNumberField) View.VISIBLE else View.GONE
            if (showNumberField) {
                tvIdentityLabel?.text = "Nomor Identitas (NIK)"
                identityNumber.hint = "Masukkan NIK (wajib)"
            } else {
                identityNumber.text.clear()
            }
        }

        applyIdentityFieldState(identityType.checkedRadioButtonId)
        identityType.setOnCheckedChangeListener { _, checkedId ->
            applyIdentityFieldState(checkedId)
        }

        btnPick.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        findViewById<Button>(R.id.btnApplicationBack).setOnClickListener { finish() }

        btnNext.setOnClickListener {
            val fullName = name.text.toString().trim()
            val emailText = email.text.toString().trim()
            val phoneText = phone.text.toString().trim()
            val addressText = address.text.toString().trim()
            val identityText = identityNumber.text.toString().trim()
            val checkedTypeId = identityType.checkedRadioButtonId

            if (fullName.isBlank()) { name.error = "Nama lengkap wajib diisi"; return@setOnClickListener }
            if (emailText.isBlank()) { email.error = "Email wajib diisi"; return@setOnClickListener }
            if (phoneText.filter { it.isDigit() }.length < 9) { phone.error = "Nomor telepon belum valid"; return@setOnClickListener }
            if (addressText.isBlank()) { address.error = "Alamat wajib diisi"; return@setOnClickListener }
            if (checkedTypeId == -1) {
                Toast.makeText(this, "Pilih jenis kartu identitas.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (checkedTypeId == R.id.rbKtp && identityText.isBlank()) {
                identityNumber.error = "NIK wajib diisi untuk KTP"
                return@setOnClickListener
            }
            val uri = selectedIdentityUri
            if (uri == null) {
                Toast.makeText(this, "Wajib unggah foto kartu identitas.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!terms.isChecked) {
                Toast.makeText(this, "Setujui ketentuan keanggotaan terlebih dahulu.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val type = when (checkedTypeId) {
                R.id.rbKtm -> "KTM"
                R.id.rbKtp -> "KTP"
                else -> "Pelajar"
            }
            val savedIdentityNumber = if (checkedTypeId == R.id.rbKtp) identityText else "-"

            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: "guest"
            val ext = SupabaseStorageHelper.resolveImageExtension(this, uri)
            val objectPath = "users/$uid/${type.lowercase(Locale.ROOT)}_${System.currentTimeMillis()}.$ext"

            btnNext.isEnabled = false
            btnNext.text = "Mengunggah Dokumen..."

            SupabaseStorageHelper.uploadMemberIdentity(
                context = this,
                imageUri = uri,
                fileName = objectPath,
                onSuccess = { savedPath ->
                    btnNext.isEnabled = true
                    btnNext.text = "Lanjut ke Tinjauan Data"
                    UserSession.saveApplication(
                        this,
                        fullName,
                        emailText,
                        phoneText,
                        addressText,
                        type,
                        savedIdentityNumber
                    )
                    val intent = Intent(this, MembershipReviewActivity::class.java).apply {
                        putExtra("identity_photo_path", savedPath)
                    }
                    startActivity(intent)
                },
                onError = { err ->
                    btnNext.isEnabled = true
                    btnNext.text = "Lanjut ke Tinjauan Data"
                    Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                }
            )
        }
    }
}