package com.example.libspacelibrary.auth

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.util.Patterns
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

import com.example.libspacelibrary.R
import com.example.libspacelibrary.UserSession
import com.example.libspacelibrary.FirebaseSessionBridge
import com.example.libspacelibrary.DashboardAdminActivity
import com.example.libspacelibrary.petugas.PetugasDashboardActivity as PetugasMainActivity
import com.example.libspacelibrary.user.UserDashboardActivity

import java.util.Locale

class LoginActivity : AppCompatActivity() {

    private lateinit var etEmail: EditText
    private lateinit var etPassword: EditText
    private lateinit var passwordContainer: LinearLayout
    private lateinit var cbRemember: CheckBox
    private lateinit var btnLogin: Button
    private lateinit var btnToggle: TextView

    private var passwordVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_login)

        // =====================================
        // INITIALIZE COMPONENTS
        // =====================================

        etEmail = findViewById(R.id.etEmail)
        etPassword = findViewById(R.id.etPassword)
        passwordContainer = findViewById(R.id.passwordContainer)
        cbRemember = findViewById(R.id.cbRemember)
        btnLogin = findViewById(R.id.btnLogin)
        btnToggle = findViewById(R.id.btnTogglePassword)

        // =====================================
        // PASSWORD CONTAINER FOCUS BORDER
        // =====================================

        etPassword.setOnFocusChangeListener { _, hasFocus ->
            passwordContainer.isActivated = hasFocus
        }

        passwordContainer.setOnClickListener {
            etPassword.requestFocus()
        }

        // =====================================
        // REMEMBER EMAIL
        // =====================================

        val rememberedEmail = UserSession.rememberedEmail(this)

        etEmail.setText(rememberedEmail)
        cbRemember.isChecked = rememberedEmail.isNotBlank()

        // =====================================
        // TOGGLE PASSWORD
        // =====================================

        btnToggle.setOnClickListener {

            passwordVisible = !passwordVisible

            val currentTypeface = etPassword.typeface

            etPassword.transformationMethod =
                if (passwordVisible) {
                    HideReturnsTransformationMethod.getInstance()
                } else {
                    PasswordTransformationMethod.getInstance()
                }

            etPassword.typeface = currentTypeface

            btnToggle.text =
                if (passwordVisible) "Sembunyi" else "Lihat"

            etPassword.setSelection(
                etPassword.text?.length ?: 0
            )
        }

        // =====================================
        // FORGOT PASSWORD
        // =====================================

        findViewById<TextView>(R.id.btnForgotPassword)
            .setOnClickListener {

                showResetPasswordDialog(
                    etEmail.text.toString().trim()
                )
            }

        // =====================================
        // GO TO REGISTER
        // =====================================

        findViewById<TextView>(R.id.btnGoRegister)
            .setOnClickListener {

                startActivity(
                    Intent(this, RegisterActivity::class.java)
                )
            }

        // =====================================
        // LOGIN BUTTON
        // =====================================

        btnLogin.setOnClickListener {

            val email = etEmail.text.toString().trim()
            val password = etPassword.text.toString()

            // VALIDATE EMAIL

            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {

                etEmail.error = "Masukkan alamat email yang valid"
                etEmail.requestFocus()

                return@setOnClickListener
            }

            // VALIDATE PASSWORD

            if (password.isBlank()) {

                etPassword.error = "Kata sandi wajib diisi"
                etPassword.requestFocus()

                return@setOnClickListener
            }

            performFirebaseLogin(email, password)
        }
    }

    // =========================================
    // FIREBASE LOGIN
    // =========================================

    private fun performFirebaseLogin(
        email: String,
        password: String
    ) {

        btnLogin.isEnabled = false
        btnLogin.text = "Memeriksa akun..."

        FirebaseAuthRepository.login(

            email = email,
            password = password,

            onSuccess = { firebaseUser, profile ->

                // =================================
                // GET PROFILE FROM FIRESTORE
                // =================================

                val uid = firebaseUser.uid

                val name = profile["name"]
                    ?.toString()
                    ?.takeIf { it.isNotBlank() }
                    ?: firebaseUser.displayName
                    ?: email.substringBefore("@")

                val userEmail = firebaseUser.email ?: email

                val phone = profile["phone"]?.toString() ?: ""

                val role = profile["role"]
                    ?.toString()
                    ?.trim()
                    ?.lowercase(Locale.ROOT)
                    ?: "user"

                val membershipStatus =
                    profile["membershipStatus"]?.toString()
                        ?: "NON_MEMBER"

                val unpaidFines =
                    profile["unpaidFines"] as? Boolean ?: false

                val profileAddress =
                    profile["profileAddress"]?.toString() ?: ""

                val birthDate =
                    profile["birthDate"]?.toString() ?: ""

                val gender =
                    profile["gender"]?.toString() ?: ""

                // =================================
                // SYNCHRONIZE LOCAL SESSION
                // =================================

                FirebaseSessionBridge.activate(
                    context = this,
                    uid = uid,
                    name = name,
                    email = userEmail,
                    phone = phone,
                    role = role,
                    membershipStatus = membershipStatus,
                    unpaidFines = unpaidFines,
                    profileAddress = profileAddress,
                    birthDate = birthDate,
                    gender = gender
                )

                // SAVE REMEMBER EMAIL

                UserSession.rememberEmail(
                    this,
                    userEmail,
                    cbRemember.isChecked
                )

                Toast.makeText(
                    this,
                    "Selamat datang, $name!",
                    Toast.LENGTH_SHORT
                ).show()

                // =================================
                // ROLE-BASED DASHBOARD
                // =================================

                openDashboard(role)
            },

            onError = { exception ->

                btnLogin.isEnabled = true
                btnLogin.text = "Masuk ke Akun"

                val errorMessage = getLoginErrorMessage(exception)

                Toast.makeText(
                    this,
                    errorMessage,
                    Toast.LENGTH_LONG
                ).show()
            }
        )
    }

    // =========================================
    // ROLE NAVIGATION
    // =========================================

    private fun openDashboard(role: String) {

        val targetActivity = when (role.lowercase(Locale.ROOT)) {

            "admin" -> DashboardAdminActivity::class.java

            "petugas", "staff" -> PetugasMainActivity::class.java

            else -> UserDashboardActivity::class.java
        }

        val intent = Intent(this, targetActivity).apply {

            flags =
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }

    // =========================================
    // LOGIN ERROR MESSAGE
    // =========================================

    private fun getLoginErrorMessage(
        exception: Exception
    ): String {

        var rootCause: Throwable = exception

        while (rootCause.cause != null) {
            rootCause = rootCause.cause!!
        }

        val message = (
                rootCause.localizedMessage
                    ?: exception.localizedMessage
                    ?: ""
                )

        return when {

            message.contains("no user record", true) ||
                    message.contains("user not found", true) -> {
                "Akun tidak ditemukan. Periksa kembali email."
            }

            message.contains("password", true) ||
                    message.contains("credential", true) ||
                    message.contains("invalid login", true) -> {
                "Email atau kata sandi tidak sesuai."
            }

            message.contains("network", true) -> {
                "Koneksi internet bermasalah. Coba kembali."
            }

            message.contains("PERMISSION_DENIED", true) ||
                    message.contains("insufficient permissions", true) -> {
                "Tidak dapat membaca profil akun. Periksa izin Firestore."
            }

            else -> {
                "Login gagal: ${
                    message.ifBlank { "Terjadi kesalahan." }
                }"
            }
        }
    }

    // =========================================
    // RESET PASSWORD DIALOG
    // =========================================

    private fun showResetPasswordDialog(
        prefilledEmail: String
    ) {

        val box = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL
            setPadding(48, 12, 48, 0)
        }

        val emailInput = EditText(this).apply {

            hint = "Email akun terdaftar"

            inputType =
                InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS

            setText(prefilledEmail)
        }

        box.addView(
            emailInput,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val dialog = AlertDialog.Builder(this)

            .setTitle("Lupa Kata Sandi")

            .setMessage(
                "Masukkan email akun LibSpace. " +
                        "Kami akan mengirimkan tautan untuk mengatur ulang kata sandi."
            )

            .setView(box)

            .setNegativeButton("Batal", null)

            .setPositiveButton("Kirim Tautan", null)

            .create()

        dialog.setOnShowListener {

            val btnSend = dialog.getButton(
                AlertDialog.BUTTON_POSITIVE
            )

            btnSend.setOnClickListener {

                val email = emailInput.text.toString().trim()

                if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {

                    emailInput.error = "Masukkan email yang valid"
                    emailInput.requestFocus()

                    return@setOnClickListener
                }

                btnSend.isEnabled = false
                btnSend.text = "Mengirim..."

                // FIREBASE PASSWORD RESET

                FirebaseAuthRepository.sendPasswordResetEmail(

                    email = email,

                    onSuccess = {

                        Toast.makeText(
                            this,
                            "Tautan reset kata sandi telah dikirim. Periksa email Anda.",
                            Toast.LENGTH_LONG
                        ).show()

                        dialog.dismiss()
                    },

                    onError = { exception ->

                        btnSend.isEnabled = true
                        btnSend.text = "Kirim Tautan"

                        Toast.makeText(
                            this,
                            "Gagal mengirim email: ${
                                exception.localizedMessage
                                    ?: "Terjadi kesalahan."
                            }",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
            }
        }

        dialog.show()
    }
}