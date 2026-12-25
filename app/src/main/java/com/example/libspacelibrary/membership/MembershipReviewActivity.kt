package com.example.libspacelibrary.membership

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.libspacelibrary.LocalLibraryStore
import com.example.libspacelibrary.R
import com.example.libspacelibrary.UserNavigation
import com.example.libspacelibrary.UserSession
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions

class MembershipReviewActivity : AppCompatActivity() {

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_membership_review)

        UserNavigation.bindBottom(this, "profile")
        val nameVal = UserSession.applicationValue(this, "name")
        val emailVal = UserSession.applicationValue(this, "email")
        val phoneVal = UserSession.applicationValue(this, "phone")
        val addressVal = UserSession.applicationValue(this, "address")
        val idTypeVal = UserSession.applicationValue(this, "identity_type")
        val idNumVal = UserSession.applicationValue(this, "identity_number")
        val identityPhotoPath = intent.getStringExtra("identity_photo_path").orEmpty()

        findViewById<TextView>(R.id.tvReviewName).text = nameVal
        findViewById<TextView>(R.id.tvReviewEmail).text = emailVal
        findViewById<TextView>(R.id.tvReviewPhone).text = phoneVal
        findViewById<TextView>(R.id.tvReviewAddress).text = addressVal
        findViewById<TextView>(R.id.tvReviewIdentityType).text = idTypeVal
        findViewById<TextView>(R.id.tvReviewIdentityNumber).text = idNumVal

        val btnSubmit = findViewById<Button>(R.id.btnReviewSubmit)
        findViewById<Button>(R.id.btnReviewEdit).setOnClickListener { finish() }
        btnSubmit.setOnClickListener {
            if (!findViewById<CheckBox>(R.id.cbReviewAgreement).isChecked) {
                Toast.makeText(this, "Centang pernyataan kebenaran data.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val ref = UserSession.applicationReference(this)
            val uid = auth.currentUser?.uid
            if (uid.isNullOrBlank()) {
                Toast.makeText(this, "Sesi login tidak ditemukan, silakan login ulang.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            btnSubmit.isEnabled = false
            val updates = hashMapOf<String, Any>(
                "name" to nameVal,
                "fullName" to nameVal,
                "email" to emailVal,
                "phone" to phoneVal,
                "address" to addressVal,
                "identityType" to idTypeVal,
                "identityNumber" to idNumVal,
                "applicationRef" to ref,
                "membershipStatus" to "PENDING",
                "memberStatus" to "pending",
                "status" to "pending",
                "membershipRequestedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (identityPhotoPath.isNotBlank()) {
                updates["identityPhotoPath"] = identityPhotoPath
            }

            db.collection("users").document(uid)
                .set(updates, SetOptions.merge())
                .addOnSuccessListener {
                    UserSession.setMembershipStatus(this, "PENDING")
                    LocalLibraryStore.addNotification(
                        this,
                        "Pengajuan Keanggotaan Dikirim",
                        "Pengajuan Member Anda ($ref) sudah tercatat dan menunggu verifikasi Petugas.",
                        "Keanggotaan"
                    )
                    db.collection("notifications").add(
                        hashMapOf(
                            "userId" to uid,
                            "title" to "Pengajuan Keanggotaan Dikirim",
                            "body" to "Pengajuan Member Anda ($ref) sudah tercatat dan menunggu verifikasi Petugas.",
                            "message" to "Pengajuan Member Anda ($ref) sudah tercatat dan menunggu verifikasi Petugas.",
                            "category" to "Keanggotaan",
                            "read" to false,
                            "createdAt" to System.currentTimeMillis()
                        )
                    )
                    startActivity(Intent(this, MembershipSubmittedActivity::class.java))
                    finish()
                }
                .addOnFailureListener { e ->
                    btnSubmit.isEnabled = true
                    Toast.makeText(this, "Gagal mengirim pengajuan: ${e.message}", Toast.LENGTH_SHORT).show()
                }
        }
    }
}