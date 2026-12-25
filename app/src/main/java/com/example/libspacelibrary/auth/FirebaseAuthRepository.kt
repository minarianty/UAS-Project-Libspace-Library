package com.example.libspacelibrary.auth

import android.net.Uri
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import java.util.Calendar
import java.util.Locale

object FirebaseAuthRepository {

    private const val USERS_COLLECTION = "users"
    private const val BOOKS_COLLECTION = "books"
    private const val EBOOKS_COLLECTION = "ebooks"
    private const val TAG = "FirebaseAuthRepository"

    data class DashboardStats(
        val totalUsers: Int = 0,
        val regularUsers: Int = 0,
        val activeMembers: Int = 0,
        val totalPetugas: Int = 0,
        val totalAdmins: Int = 0,
        val newUsersThisMonth: Int = 0,
        val totalBooks: Int = 0,
        val booksSynced: Boolean = false,
        val totalEbooks: Int = 0,
        val ebooksSynced: Boolean = false
    )

    private val auth: FirebaseAuth by lazy {
        FirebaseAuth.getInstance()
    }

    private val db: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance()
    }

    // =========================================
    // NORMALIZE ROLE
    // =========================================

    private fun normalizeRole(value: Any?): String {

        return when (
            value?.toString()?.trim()?.lowercase(Locale.ROOT)
        ) {
            "super_admin", "superadmin" -> "super_admin"
            "admin", "administrator" -> "admin"
            "petugas", "staff" -> "petugas"
            else -> "user"
        }
    }

    // =========================================
    // DEFAULT USER PROFILE
    // =========================================

    private fun defaultProfile(
        user: FirebaseUser,
        email: String
    ): HashMap<String, Any> {

        val normalizedEmail = email
            .trim()
            .ifBlank { user.email.orEmpty() }
            .lowercase(Locale.ROOT)

        val defaultName = user.displayName
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: normalizedEmail.substringBefore("@")
                .ifBlank { "Pengguna" }

        return hashMapOf(
            "uid" to user.uid,
            "name" to defaultName,
            "email" to normalizedEmail,
            "phone" to "",
            "role" to "user",
            "membershipStatus" to "NON_MEMBER",
            "unpaidFines" to false,
            "profileAddress" to "",
            "birthDate" to "",
            "gender" to "",
            "photoUrl" to ""
        )
    }

    // =========================================
    // REGISTER
    // =========================================

    fun register(
        name: String,
        email: String,
        phone: String,
        password: String,
        onSuccess: (
            FirebaseUser,
            Map<String, Any?>
        ) -> Unit,
        onError: (Exception) -> Unit
    ) {

        val normalizedEmail = email
            .trim()
            .lowercase(Locale.ROOT)

        val normalizedName = name.trim()

        auth.createUserWithEmailAndPassword(
            normalizedEmail,
            password
        )
            .addOnSuccessListener { result ->

                val user = result.user

                if (user == null) {

                    onError(
                        IllegalStateException(
                            "Data pengguna Firebase tidak ditemukan."
                        )
                    )

                    return@addOnSuccessListener
                }

                val profile = defaultProfile(
                    user,
                    normalizedEmail
                ).apply {

                    put("name", normalizedName)
                    put("phone", phone.trim())

                    put(
                        "createdAt",
                        FieldValue.serverTimestamp()
                    )

                    put(
                        "updatedAt",
                        FieldValue.serverTimestamp()
                    )
                }

                db.collection(USERS_COLLECTION)
                    .document(user.uid)
                    .set(profile)
                    .addOnSuccessListener {

                        val profileUpdate =
                            UserProfileChangeRequest.Builder()
                                .setDisplayName(normalizedName)
                                .build()

                        user.updateProfile(profileUpdate)
                            .addOnFailureListener { exception ->

                                Log.w(
                                    TAG,
                                    "Gagal sinkronisasi nama Firebase Auth.",
                                    exception
                                )
                            }

                        onSuccess(user, profile)
                    }
                    .addOnFailureListener { exception ->

                        auth.signOut()

                        onError(
                            IllegalStateException(
                                "Akun berhasil dibuat, tetapi profil gagal disimpan ke Firestore.",
                                exception
                            )
                        )
                    }
            }
            .addOnFailureListener { exception ->

                onError(exception)
            }
    }

    // =========================================
    // LOGIN
    // =========================================

    fun login(
        email: String,
        password: String,
        onSuccess: (
            FirebaseUser,
            Map<String, Any?>
        ) -> Unit,
        onError: (Exception) -> Unit
    ) {

        val normalizedEmail = email
            .trim()
            .lowercase(Locale.ROOT)

        auth.signInWithEmailAndPassword(
            normalizedEmail,
            password
        )
            .addOnSuccessListener { result ->

                val user = result.user

                if (user == null) {

                    onError(
                        IllegalStateException(
                            "Pengguna Firebase tidak ditemukan."
                        )
                    )

                    return@addOnSuccessListener
                }

                fetchOrCreateProfile(
                    user = user,
                    email = normalizedEmail,

                    onSuccess = { profile ->

                        onSuccess(user, profile)
                    },

                    onError = { exception ->

                        auth.signOut()

                        onError(exception)
                    }
                )
            }
            .addOnFailureListener { exception ->

                onError(exception)
            }
    }

    // =========================================
    // FETCH OR CREATE FIRESTORE PROFILE
    // =========================================

    private fun fetchOrCreateProfile(
        user: FirebaseUser,
        email: String,
        onSuccess: (Map<String, Any?>) -> Unit,
        onError: (Exception) -> Unit
    ) {

        val document = db.collection(USERS_COLLECTION)
            .document(user.uid)

        document.get()
            .addOnSuccessListener { snapshot ->

                // DOCUMENT BELUM ADA

                if (!snapshot.exists()) {

                    val profile = defaultProfile(
                        user,
                        email
                    ).apply {

                        put(
                            "createdAt",
                            FieldValue.serverTimestamp()
                        )

                        put(
                            "updatedAt",
                            FieldValue.serverTimestamp()
                        )
                    }

                    document.set(profile)
                        .addOnSuccessListener {

                            onSuccess(profile)
                        }
                        .addOnFailureListener { exception ->

                            Log.e(
                                TAG,
                                "Gagal membuat profil Firestore.",
                                exception
                            )

                            onError(exception)
                        }

                    return@addOnSuccessListener
                }

                // DOCUMENT SUDAH ADA

                val profile = mutableMapOf<String, Any?>()

                snapshot.data?.forEach { (key, value) ->

                    profile[key] = value
                }

                val defaults = defaultProfile(
                    user,
                    email
                )

                // Lengkapi field default di memori saja agar tidak melanggar Firestore Rules.
                defaults.forEach { (key, value) ->

                    if (!profile.containsKey(key)) {

                        profile[key] = value
                    }
                }

                // Normalisasi role di memori saja (tidak menulis ulang role ke Firestore).
                profile["role"] = normalizeRole(profile["role"])

                onSuccess(profile)
            }
            .addOnFailureListener { exception ->

                Log.e(
                    TAG,
                    "Gagal membaca profil Firestore.",
                    exception
                )

                onError(exception)
            }
    }

    // =========================================
    // GET CURRENT PROFILE
    // =========================================

    fun getCurrentProfile(
        onSuccess: (Map<String, Any?>) -> Unit,
        onError: (Exception) -> Unit
    ) {

        val user = auth.currentUser

        if (user == null) {

            onError(
                IllegalStateException(
                    "Tidak ada pengguna yang sedang login."
                )
            )

            return
        }

        val email = user.email
            ?.trim()
            ?.lowercase(Locale.ROOT)
            .orEmpty()

        fetchOrCreateProfile(
            user = user,
            email = email,
            onSuccess = onSuccess,
            onError = onError
        )
    }

    // =========================================
    // GET DASHBOARD STATS (ADMIN)
    // =========================================

    fun getDashboardStats(
        onSuccess: (DashboardStats) -> Unit,
        onError: (Exception) -> Unit
    ) {

        val user = auth.currentUser

        if (user == null) {

            onError(
                IllegalStateException(
                    "Tidak ada pengguna yang sedang login."
                )
            )

            return
        }

        db.collection(USERS_COLLECTION)
            .get()
            .addOnSuccessListener { userSnapshot ->

                var totalUsers = 0
                var regularUsers = 0
                var activeMembers = 0
                var totalPetugas = 0
                var totalAdmins = 0
                var newUsersThisMonth = 0

                val now = Calendar.getInstance()
                val currentYear = now.get(Calendar.YEAR)
                val currentMonth = now.get(Calendar.MONTH)
                val createdCal = Calendar.getInstance()

                for (doc in userSnapshot.documents) {
                    totalUsers++

                    val role = normalizeRole(doc.get("role"))
                    when (role) {
                        "petugas" -> totalPetugas++
                        "admin", "super_admin" -> totalAdmins++
                        else -> {
                            regularUsers++

                            val membershipStatus = doc.get("membershipStatus")
                                ?.toString()
                                ?.trim()
                                ?.uppercase(Locale.ROOT)
                                .orEmpty()

                            if (membershipStatus == "ACTIVE") {
                                activeMembers++
                            }

                            val createdDate = runCatching {
                                doc.getTimestamp("createdAt")?.toDate()
                            }.getOrNull()

                            if (createdDate != null) {
                                createdCal.time = createdDate
                                if (
                                    createdCal.get(Calendar.YEAR) == currentYear &&
                                    createdCal.get(Calendar.MONTH) == currentMonth
                                ) {
                                    newUsersThisMonth++
                                }
                            }
                        }
                    }
                }

                // Cek koleksi books & ebooks terpisah agar jika belum dibuat / belum dibuka di Rules,
                // statistik pengguna tetap tampil tanpa error.
                var pending = 2
                var totalBooks = 0
                var booksSynced = false
                var totalEbooks = 0
                var ebooksSynced = false

                fun finishIfReady() {
                    pending--
                    if (pending == 0) {
                        onSuccess(
                            DashboardStats(
                                totalUsers = totalUsers,
                                regularUsers = regularUsers,
                                activeMembers = activeMembers,
                                totalPetugas = totalPetugas,
                                totalAdmins = totalAdmins,
                                newUsersThisMonth = newUsersThisMonth,
                                totalBooks = totalBooks,
                                booksSynced = booksSynced,
                                totalEbooks = totalEbooks,
                                ebooksSynced = ebooksSynced
                            )
                        )
                    }
                }

                db.collection(BOOKS_COLLECTION)
                    .get()
                    .addOnSuccessListener { booksSnapshot ->
                        totalBooks = booksSnapshot.size()
                        booksSynced = true
                        finishIfReady()
                    }
                    .addOnFailureListener { exception ->
                        Log.w(
                            TAG,
                            "Koleksi books belum dapat dibaca: ${exception.localizedMessage}"
                        )
                        finishIfReady()
                    }

                db.collection(EBOOKS_COLLECTION)
                    .get()
                    .addOnSuccessListener { ebooksSnapshot ->
                        totalEbooks = ebooksSnapshot.size()
                        ebooksSynced = true
                        finishIfReady()
                    }
                    .addOnFailureListener { exception ->
                        Log.w(
                            TAG,
                            "Koleksi ebooks belum dapat dibaca: ${exception.localizedMessage}"
                        )
                        finishIfReady()
                    }
            }
            .addOnFailureListener { exception ->

                Log.e(
                    TAG,
                    "Gagal membaca statistik pengguna dari Firestore.",
                    exception
                )

                onError(exception)
            }
    }

    // =========================================
    // UPDATE USER PROFILE
    // =========================================

    fun updateProfile(
        name: String,
        phone: String,
        profileAddress: String,
        birthDate: String,
        gender: String,
        onSuccess: () -> Unit,
        onError: (Exception) -> Unit
    ) {

        val user = auth.currentUser

        if (user == null) {

            onError(
                IllegalStateException(
                    "Sesi pengguna tidak ditemukan. Silakan login kembali."
                )
            )

            return
        }

        val normalizedName = name.trim()

        // DATA PROFIL YANG AKAN DISIMPAN

        val updates = hashMapOf<String, Any>(

            "name" to normalizedName,

            "phone" to phone.trim(),

            "profileAddress" to profileAddress.trim(),

            "birthDate" to birthDate.trim(),

            "gender" to gender.trim(),

            "updatedAt" to FieldValue.serverTimestamp()
        )

        val document = db.collection(USERS_COLLECTION)
            .document(user.uid)

        Log.d(
            TAG,
            "Memulai penyimpanan profil ke Firestore."
        )

        // SIMPAN KE FIRESTORE

        document.set(
            updates,
            SetOptions.merge()
        )
            .addOnSuccessListener {

                Log.d(
                    TAG,
                    "Profil berhasil disimpan ke Firestore."
                )

                // SINKRONISASI FIREBASE AUTH
                // TIDAK MENGHAMBAT KEBERHASILAN FIRESTORE.

                val profileUpdate =
                    UserProfileChangeRequest.Builder()
                        .setDisplayName(normalizedName)
                        .build()

                user.updateProfile(profileUpdate)
                    .addOnSuccessListener {

                        Log.d(
                            TAG,
                            "Nama Firebase Authentication berhasil diperbarui."
                        )
                    }
                    .addOnFailureListener { exception ->

                        Log.w(
                            TAG,
                            "Firestore berhasil, tetapi nama Firebase Authentication gagal diperbarui.",
                            exception
                        )
                    }

                // FIRESTORE SUDAH BERHASIL.

                onSuccess()
            }
            .addOnFailureListener { exception ->

                val firestoreException =
                    exception as? FirebaseFirestoreException

                val errorCode =
                    firestoreException?.code?.name ?: "UNKNOWN"

                Log.e(
                    TAG,
                    "Gagal menyimpan profil ke Firestore. " +
                            "Kode: $errorCode. " +
                            "Pesan: ${exception.localizedMessage}",
                    exception
                )

                onError(exception)
            }
    }

    // =========================================
    // UPDATE PHOTO URL
    // =========================================

    fun updatePhotoUrl(
        photoUrl: String,
        onSuccess: () -> Unit,
        onError: (Exception) -> Unit
    ) {

        val user = auth.currentUser

        if (user == null) {

            onError(
                IllegalStateException(
                    "Sesi pengguna tidak ditemukan. Silakan login kembali."
                )
            )

            return
        }

        val normalizedUrl = photoUrl.trim()

        val updates = hashMapOf<String, Any>(
            "photoUrl" to normalizedUrl,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        val document = db.collection(USERS_COLLECTION)
            .document(user.uid)

        Log.d(
            TAG,
            "Memulai penyimpanan foto profil ke Firestore."
        )

        document.set(
            updates,
            SetOptions.merge()
        )
            .addOnSuccessListener {

                Log.d(
                    TAG,
                    "URL foto profil berhasil disimpan ke Firestore."
                )

                if (normalizedUrl.isNotBlank()) {

                    val profileUpdate =
                        UserProfileChangeRequest.Builder()
                            .setPhotoUri(Uri.parse(normalizedUrl))
                            .build()

                    user.updateProfile(profileUpdate)
                        .addOnSuccessListener {

                            Log.d(
                                TAG,
                                "Foto profil Firebase Authentication berhasil diperbarui."
                            )
                        }
                        .addOnFailureListener { exception ->

                            Log.w(
                                TAG,
                                "Firestore berhasil, tetapi foto profil Firebase Authentication gagal diperbarui.",
                                exception
                            )
                        }
                }

                onSuccess()
            }
            .addOnFailureListener { exception ->

                val firestoreException =
                    exception as? FirebaseFirestoreException

                val errorCode =
                    firestoreException?.code?.name ?: "UNKNOWN"

                Log.e(
                    TAG,
                    "Gagal menyimpan URL foto profil ke Firestore. " +
                            "Kode: $errorCode. " +
                            "Pesan: ${exception.localizedMessage}",
                    exception
                )

                onError(exception)
            }
    }

    // =========================================
    // PASSWORD RESET
    // =========================================

    fun sendPasswordResetEmail(
        email: String,
        onSuccess: () -> Unit,
        onError: (Exception) -> Unit
    ) {

        val normalizedEmail = email
            .trim()
            .lowercase(Locale.ROOT)

        auth.sendPasswordResetEmail(normalizedEmail)
            .addOnSuccessListener {

                onSuccess()
            }
            .addOnFailureListener { exception ->

                onError(exception)
            }
    }

    // =========================================
    // LOGOUT
    // =========================================

    fun logout() {

        auth.signOut()
    }

    // =========================================
    // CURRENT USER
    // =========================================

    fun currentUser(): FirebaseUser? {

        return auth.currentUser
    }

    // =========================================
    // LOGIN STATUS
    // =========================================

    fun isLoggedIn(): Boolean {

        return auth.currentUser != null
    }
}