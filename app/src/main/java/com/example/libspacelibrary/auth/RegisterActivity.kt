package com.example.libspacelibrary.auth

import android.content.Intent
import android.os.Bundle
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.util.Patterns
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

import com.example.libspacelibrary.R
import com.example.libspacelibrary.LocalLibraryStore
import com.example.libspacelibrary.FirebaseSessionBridge
import com.example.libspacelibrary.user.UserDashboardActivity

class RegisterActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_register)

        val etName = findViewById<EditText>(R.id.etFullName)
        val etEmail = findViewById<EditText>(R.id.etEmail)
        val etPhone = findViewById<EditText>(R.id.etPhone)
        val etPassword = findViewById<EditText>(R.id.etPassword)
        val etConfirm = findViewById<EditText>(R.id.etConfirmPassword)

        val cbTerms = findViewById<CheckBox>(R.id.cbTerms)

        val btnRegister = findViewById<Button>(R.id.btnRegister)

        val originalButtonText = btnRegister.text

        // =====================================
        // TOGGLE PASSWORD
        // =====================================

        var passwordVisible = false
        var confirmVisible = false

        val btnTogglePassword =
            findViewById<TextView>(R.id.btnTogglePassword)

        val btnToggleConfirm =
            findViewById<TextView>(R.id.btnToggleConfirm)

        btnTogglePassword.setOnClickListener {

            passwordVisible = !passwordVisible

            etPassword.transformationMethod =
                if (passwordVisible) {
                    HideReturnsTransformationMethod.getInstance()
                } else {
                    PasswordTransformationMethod.getInstance()
                }

            btnTogglePassword.text =
                if (passwordVisible) "Sembunyi" else "Lihat"

            etPassword.setSelection(
                etPassword.text?.length ?: 0
            )
        }

        btnToggleConfirm.setOnClickListener {

            confirmVisible = !confirmVisible

            etConfirm.transformationMethod =
                if (confirmVisible) {
                    HideReturnsTransformationMethod.getInstance()
                } else {
                    PasswordTransformationMethod.getInstance()
                }

            btnToggleConfirm.text =
                if (confirmVisible) "Sembunyi" else "Lihat"

            etConfirm.setSelection(
                etConfirm.text?.length ?: 0
            )
        }

        // =====================================
        // GO TO LOGIN
        // =====================================

        findViewById<TextView>(R.id.btnGoLogin)
            .setOnClickListener {

                startActivity(
                    Intent(this, LoginActivity::class.java)
                )

                finish()
            }

        // =====================================
        // REGISTER BUTTON
        // =====================================

        btnRegister.setOnClickListener {

            val name = etName.text.toString().trim()
            val email = etEmail.text.toString().trim()
            val phone = etPhone.text.toString().trim()
            val password = etPassword.text.toString()
            val confirm = etConfirm.text.toString()

            // VALIDATION

            if (name.length < 3) {

                etName.error =
                    "Nama lengkap minimal 3 karakter"

                etName.requestFocus()
                return@setOnClickListener
            }

            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {

                etEmail.error =
                    "Masukkan email yang valid"

                etEmail.requestFocus()
                return@setOnClickListener
            }

            if (phone.filter { it.isDigit() }.length < 9) {

                etPhone.error =
                    "Nomor telepon belum valid"

                etPhone.requestFocus()
                return@setOnClickListener
            }

            if (password.length < 8) {

                etPassword.error =
                    "Kata sandi minimal 8 karakter"

                etPassword.requestFocus()
                return@setOnClickListener
            }

            if (password != confirm) {

                etConfirm.error =
                    "Konfirmasi kata sandi tidak sama"

                etConfirm.requestFocus()
                return@setOnClickListener
            }

            if (!cbTerms.isChecked) {

                Toast.makeText(
                    this,
                    "Setujui ketentuan LibSpace terlebih dahulu.",
                    Toast.LENGTH_SHORT
                ).show()

                return@setOnClickListener
            }

            // =================================
            // FIREBASE REGISTRATION
            // =================================

            btnRegister.isEnabled = false
            btnRegister.text = "Membuat akun..."

            FirebaseAuthRepository.register(
                name = name,
                email = email,
                phone = phone,
                password = password,

                onSuccess = { firebaseUser, profile ->

                    // Sinkronisasi sesi lokal.
                    FirebaseSessionBridge.activate(
                        context = this,
                        uid = firebaseUser.uid,
                        name = profile["name"]?.toString() ?: name,
                        email = firebaseUser.email ?: email,
                        phone = profile["phone"]?.toString() ?: phone,
                        role = profile["role"]?.toString() ?: "user",
                        membershipStatus =
                            profile["membershipStatus"]?.toString()
                                ?: "NON_MEMBER",
                        unpaidFines =
                            profile["unpaidFines"] as? Boolean
                                ?: false,
                        profileAddress =
                            profile["profileAddress"]?.toString() ?: "",
                        birthDate =
                            profile["birthDate"]?.toString() ?: "",
                        gender =
                            profile["gender"]?.toString() ?: ""
                    )

                    // Local notification.
                    LocalLibraryStore.addNotification(
                        this,
                        "Akun LibSpace Berhasil Dibuat",
                        "Selamat datang, $name. Status akun awal Anda adalah Non-Member.",
                        "Akun"
                    )

                    Toast.makeText(
                        this,
                        "Registrasi berhasil. Selamat datang di LibSpace!",
                        Toast.LENGTH_LONG
                    ).show()

                    // Open dashboard.
                    startActivity(
                        Intent(
                            this,
                            UserDashboardActivity::class.java
                        ).apply {
                            flags =
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_CLEAR_TASK
                        }
                    )

                    finish()
                },

                onError = { exception ->

                    btnRegister.isEnabled = true
                    btnRegister.text = originalButtonText

                    Toast.makeText(
                        this,
                        "Registrasi gagal: ${
                            exception.localizedMessage
                                ?: "Terjadi kesalahan."
                        }",
                        Toast.LENGTH_LONG
                    ).show()
                }
            )
        }
    }
}
