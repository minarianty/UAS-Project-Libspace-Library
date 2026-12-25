package com.example.libspacelibrary.petugas

import android.app.Activity
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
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
import com.example.libspacelibrary.FirebaseSessionBridge
import com.example.libspacelibrary.R
import com.example.libspacelibrary.SupabaseStorageHelper
import com.example.libspacelibrary.UserSession
import com.example.libspacelibrary.auth.FirebaseAuthRepository
import com.example.libspacelibrary.landing_page
import com.google.android.material.button.MaterialButton
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class PetugasProfileActivity : AppCompatActivity() {

    private lateinit var tvName: TextView
    private lateinit var tvEmail: TextView
    private lateinit var tvPhone: TextView
    private lateinit var tvAddress: TextView
    private lateinit var tvBirthDate: TextView
    private lateinit var tvGender: TextView
    private lateinit var tvRole: TextView
    private lateinit var tvInitial: TextView
    private lateinit var ivPhoto: ImageView
    private lateinit var cardProfileAvatar: View
    private lateinit var btnChangePhoto: TextView

    private var profileData: Map<String, Any?> = emptyMap()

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
        setContentView(R.layout.activity_petugas_profile)

        initializeViews()
        setupButtons()

        PetugasUi.setup(this, "Profil Petugas", "profil")
        renderProfile()
    }

    override fun onResume() {
        super.onResume()
        if (::tvName.isInitialized) {
            loadProfileFromFirebase()
        }
    }

    override fun onDestroy() {
        currentPhotoCall?.cancel()
        currentPhotoCall = null
        super.onDestroy()
    }

    private fun initializeViews() {
        tvName = findViewById(R.id.tvPetugasProfileName)
        tvEmail = findViewById(R.id.tvPetugasProfileEmail)
        tvPhone = findViewById(R.id.tvPetugasProfilePhone)
        tvAddress = findViewById(R.id.tvPetugasProfileAddress)
        tvBirthDate = findViewById(R.id.tvPetugasProfileBirthDate)
        tvGender = findViewById(R.id.tvPetugasProfileGender)
        tvRole = findViewById(R.id.tvPetugasProfileRole)
        tvInitial = findViewById(R.id.tvPetugasProfileInitial)
        ivPhoto = findViewById(R.id.ivPetugasProfilePhoto)
        cardProfileAvatar = findViewById(R.id.cardPetugasProfileAvatar)
        btnChangePhoto = findViewById(R.id.btnChangePetugasPhoto)
    }

    private fun setupButtons() {
        cardProfileAvatar.setOnClickListener {
            openPhotoPicker()
        }

        btnChangePhoto.setOnClickListener {
            openPhotoPicker()
        }

        findViewById<View>(R.id.btnEditPetugasProfile).setOnClickListener {
            showEditDialog()
        }

        findViewById<View>(R.id.btnPetugasGoDashboard).setOnClickListener {
            navigateTo(PetugasDashboardActivity::class.java)
        }

        findViewById<View>(R.id.btnPetugasGoMember).setOnClickListener {
            navigateTo(DaftarPengajuanMemberActivity::class.java)
        }

        findViewById<View>(R.id.btnPetugasGoTransaksi).setOnClickListener {
            navigateTo(TransaksiPeminjamanActivity::class.java)
        }

        findViewById<View>(R.id.btnPetugasGoDenda).setOnClickListener {
            navigateTo(PengelolaanDendaActivity::class.java)
        }

        findViewById<View>(R.id.btnPetugasLogout).setOnClickListener {
            confirmLogout()
        }
    }

    private fun setPhotoUploading(uploading: Boolean) {
        isUploadingPhoto = uploading
        btnChangePhoto.isEnabled = !uploading
        cardProfileAvatar.isEnabled = !uploading
        btnChangePhoto.text = if (uploading) "Mengupload..." else "Ganti Foto Profil"
    }

    private fun openPhotoPicker() {
        if (isUploadingPhoto) return

        if (FirebaseAuthRepository.currentUser() == null) {
            Toast.makeText(
                this,
                "Sesi login tidak ditemukan. Silakan login kembali.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        pickPhotoLauncher.launch("image/*")
    }

    private fun uploadSelectedPhoto(imageUri: Uri) {
        val user = FirebaseAuthRepository.currentUser()
        if (user == null) {
            Toast.makeText(
                this,
                "Sesi login tidak ditemukan. Silakan login kembali.",
                Toast.LENGTH_SHORT
            ).show()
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
                            if (!isFinishing && !isDestroyed) {
                                profileData = profileData.toMutableMap().apply {
                                    put("photoUrl", versionedUrl)
                                }
                                loadedPhotoUrl = null
                                setPhotoUploading(false)
                                loadProfilePhoto(versionedUrl)

                                Toast.makeText(
                                    this,
                                    "Foto profil berhasil diperbarui.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onError = { exception ->
                            if (!isFinishing && !isDestroyed) {
                                setPhotoUploading(false)
                                Toast.makeText(
                                    this,
                                    "Foto terupload, tetapi gagal menyimpan ke profil: ${
                                        exception.localizedMessage
                                            ?: "Periksa koneksi internet."
                                    }",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    )
                }
            },
            onError = { message ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    setPhotoUploading(false)
                    Toast.makeText(
                        this,
                        message,
                        Toast.LENGTH_LONG
                    ).show()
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

        if (photoUrl == loadedPhotoUrl && ivPhoto.visibility == View.VISIBLE) {
            return
        }

        if (photoUrl == activePhotoUrl && currentPhotoCall != null) {
            return
        }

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
                    if (isFinishing || isDestroyed || activePhotoUrl != photoUrl) {
                        return@runOnUiThread
                    }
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
                    val bytes = if (res.isSuccessful) {
                        runCatching { res.body?.bytes() }.getOrNull()
                    } else {
                        null
                    }

                    val targetSize = dp(120)
                    val bitmap = if (bytes != null && bytes.isNotEmpty()) {
                        decodeSampledBitmap(bytes, targetSize, targetSize)
                    } else {
                        null
                    }

                    runOnUiThread {
                        if (isFinishing || isDestroyed || activePhotoUrl != photoUrl) {
                            return@runOnUiThread
                        }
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

    private fun navigateTo(target: Class<out Activity>) {
        val intent = Intent(this, target).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
        finish()
    }

    private fun loadProfileFromFirebase() {
        val currentUser = FirebaseAuthRepository.currentUser()
        if (currentUser == null) {
            renderProfile()
            return
        }

        FirebaseAuthRepository.getCurrentProfile(
            onSuccess = { profile ->
                profileData = profile
                FirebaseSessionBridge.activate(
                    context = this,
                    uid = currentUser.uid,
                    name = profile["name"]?.toString().orEmpty(),
                    email = currentUser.email ?: profile["email"]?.toString().orEmpty(),
                    phone = profile["phone"]?.toString().orEmpty(),
                    role = profile["role"]?.toString().orEmpty(),
                    membershipStatus = profile["membershipStatus"]?.toString().orEmpty(),
                    unpaidFines = profile["unpaidFines"] as? Boolean ?: false,
                    profileAddress = profile["profileAddress"]?.toString().orEmpty(),
                    birthDate = profile["birthDate"]?.toString().orEmpty(),
                    gender = profile["gender"]?.toString().orEmpty()
                )
                renderProfile()
            },
            onError = { exception ->
                renderProfile()
                Toast.makeText(
                    this,
                    "Gagal memuat profil: ${
                        exception.localizedMessage ?: "Periksa koneksi internet."
                    }",
                    Toast.LENGTH_LONG
                ).show()
            }
        )
    }

    private fun profileValue(key: String, fallback: String): String {
        return profileData[key]
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?: fallback
    }

    private fun resolveEmail(): String {
        return FirebaseAuthRepository.currentUser()
            ?.email
            ?.takeIf { it.isNotBlank() }
            ?: profileValue("email", UserSession.email(this)).ifBlank {
                "petugas@libspace.id"
            }
    }

    private fun renderProfile() {
        val name = profileValue("name", UserSession.name(this)).ifBlank {
            "Petugas LibSpace"
        }
        val email = resolveEmail()
        val phone = profileValue("phone", UserSession.phone(this))
        val address = profileValue("profileAddress", UserSession.profileAddress(this))
        val birthDate = profileValue("birthDate", UserSession.birthDate(this))
        val gender = profileValue("gender", UserSession.gender(this))
        val rawRole = profileData["role"]?.toString()?.trim().orEmpty()
        val photoUrl = profileValue(
            "photoUrl",
            FirebaseAuthRepository.currentUser()?.photoUrl?.toString().orEmpty()
        )

        tvName.text = name
        tvInitial.text = name
            .trim()
            .firstOrNull()
            ?.uppercaseChar()
            ?.toString()
            ?: "P"

        if (!isUploadingPhoto) {
            loadProfilePhoto(photoUrl)
        }

        tvEmail.text = email
        tvPhone.text = phone.ifBlank { "Belum diisi" }
        tvAddress.text = address.ifBlank { "Belum diisi" }
        tvBirthDate.text = birthDate.ifBlank { "Belum diisi" }
        tvGender.text = gender.ifBlank { "Belum diisi" }
        tvRole.text = when (rawRole.uppercase(Locale.ROOT)) {
            "PETUGAS", "STAFF" -> "Petugas"
            "ADMIN", "ADMINISTRATOR" -> "Administrator"
            "SUPER_ADMIN", "SUPERADMIN" -> "Super Admin"
            else -> if (rawRole.isNotBlank()) rawRole else "Petugas"
        }
    }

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

        val emailText = TextView(this).apply {
            text = resolveEmail()
            textSize = 12f
            setTextColor(getColor(R.color.on_surface))
            typeface = ResourcesCompat.getFont(this@PetugasProfileActivity, R.font.poppins_regular)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = inputBackground()
        }

        formContainer.addView(
            emailText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46)
            ).apply {
                topMargin = dp(5)
            }
        )

        val emailNote = TextView(this).apply {
            text = "Email digunakan untuk login dan tidak dapat diubah dari halaman ini."
            textSize = 11f
            setTextColor(getColor(R.color.muted))
            typeface = ResourcesCompat.getFont(this@PetugasProfileActivity, R.font.poppins_regular)
        }

        formContainer.addView(
            emailNote,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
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

        birthDateInput.setOnClickListener {
            showDatePicker(birthDateInput)
        }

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

        genderInput.setOnClickListener {
            showGenderPicker(genderInput)
        }

        val titleView = TextView(this).apply {
            text = "Edit Informasi Profil"
            textSize = 19f
            setTextColor(getColor(R.color.on_surface))
            typeface = ResourcesCompat.getFont(this@PetugasProfileActivity, R.font.poppins_bold)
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
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                .setTextColor(getColor(R.color.primary_container))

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
                        UserSession.updateProfile(
                            this,
                            name,
                            phone,
                            address,
                            birthDate,
                            gender
                        )

                        profileData = profileData.toMutableMap().apply {
                            put("name", name)
                            put("phone", phone)
                            put("profileAddress", address)
                            put("birthDate", birthDate)
                            put("gender", gender)
                        }

                        renderProfile()

                        Toast.makeText(
                            this,
                            "Informasi profil berhasil diperbarui.",
                            Toast.LENGTH_SHORT
                        ).show()

                        dialog.dismiss()
                    },
                    onError = { exception ->
                        saveButton.isEnabled = true
                        saveButton.text = "Simpan"
                        Toast.makeText(
                            this,
                            "Gagal menyimpan: ${
                                exception.localizedMessage ?: "Periksa koneksi internet."
                            }",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
            }
        }

        dialog.show()

        dialog.window?.apply {
            val dialogWidth = minOf(
                resources.displayMetrics.widthPixels - dp(36),
                dp(440)
            )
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
            typeface = ResourcesCompat.getFont(this@PetugasProfileActivity, R.font.poppins_bold)
        }
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(12)
        }
        container.addView(textView, params)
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
            typeface = ResourcesCompat.getFont(this@PetugasProfileActivity, R.font.poppins_regular)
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

        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            if (multiline) ViewGroup.LayoutParams.WRAP_CONTENT else dp(46)
        ).apply {
            topMargin = dp(5)
        }
        container.addView(editText, params)
        return editText
    }

    private fun showDatePicker(target: EditText) {
        val calendar = Calendar.getInstance()
        val formatter = SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("id-ID"))
        val existingDate = runCatching {
            formatter.parse(target.text.toString())
        }.getOrNull()

        if (existingDate != null) {
            calendar.time = existingDate
        }

        DatePickerDialog(
            this,
            { _, year, month, day ->
                val selectedDate = String.format(
                    Locale.ROOT,
                    "%02d/%02d/%04d",
                    day,
                    month + 1,
                    year
                )
                target.setText(selectedDate)
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).apply {
            datePicker.maxDate = System.currentTimeMillis()
        }.show()
    }

    private fun showGenderPicker(target: EditText) {
        val options = arrayOf(
            "Perempuan",
            "Laki-laki",
            "Tidak ingin menyebutkan"
        )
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

    private fun confirmLogout() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)

        val root = FrameLayout(this).apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            clipChildren = false
            clipToPadding = false
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(26), dp(22), dp(22))
            elevation = dp(8).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(getColor(R.color.surface_container_lowest))
                setStroke(dp(1), getColor(R.color.border_soft))
            }
        }

        val iconContainer = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FEE2E2"))
                setStroke(dp(1), Color.parseColor("#FECACA"))
            }
        }

        val iconView = ImageView(this).apply {
            setImageDrawable(createLogoutIconDrawable(Color.parseColor("#DC2626")))
        }

        iconContainer.addView(
            iconView,
            FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
        )

        card.addView(
            iconContainer,
            LinearLayout.LayoutParams(dp(56), dp(56))
        )

        val titleView = TextView(this).apply {
            text = "Keluar dari akun?"
            textSize = 18f
            setTextColor(getColor(R.color.on_surface))
            typeface = ResourcesCompat.getFont(this@PetugasProfileActivity, R.font.poppins_bold)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }

        card.addView(
            titleView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
            }
        )

        val messageView = TextView(this).apply {
            text = "Anda akan kembali ke halaman utama LibSpace dan perlu masuk kembali untuk mengakses panel Petugas."
            textSize = 13f
            setTextColor(getColor(R.color.muted))
            typeface = ResourcesCompat.getFont(this@PetugasProfileActivity, R.font.poppins_regular)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setLineSpacing(dp(3).toFloat(), 1f)
        }

        card.addView(
            messageView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        )

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val btnCancel = MaterialButton(this).apply {
            text = "Batal"
            textSize = 13.5f
            isAllCaps = false
            letterSpacing = 0f
            includeFontPadding = false
            setTextColor(getColor(R.color.on_surface))
            typeface = ResourcesCompat.getFont(this@PetugasProfileActivity, R.font.poppins_bold)
            backgroundTintList = ColorStateList.valueOf(getColor(R.color.surface_container_lowest))
            strokeColor = ColorStateList.valueOf(getColor(R.color.border_soft))
            strokeWidth = dp(1)
            rippleColor = ColorStateList.valueOf(Color.parseColor("#E2E8F0"))
            cornerRadius = dp(14)
            insetTop = 0
            insetBottom = 0
            minHeight = dp(46)
            minimumHeight = dp(46)
            minWidth = 0
            minimumWidth = 0
            elevation = 0f
            stateListAnimator = null
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener {
                dialog.dismiss()
            }
        }

        val btnLogout = MaterialButton(this).apply {
            text = "Keluar"
            textSize = 13.5f
            isAllCaps = false
            letterSpacing = 0f
            includeFontPadding = false
            setTextColor(Color.WHITE)
            typeface = ResourcesCompat.getFont(this@PetugasProfileActivity, R.font.poppins_bold)
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#DC2626"))
            rippleColor = ColorStateList.valueOf(Color.parseColor("#B91C1C"))
            cornerRadius = dp(14)
            insetTop = 0
            insetBottom = 0
            minHeight = dp(46)
            minimumHeight = dp(46)
            minWidth = 0
            minimumWidth = 0
            elevation = 0f
            stateListAnimator = null
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener {
                isEnabled = false
                dialog.dismiss()
                FirebaseAuthRepository.logout()
                UserSession.logout(this@PetugasProfileActivity)
                startActivity(
                    Intent(this@PetugasProfileActivity, landing_page::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    }
                )
                finish()
            }
        }

        buttonRow.addView(
            btnCancel,
            LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginEnd = dp(6)
            }
        )

        buttonRow.addView(
            btnLogout,
            LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginStart = dp(6)
            }
        )

        card.addView(
            buttonRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(24)
            }
        )

        root.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        dialog.setContentView(root)
        dialog.show()

        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            val params = attributes
            params.dimAmount = 0.45f
            attributes = params
            val dialogWidth = minOf(
                resources.displayMetrics.widthPixels - dp(16),
                dp(392)
            )
            setLayout(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun createLogoutIconDrawable(color: Int): Drawable {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        return object : Drawable() {
            override fun draw(canvas: Canvas) {
                val width = bounds.width().toFloat()
                val height = bounds.height().toFloat()
                if (width <= 0f || height <= 0f) return

                val sx = width / 24f
                val sy = height / 24f
                val left = bounds.left.toFloat()
                val top = bounds.top.toFloat()
                paint.strokeWidth = 2.1f * minOf(sx, sy)

                val doorPath = Path().apply {
                    moveTo(left + 9.5f * sx, top + 4f * sy)
                    lineTo(left + 6.5f * sx, top + 4f * sy)
                    quadTo(left + 4f * sx, top + 4f * sy, left + 4f * sx, top + 6.5f * sy)
                    lineTo(left + 4f * sx, top + 17.5f * sy)
                    quadTo(left + 4f * sx, top + 20f * sy, left + 6.5f * sx, top + 20f * sy)
                    lineTo(left + 9.5f * sx, top + 20f * sy)
                }
                canvas.drawPath(doorPath, paint)

                val arrowPath = Path().apply {
                    moveTo(left + 9.5f * sx, top + 12f * sy)
                    lineTo(left + 20f * sx, top + 12f * sy)
                    moveTo(left + 15.5f * sx, top + 7.5f * sy)
                    lineTo(left + 20f * sx, top + 12f * sy)
                    lineTo(left + 15.5f * sx, top + 16.5f * sy)
                }
                canvas.drawPath(arrowPath, paint)
            }

            override fun setAlpha(alpha: Int) {
                paint.alpha = alpha
                invalidateSelf()
            }

            override fun setColorFilter(colorFilter: ColorFilter?) {
                paint.colorFilter = colorFilter
                invalidateSelf()
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}