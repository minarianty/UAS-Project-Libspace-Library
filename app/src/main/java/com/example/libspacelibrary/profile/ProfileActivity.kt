package com.example.libspacelibrary.profile

import android.app.DatePickerDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import com.example.libspacelibrary.R
import com.example.libspacelibrary.SupabaseStorageHelper
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.UserSession
import com.example.libspacelibrary.auth.FirebaseAuthRepository
import com.example.libspacelibrary.borrowing.BorrowHistoryActivity
import com.example.libspacelibrary.fines.FinesActivity
import com.example.libspacelibrary.landing_page
import com.example.libspacelibrary.membership.MembershipActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class ProfileActivity : AppCompatActivity() {

    private lateinit var tvName: TextView
    private lateinit var tvEmail: TextView
    private lateinit var tvPhone: TextView
    private lateinit var tvAddress: TextView
    private lateinit var tvBirthDate: TextView
    private lateinit var tvGender: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvInitial: TextView
    private lateinit var ivPhoto: ImageView
    private lateinit var cardProfileAvatar: View
    private lateinit var btnChangePhoto: TextView

    private lateinit var tvStatEbook: TextView
    private lateinit var tvStatPhysical: TextView
    private lateinit var tvStatDone: TextView

    private var profileData: Map<String, Any?> = emptyMap()
    private val firestore by lazy { FirebaseFirestore.getInstance() }
    private var profileListener: ListenerRegistration? = null
    private var statsListener: ListenerRegistration? = null

    private val httpClient = OkHttpClient()
    private var currentPhotoCall: Call? = null
    private var activePhotoUrl: String? = null
    private var loadedPhotoUrl: String? = null
    private var isUploadingPhoto = false

    private val pickPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            uploadSelectedPhoto(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_profile)

        initializeViews()
        setupButtons()

        UserNavigation.bindHeader(this)
        UserNavigation.bindBottom(this, "profile")

        renderProfile()
        startProfileListener()
        startStatsListener()
    }

    private fun initializeViews() {
        tvName = findViewById(R.id.tvProfileName)
        tvEmail = findViewById(R.id.tvProfileEmail)
        tvPhone = findViewById(R.id.tvProfilePhone)
        tvAddress = findViewById(R.id.tvProfileAddress)
        tvBirthDate = findViewById(R.id.tvProfileBirthDate)
        tvGender = findViewById(R.id.tvProfileGender)
        tvStatus = findViewById(R.id.tvProfileStatus)
        tvInitial = findViewById(R.id.tvProfileInitial)
        ivPhoto = findViewById(R.id.ivProfilePhoto)
        cardProfileAvatar = findViewById(R.id.cardProfileAvatar)
        btnChangePhoto = findViewById(R.id.btnChangePhoto)

        tvStatEbook = findViewById(R.id.tvStatEbook)
        tvStatPhysical = findViewById(R.id.tvStatPhysical)
        tvStatDone = findViewById(R.id.tvStatDone)
    }

    override fun onResume() {
        super.onResume()
        if (::tvName.isInitialized && profileListener == null) {
            startProfileListener()
        }
        if (::tvStatEbook.isInitialized && statsListener == null) {
            startStatsListener()
        }
    }

    override fun onDestroy() {
        profileListener?.remove()
        profileListener = null
        statsListener?.remove()
        statsListener = null
        currentPhotoCall?.cancel()
        currentPhotoCall = null
        super.onDestroy()
    }

    private fun setupButtons() {
        cardProfileAvatar.setOnClickListener { openPhotoPicker() }
        btnChangePhoto.setOnClickListener { openPhotoPicker() }

        findViewById<View>(R.id.btnEditProfile).setOnClickListener {
            showEditDialog()
        }

        findViewById<View>(R.id.btnProfileMembership).setOnClickListener {
            startActivity(Intent(this, MembershipActivity::class.java))
        }

        findViewById<View>(R.id.btnProfileFavorites).setOnClickListener {
            startActivity(Intent(this, FavoritesActivity::class.java))
        }

        findViewById<View>(R.id.btnProfileHistory).setOnClickListener {
            startActivity(Intent(this, BorrowHistoryActivity::class.java))
        }

        findViewById<View>(R.id.btnProfileFines).setOnClickListener {
            startActivity(Intent(this, FinesActivity::class.java))
        }

        findViewById<View>(R.id.btnProfileLogout).setOnClickListener {
            confirmLogout()
        }
    }

    // =========================================
    // REAL-TIME DATA PROFIL & STATUS MEMBER
    // =========================================
    private fun startProfileListener() {
        val uid = FirebaseAuthRepository.currentUser()?.uid ?: return
        profileListener?.remove()
        profileListener = firestore.collection("users")
            .document(uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null || isFinishing || isDestroyed) {
                    return@addSnapshotListener
                }
                val data = snapshot.data
                if (data != null) {
                    profileData = data
                    val name = data["name"]?.toString().orEmpty()
                    val phone = data["phone"]?.toString().orEmpty()
                    val address = data["profileAddress"]?.toString().orEmpty()
                    val birthDate = data["birthDate"]?.toString().orEmpty()
                    val gender = data["gender"]?.toString().orEmpty()
                    if (name.isNotBlank()) {
                        UserSession.updateProfile(this, name, phone, address, birthDate, gender)
                    }
                    renderProfile()
                }
            }
    }

    // =========================================
    // REAL-TIME STATISTIK PINJAMAN DARI FIRESTORE
    // =========================================
    private fun startStatsListener() {
        val uid = FirebaseAuthRepository.currentUser()?.uid ?: return
        statsListener?.remove()
        statsListener = firestore.collection("borrowings")
            .whereEqualTo("userId", uid)
            .addSnapshotListener { snapshots, _ ->
                if (snapshots == null || isFinishing || isDestroyed) return@addSnapshotListener
                var activeEbook = 0
                var activePhysical = 0
                var doneCount = 0

                for (doc in snapshots.documents) {
                    val status = doc.getString("status")?.uppercase(Locale.ROOT).orEmpty()
                    val format = doc.getString("format")?.uppercase(Locale.ROOT)
                        ?: doc.getString("type")?.uppercase(Locale.ROOT).orEmpty()

                    val isDone = status in listOf("RETURNED", "COMPLETED", "SELESAI", "DIKEMBALIKAN")
                    val isActive = status in listOf("ACTIVE", "BORROWED", "APPROVED", "DIPINJAM", "SEDANG DIPINJAM")

                    if (isDone) {
                        doneCount++
                    } else if (isActive) {
                        if (format.contains("EBOOK") || format.contains("E-BOOK") || format.contains("DIGITAL")) {
                            activeEbook++
                        } else {
                            activePhysical++
                        }
                    }
                }

                tvStatEbook.text = activeEbook.toString()
                tvStatPhysical.text = activePhysical.toString()
                tvStatDone.text = doneCount.toString()
            }
    }

    // =========================================
    // PICK & UPLOAD PROFILE PHOTO (SUPABASE)
    // =========================================
    private fun setPhotoUploading(uploading: Boolean) {
        isUploadingPhoto = uploading
        btnChangePhoto.isEnabled = !uploading
        cardProfileAvatar.isEnabled = !uploading
        btnChangePhoto.text = if (uploading) "Mengupload..." else "Ganti Foto Profil"
    }

    private fun openPhotoPicker() {
        if (isUploadingPhoto) return
        if (FirebaseAuthRepository.currentUser() == null) {
            Toast.makeText(this, "Sesi login tidak ditemukan. Silakan login kembali.", Toast.LENGTH_SHORT).show()
            return
        }
        pickPhotoLauncher.launch("image/*")
    }

    private fun uploadSelectedPhoto(imageUri: Uri) {
        val user = FirebaseAuthRepository.currentUser()
        if (user == null) {
            Toast.makeText(this, "Sesi login tidak ditemukan. Silakan login kembali.", Toast.LENGTH_SHORT).show()
            return
        }

        setPhotoUploading(true)
        val fileName = "${user.uid}.jpg"

        SupabaseStorageHelper.uploadProfilePhoto(
            context = this,
            imageUri = imageUri,
            fileName = fileName,
            onSuccess = { publicUrl ->
                val separator = if (publicUrl.contains("?")) "&" else "?"
                val versionedUrl = "${publicUrl}${separator}t=${System.currentTimeMillis()}"

                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread

                    FirebaseAuthRepository.updatePhotoUrl(
                        photoUrl = versionedUrl,
                        onSuccess = {
                            profileData = profileData.toMutableMap().apply {
                                put("photoUrl", versionedUrl)
                            }
                            loadedPhotoUrl = null
                            setPhotoUploading(false)
                            loadProfilePhoto(versionedUrl)

                            Toast.makeText(this, "Foto profil berhasil diperbarui.", Toast.LENGTH_SHORT).show()
                        },
                        onError = { exception ->
                            setPhotoUploading(false)
                            Toast.makeText(
                                this,
                                "Foto terupload, tetapi gagal menyimpan ke profil: ${exception.localizedMessage ?: "Periksa koneksi internet."}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    )
                }
            },
            onError = { message ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    setPhotoUploading(false)
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    private fun loadProfilePhoto(photoUrl: String) {
        if (photoUrl.isBlank()) {
            currentPhotoCall?.cancel()
            currentPhotoCall = null
            activePhotoUrl = null
            loadedPhotoUrl = null
            ivPhoto.setImageDrawable(null)
            ivPhoto.visibility = View.GONE
            tvInitial.visibility = View.VISIBLE
            return
        }

        if (photoUrl == loadedPhotoUrl && ivPhoto.visibility == View.VISIBLE) return
        if (photoUrl == activePhotoUrl && currentPhotoCall != null) return

        currentPhotoCall?.cancel()
        activePhotoUrl = photoUrl

        val request = runCatching {
            Request.Builder().url(photoUrl).build()
        }.getOrNull() ?: run {
            activePhotoUrl = null
            loadedPhotoUrl = null
            ivPhoto.setImageDrawable(null)
            ivPhoto.visibility = View.GONE
            tvInitial.visibility = View.VISIBLE
            return
        }

        val call = httpClient.newCall(request)
        currentPhotoCall = call

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (call.isCanceled()) return
                runOnUiThread {
                    if (isFinishing || isDestroyed || activePhotoUrl != photoUrl) return@runOnUiThread
                    currentPhotoCall = null
                    activePhotoUrl = null
                    if (loadedPhotoUrl != photoUrl) {
                        ivPhoto.setImageDrawable(null)
                        ivPhoto.visibility = View.GONE
                        tvInitial.visibility = View.VISIBLE
                    }
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val bytes = if (res.isSuccessful) runCatching { res.body?.bytes() }.getOrNull() else null
                    val targetSize = dp(120)
                    val bitmap = if (bytes != null && bytes.isNotEmpty()) decodeSampledBitmap(bytes, targetSize, targetSize) else null

                    runOnUiThread {
                        if (isFinishing || isDestroyed || activePhotoUrl != photoUrl) return@runOnUiThread
                        currentPhotoCall = null
                        activePhotoUrl = null

                        if (bitmap != null) {
                            loadedPhotoUrl = photoUrl
                            ivPhoto.setImageBitmap(bitmap)
                            ivPhoto.visibility = View.VISIBLE
                            tvInitial.visibility = View.GONE
                        } else {
                            loadedPhotoUrl = null
                            ivPhoto.setImageDrawable(null)
                            ivPhoto.visibility = View.GONE
                            tvInitial.visibility = View.VISIBLE
                        }
                    }
                }
            }
        })
    }

    private fun decodeSampledBitmap(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)

        var sampleSize = 1
        val height = boundsOptions.outHeight
        val width = boundsOptions.outWidth

        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / sampleSize) >= reqHeight && (halfWidth / sampleSize) >= reqWidth) {
                sampleSize *= 2
            }
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
    }

    private fun profileValue(key: String, fallback: String): String {
        return profileData[key]?.toString()?.takeIf { it.isNotBlank() } ?: fallback
    }

    private fun renderProfile() {
        val name = profileValue("name", UserSession.name(this))
        val email = FirebaseAuthRepository.currentUser()?.email
            ?: profileValue("email", UserSession.email(this))
        val phone = profileValue("phone", UserSession.phone(this))
        val address = profileValue("profileAddress", UserSession.profileAddress(this))
        val birthDate = profileValue("birthDate", UserSession.birthDate(this))
        val gender = profileValue("gender", UserSession.gender(this))
        val status = profileValue("membershipStatus", UserSession.membershipStatus(this))
        val photoUrl = profileValue(
            "photoUrl",
            FirebaseAuthRepository.currentUser()?.photoUrl?.toString().orEmpty()
        )

        tvName.text = name
        tvInitial.text = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "U"

        if (!isUploadingPhoto) {
            loadProfilePhoto(photoUrl)
        }

        tvEmail.text = email
        tvPhone.text = phone.ifBlank { "Belum diisi" }
        tvAddress.text = address.ifBlank { "Belum diisi" }
        tvBirthDate.text = birthDate.ifBlank { "Belum diisi" }
        tvGender.text = gender.ifBlank { "Belum diisi" }

        tvStatus.text = when (status.uppercase(Locale.ROOT)) {
            "ACTIVE" -> "Member Aktif"
            "PENDING" -> "Menunggu Verifikasi"
            "EXPIRED" -> "Member Expired"
            else -> "Non-Member"
        }
    }

    // =========================================
    // EDIT PROFILE DIALOG
    // =========================================
    private fun showEditDialog() {
        val formContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(16))
        }

        val scrollHeight = minOf(
            dp(460),
            (resources.displayMetrics.heightPixels * 0.58f).toInt()
        )

        val scrollView = ScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(
                formContainer,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                scrollHeight
            )
        }

        addLabel(formContainer, "Email Akun")
        val email = FirebaseAuthRepository.currentUser()?.email
            ?: profileValue("email", UserSession.email(this))

        val emailText = TextView(this).apply {
            text = email
            textSize = 12f
            setTextColor(getColor(R.color.on_surface))
            typeface = ResourcesCompat.getFont(this@ProfileActivity, R.font.poppins_regular)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = inputBackground()
        }
        formContainer.addView(
            emailText,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply {
                topMargin = dp(5)
            }
        )

        val emailNote = TextView(this).apply {
            text = "Email digunakan untuk login dan tidak dapat diubah dari halaman ini."
            textSize = 10f
            setTextColor(getColor(R.color.muted))
            typeface = ResourcesCompat.getFont(this@ProfileActivity, R.font.poppins_regular)
        }
        formContainer.addView(
            emailNote,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(5)
            }
        )

        val nameInput = addFormField(
            formContainer,
            "Nama Lengkap",
            "Masukkan nama lengkap",
            profileValue("name", UserSession.name(this)),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )

        val phoneInput = addFormField(
            formContainer,
            "Nomor Telepon",
            "Contoh: 081234567890",
            profileValue("phone", UserSession.phone(this)),
            InputType.TYPE_CLASS_PHONE
        )

        val addressInput = addFormField(
            formContainer,
            "Alamat Domisili",
            "Masukkan alamat lengkap",
            profileValue("profileAddress", UserSession.profileAddress(this)),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            multiline = true
        )

        val birthDateInput = addFormField(
            formContainer,
            "Tanggal Lahir",
            "Pilih tanggal lahir",
            profileValue("birthDate", UserSession.birthDate(this)),
            InputType.TYPE_NULL
        ).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            isCursorVisible = false
        }
        birthDateInput.setOnClickListener { showDatePicker(birthDateInput) }

        val genderInput = addFormField(
            formContainer,
            "Jenis Kelamin",
            "Pilih jenis kelamin",
            profileValue("gender", UserSession.gender(this)),
            InputType.TYPE_NULL
        ).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = true
            isCursorVisible = false
        }
        genderInput.setOnClickListener { showGenderPicker(genderInput) }

        val titleView = TextView(this).apply {
            text = "Edit Informasi Pribadi"
            textSize = 19f
            setTextColor(getColor(R.color.on_surface))
            typeface = ResourcesCompat.getFont(this@ProfileActivity, R.font.poppins_bold)
            setPadding(dp(24), dp(22), dp(24), dp(8))
        }

        val dialog = AlertDialog.Builder(this)
            .setCustomTitle(titleView)
            .setView(scrollView)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan", null)
            .create()

        dialog.setOnShowListener {
            val saveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            saveButton.setTextColor(getColor(R.color.primary_container))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(getColor(R.color.primary_container))

            saveButton.setOnClickListener {
                val name = nameInput.text.toString().trim()
                val phone = phoneInput.text.toString().trim()
                val address = addressInput.text.toString().trim()
                val birthDate = birthDateInput.text.toString().trim()
                val gender = genderInput.text.toString().trim()

                if (name.length < 3) {
                    nameInput.error = "Nama minimal 3 karakter"
                    nameInput.requestFocus()
                    return@setOnClickListener
                }

                val phoneDigits = phone.filter { it.isDigit() }
                if (phone.isNotBlank() && phoneDigits.length !in 9..15) {
                    phoneInput.error = "Nomor telepon harus terdiri dari 9–15 digit"
                    phoneInput.requestFocus()
                    return@setOnClickListener
                }

                saveButton.isEnabled = false
                saveButton.text = "Menyimpan..."

                FirebaseAuthRepository.updateProfile(
                    name = name,
                    phone = phone,
                    profileAddress = address,
                    birthDate = birthDate,
                    gender = gender,
                    onSuccess = {
                        UserSession.updateProfile(this, name, phone, address, birthDate, gender)
                        profileData = profileData.toMutableMap().apply {
                            put("name", name)
                            put("phone", phone)
                            put("profileAddress", address)
                            put("birthDate", birthDate)
                            put("gender", gender)
                        }
                        renderProfile()
                        Toast.makeText(this, "Informasi profil berhasil diperbarui.", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                    },
                    onError = { exception ->
                        saveButton.isEnabled = true
                        saveButton.text = "Simpan"
                        Toast.makeText(
                            this,
                            "Gagal menyimpan: ${exception.localizedMessage ?: "Periksa koneksi internet."}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
            }
        }

        dialog.show()
        dialog.window?.apply {
            val dialogWidth = minOf(resources.displayMetrics.widthPixels - dp(36), dp(440))
            setLayout(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    private fun inputBackground(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(11).toFloat()
            setColor(getColor(R.color.surface_container_lowest))
            setStroke(dp(1), getColor(R.color.border_soft))
        }
    }

    private fun addLabel(container: LinearLayout, label: String) {
        val textView = TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(getColor(R.color.on_surface))
            typeface = ResourcesCompat.getFont(this@ProfileActivity, R.font.poppins_bold)
        }
        container.addView(
            textView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            }
        )
    }

    private fun addFormField(
        container: LinearLayout,
        label: String,
        hint: String,
        value: String,
        inputType: Int,
        multiline: Boolean = false
    ): EditText {
        addLabel(container, label)
        val editText = EditText(this).apply {
            this.hint = hint
            setText(value)
            this.inputType = inputType
            textSize = 12f
            setTextColor(getColor(R.color.on_surface))
            setHintTextColor(getColor(R.color.muted))
            typeface = ResourcesCompat.getFont(this@ProfileActivity, R.font.poppins_regular)
            background = inputBackground()
            backgroundTintList = null
            includeFontPadding = false
            setPadding(dp(12), dp(12), dp(12), dp(12))

            if (multiline) {
                isSingleLine = false
                minLines = 2
                maxLines = 3
                gravity = Gravity.TOP or Gravity.START
            } else {
                isSingleLine = true
                minHeight = dp(46)
                gravity = Gravity.CENTER_VERTICAL
            }
        }
        container.addView(
            editText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (multiline) ViewGroup.LayoutParams.WRAP_CONTENT else dp(46)
            ).apply {
                topMargin = dp(5)
            }
        )
        return editText
    }

    private fun showDatePicker(target: EditText) {
        val calendar = Calendar.getInstance()
        val formatter = SimpleDateFormat("dd/MM/yyyy", Locale("id", "ID"))
        val existingDate = runCatching { formatter.parse(target.text.toString()) }.getOrNull()
        if (existingDate != null) calendar.time = existingDate

        DatePickerDialog(
            this,
            { _, year, month, day ->
                target.setText(String.format(Locale.ROOT, "%02d/%02d/%04d", day, month + 1, year))
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).apply {
            datePicker.maxDate = System.currentTimeMillis()
        }.show()
    }

    private fun showGenderPicker(target: EditText) {
        val options = arrayOf("Perempuan", "Laki-laki", "Tidak ingin menyebutkan")
        val selected = options.indexOf(target.text.toString())

        AlertDialog.Builder(this)
            .setTitle("Pilih Jenis Kelamin")
            .setSingleChoiceItems(options, selected) { dialog, which ->
                target.setText(options[which])
                dialog.dismiss()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // =========================================
    // DIALOG LOGOUT CUSTOM MATERIAL (MERAH #DC2626)
    // =========================================
    private fun confirmLogout() {
        val fontBold = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val fontRegular = ResourcesCompat.getFont(this, R.font.poppins_regular)

        val card = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = dp(4).toFloat()
            setCardBackgroundColor(getColor(R.color.surface_container_lowest))
            strokeWidth = dp(1)
            strokeColor = getColor(R.color.border_soft)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(26), dp(24), dp(22))
        }

        // Lingkaran ikon logout merah
        val iconCircle = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FEE2E2"))
            }
        }
        val iconView = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_lock_power_off)
            setColorFilter(Color.parseColor("#DC2626"))
        }
        iconCircle.addView(
            iconView,
            FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
        )
        container.addView(iconCircle, LinearLayout.LayoutParams(dp(58), dp(58)))

        val tvTitle = TextView(this).apply {
            text = "Keluar dari Akun?"
            textSize = 18f
            setTextColor(getColor(R.color.on_surface))
            typeface = fontBold
            gravity = Gravity.CENTER
        }
        container.addView(
            tvTitle,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(16)
            }
        )

        val tvMsg = TextView(this).apply {
            text = "Sesi akun LibSpace Anda akan berakhir dan Anda akan kembali ke halaman utama."
            textSize = 12.5f
            setTextColor(getColor(R.color.muted))
            typeface = fontRegular
            gravity = Gravity.CENTER
        }
        container.addView(
            tvMsg,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        )

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val btnCancel = MaterialButton(this).apply {
            text = "Batal"
            isAllCaps = false
            textSize = 12.5f
            typeface = fontBold
            setTextColor(getColor(R.color.on_surface))
            setBackgroundColor(getColor(R.color.surface_container_high))
            cornerRadius = dp(12)
        }

        val btnConfirm = MaterialButton(this).apply {
            text = "Keluar"
            isAllCaps = false
            textSize = 12.5f
            typeface = fontBold
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#DC2626"))
            cornerRadius = dp(12)
        }

        btnRow.addView(
            btnCancel,
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(6) }
        )
        btnRow.addView(
            btnConfirm,
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(6) }
        )

        container.addView(
            btnRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(22)
            }
        )

        card.addView(container)

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(card)
            .create()

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnConfirm.setOnClickListener {
            dialog.dismiss()
            FirebaseAuthRepository.logout()
            UserSession.logout(this)
            startActivity(
                Intent(this, landing_page::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
            )
            finish()
        }

        dialog.show()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}