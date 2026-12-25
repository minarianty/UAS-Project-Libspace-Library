package com.example.libspacelibrary

import android.content.Context
import org.json.JSONObject
import java.util.Locale

object FirebaseSessionBridge {

    private const val PREFS = "libspace_local_prototype"
    private const val KEY_ACCOUNTS = "local_accounts"
    private const val KEY_ACTIVE_EMAIL = "active_email"
    private const val KEY_LOGGED_IN = "logged_in"

    fun activate(
        context: Context,
        uid: String,
        name: String,
        email: String,
        phone: String,
        role: String,
        membershipStatus: String,
        unpaidFines: Boolean,
        profileAddress: String,
        birthDate: String,
        gender: String
    ) {

        val normalizedEmail =
            email.trim().lowercase(Locale.ROOT)

        val normalizedRole =
            role.trim().lowercase(Locale.ROOT)
                .ifBlank { "user" }

        val normalizedMembership =
            membershipStatus.trim().uppercase(Locale.ROOT)
                .ifBlank { "NON_MEMBER" }

        val prefs = context.applicationContext
            .getSharedPreferences(
                PREFS,
                Context.MODE_PRIVATE
            )

        val accounts = try {
            JSONObject(
                prefs.getString(KEY_ACCOUNTS, "{}") ?: "{}"
            )
        } catch (_: Exception) {
            JSONObject()
        }

        val account =
            accounts.optJSONObject(normalizedEmail)
                ?: JSONObject()

        // IDENTITAS FIREBASE
        account.put("firebaseUid", uid)
        account.put("name", name.trim())
        account.put("email", normalizedEmail)
        account.put("phone", phone.trim())
        account.put("role", normalizedRole)

        // DATA FIRESTORE MENJADI SUMBER UTAMA
        // Selalu perbarui agar tidak menggunakan data lama.

        account.put(
            "membershipStatus",
            normalizedMembership
        )

        account.put(
            "unpaidFines",
            unpaidFines
        )

        account.put(
            "profileAddress",
            profileAddress.trim()
        )

        account.put(
            "birthDate",
            birthDate.trim()
        )

        account.put(
            "gender",
            gender.trim()
        )

        // SIMPAN TANPA MENGHAPUS DATA LOKAL LAINNYA
        accounts.put(normalizedEmail, account)

        prefs.edit()
            .putString(KEY_ACCOUNTS, accounts.toString())
            .putString(KEY_ACTIVE_EMAIL, normalizedEmail)
            .putBoolean(KEY_LOGGED_IN, true)
            .apply()
    }
}
