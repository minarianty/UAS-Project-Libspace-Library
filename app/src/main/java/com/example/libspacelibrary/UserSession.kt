package com.example.libspacelibrary

import android.content.Context
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import java.util.Locale

/**
 * Akun lokal prototipe untuk menguji alur sebelum backend disambungkan.
 * Data akun hanya tersimpan di perangkat ini.
 * Belum merupakan autentikasi produksi atau sinkronisasi Firebase.
 */
object UserSession {

    private const val PREFS = "libspace_local_prototype"
    private const val KEY_ACCOUNTS = "local_accounts"
    private const val KEY_ACTIVE_EMAIL = "active_email"
    private const val KEY_LOGGED_IN = "logged_in"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

    // =========================================
    // PASSWORD HASH
    // =========================================

    private fun passwordHash(
        password: String,
        salt: String
    ): String {

        val bytes = MessageDigest.getInstance("SHA-256")
            .digest("$salt:$password".toByteArray(Charsets.UTF_8))

        return bytes.joinToString("") {
            "%02x".format(it)
        }
    }

    private fun normalized(email: String) =
        email.trim().lowercase(Locale.ROOT)

    // =========================================
    // READ ACCOUNTS
    // =========================================

    private fun readAccounts(context: Context): JSONObject {

        val p = prefs(context)

        val accounts = try {
            JSONObject(
                p.getString(KEY_ACCOUNTS, "{}") ?: "{}"
            )
        } catch (_: Exception) {
            JSONObject()
        }

        // Migrasi akun prototipe versi sebelumnya.
        val legacyEmail = p.getString("registered_email", null)

        if (accounts.length() == 0 && !legacyEmail.isNullOrBlank()) {

            val legacy = JSONObject().apply {

                put(
                    "name",
                    p.getString("registered_name", "Pengguna LibSpace")
                )

                put("email", legacyEmail)

                put(
                    "phone",
                    p.getString("registered_phone", "")
                )

                put("role", "user")

                put(
                    "salt",
                    p.getString("password_salt", "")
                )

                put(
                    "passwordHash",
                    p.getString("password_hash", "")
                )

                put(
                    "membershipStatus",
                    p.getString("membership_status", "NON_MEMBER")
                )

                put(
                    "unpaidFines",
                    p.getBoolean("unpaid_fines", false)
                )

                put("profileAddress", "")
                put("birthDate", "")
                put("gender", "")
            }

            accounts.put(normalized(legacyEmail), legacy)

            p.edit()
                .putString(KEY_ACCOUNTS, accounts.toString())
                .putString(KEY_ACTIVE_EMAIL, normalized(legacyEmail))
                .apply()
        }

        return accounts
    }

    // =========================================
    // SAVE ACCOUNTS
    // =========================================

    private fun saveAccounts(
        context: Context,
        accounts: JSONObject
    ) {

        prefs(context)
            .edit()
            .putString(KEY_ACCOUNTS, accounts.toString())
            .apply()
    }

    // =========================================
    // CURRENT ACCOUNT
    // =========================================

    private fun currentAccount(
        context: Context,
        accounts: JSONObject = readAccounts(context)
    ): JSONObject? {

        val email = prefs(context)
            .getString(KEY_ACTIVE_EMAIL, "") ?: ""

        if (email.isBlank()) return null

        return accounts.optJSONObject(normalized(email))
    }

    private fun updateCurrent(
        context: Context,
        update: (JSONObject) -> Unit
    ) {

        val accounts = readAccounts(context)

        val account = currentAccount(context, accounts) ?: return

        update(account)

        saveAccounts(context, accounts)
    }

    // =========================================
    // REGISTER
    // =========================================

    fun register(
        context: Context,
        name: String,
        email: String,
        phone: String,
        password: String
    ): Boolean {

        val normalizedEmail = normalized(email)

        val accounts = readAccounts(context)

        if (accounts.has(normalizedEmail)) return false

        val salt = UUID.randomUUID().toString()

        val account = JSONObject().apply {

            put("name", name.trim())
            put("email", email.trim())
            put("phone", phone.trim())
            put("role", "user")

            put("salt", salt)
            put("passwordHash", passwordHash(password, salt))

            put("membershipStatus", "NON_MEMBER")
            put("unpaidFines", false)

            // Informasi tambahan profil.
            put("profileAddress", "")
            put("birthDate", "")
            put("gender", "")
        }

        accounts.put(normalizedEmail, account)

        saveAccounts(context, accounts)

        prefs(context).edit()
            .putString(KEY_ACTIVE_EMAIL, normalizedEmail)
            .putBoolean(KEY_LOGGED_IN, true)
            .apply()

        return true
    }

    // =========================================
    // LOGIN
    // =========================================

    fun login(
        context: Context,
        email: String,
        password: String
    ): Boolean {

        val normalizedEmail = normalized(email)

        val account = readAccounts(context)
            .optJSONObject(normalizedEmail) ?: return false

        val salt = account.optString("salt")

        val savedHash = account.optString("passwordHash")

        val valid = savedHash.isNotBlank() &&
                savedHash == passwordHash(password, salt)

        if (valid) {

            prefs(context).edit()
                .putString(KEY_ACTIVE_EMAIL, normalizedEmail)
                .putBoolean(KEY_LOGGED_IN, true)
                .apply()
        }

        return valid
    }

    // =========================================
    // LOGIN STATUS
    // =========================================

    fun isLoggedIn(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LOGGED_IN, false)

    // =========================================
    // LOGOUT
    // =========================================

    fun logout(context: Context) {

        prefs(context)
            .edit()
            .putBoolean(KEY_LOGGED_IN, false)
            .apply()
    }

    // =========================================
    // REMEMBER EMAIL
    // =========================================

    fun rememberEmail(
        context: Context,
        email: String,
        remember: Boolean
    ) {

        prefs(context).edit()
            .putString(
                "remembered_email",
                if (remember) email.trim() else ""
            )
            .apply()
    }

    fun rememberedEmail(context: Context): String =
        prefs(context).getString("remembered_email", "") ?: ""

    // =========================================
    // RESET PASSWORD
    // =========================================

    fun resetPassword(
        context: Context,
        email: String,
        newPassword: String
    ): Boolean {

        val accounts = readAccounts(context)

        val account = accounts
            .optJSONObject(normalized(email)) ?: return false

        val salt = UUID.randomUUID().toString()

        account.put("salt", salt)

        account.put(
            "passwordHash",
            passwordHash(newPassword, salt)
        )

        saveAccounts(context, accounts)

        prefs(context).edit()
            .putBoolean(KEY_LOGGED_IN, false)
            .apply()

        return true
    }

    // =========================================
    // BASIC PROFILE INFORMATION
    // =========================================

    fun name(context: Context): String =
        currentAccount(context)
            ?.optString("name", "Pengguna LibSpace")
            ?: "Pengguna LibSpace"

    fun email(context: Context): String =
        prefs(context).getString(KEY_ACTIVE_EMAIL, "") ?: ""

    fun phone(context: Context): String =
        currentAccount(context)?.optString("phone", "") ?: ""

    fun role(context: Context): String =
        currentAccount(context)
            ?.optString("role", "user")
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.ifBlank { "user" }
            ?: "user"

    // =========================================
    // ADDITIONAL PROFILE INFORMATION
    // =========================================

    fun profileAddress(context: Context): String =
        currentAccount(context)
            ?.optString("profileAddress", "")
            ?: ""

    fun birthDate(context: Context): String =
        currentAccount(context)
            ?.optString("birthDate", "")
            ?: ""

    fun gender(context: Context): String =
        currentAccount(context)
            ?.optString("gender", "")
            ?: ""

    // =========================================
    // UPDATE PROFILE
    // =========================================

    fun updateProfile(
        context: Context,
        name: String,
        phone: String,
        addressValue: String = profileAddress(context),
        birthDateValue: String = birthDate(context),
        genderValue: String = gender(context)
    ) {

        updateCurrent(context) {

            it.put("name", name.trim())
            it.put("phone", phone.trim())

            it.put(
                "profileAddress",
                addressValue.trim()
            )

            it.put(
                "birthDate",
                birthDateValue.trim()
            )

            it.put(
                "gender",
                genderValue.trim()
            )
        }
    }

    // =========================================
    // MEMBERSHIP
    // =========================================

    fun membershipStatus(context: Context): String =
        currentAccount(context)
            ?.optString("membershipStatus", "NON_MEMBER")
            ?: "NON_MEMBER"

    fun setMembershipStatus(
        context: Context,
        status: String
    ) {

        updateCurrent(context) {
            it.put("membershipStatus", status)
        }
    }

    // =========================================
    // MEMBERSHIP APPLICATION
    // =========================================

    fun saveApplication(
        context: Context,
        name: String,
        email: String,
        phone: String,
        address: String,
        identityType: String,
        identityNumber: String
    ) {

        updateCurrent(context) { account ->

            val application = JSONObject().apply {

                put("name", name)
                put("email", email)
                put("phone", phone)
                put("address", address)

                put("identity_type", identityType)
                put("identity_number", identityNumber)
            }

            account.put("application", application)

            account.remove("applicationReference")
        }
    }

    fun applicationValue(
        context: Context,
        key: String
    ): String =

        currentAccount(context)
            ?.optJSONObject("application")
            ?.optString(key, "")
            ?: ""

    // =========================================
    // APPLICATION REFERENCE
    // =========================================

    fun applicationReference(context: Context): String {

        val account = currentAccount(context)
            ?: return "REG-LOCAL"

        var reference = account.optString(
            "applicationReference",
            ""
        )

        if (reference.isBlank()) {

            reference = "REG-${System.currentTimeMillis().toString().takeLast(7)}"

            account.put("applicationReference", reference)

            val accounts = readAccounts(context)

            accounts.put(
                normalized(email(context)),
                account
            )

            saveAccounts(context, accounts)
        }

        return reference
    }

    // =========================================
    // FINES
    // =========================================

    fun hasUnpaidFines(context: Context): Boolean =
        currentAccount(context)
            ?.optBoolean("unpaidFines", false)
            ?: false

    fun setUnpaidFines(
        context: Context,
        unpaid: Boolean
    ) {

        updateCurrent(context) {
            it.put("unpaidFines", unpaid)
        }
    }
}