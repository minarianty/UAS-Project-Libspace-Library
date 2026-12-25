package com.example.libspacelibrary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit

object SupabaseStorageHelper {

    private const val TAG = "SupabaseStorage"

    private const val BUCKET_PROFILE_PHOTOS = "profile-photos"
    private const val BUCKET_BOOK_COVERS = "book-covers"
    private const val BUCKET_EBOOKS = "ebooks"
    const val BUCKET_MEMBER_IDENTITIES = "member-identities"

    private const val MAX_IMAGE_BYTES = 5L * 1024L * 1024L   // 5 MB
    private const val MAX_PDF_BYTES = 45L * 1024L * 1024L    // 45 MB
    private const val COMPRESS_THRESHOLD_BYTES = 600_000L    // 600 KB
    private const val MAX_IMAGE_DIMENSION = 1280

    private val mainHandler = Handler(Looper.getMainLooper())

    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val ipv4 = all.filterIsInstance<Inet4Address>()
            return if (ipv4.isNotEmpty()) ipv4 else all
        }
    }

    private val diagnosticListenerFactory = EventListener.Factory {
        object : EventListener() {
            private var startNs = 0L

            private fun elapsedMs(): Long {
                if (startNs == 0L) return 0L
                return (System.nanoTime() - startNs) / 1_000_000L
            }

            override fun callStart(call: Call) {
                startNs = System.nanoTime()
                val url = call.request().url
                Log.w(TAG, "[${elapsedMs()}ms] callStart -> ${url.host}${url.encodedPath}")
            }

            override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
                val ips = inetAddressList.joinToString { it.hostAddress.orEmpty() }
                Log.w(TAG, "[${elapsedMs()}ms] dnsEnd $domainName -> [$ips]")
            }

            override fun connectEnd(
                call: Call,
                inetSocketAddress: InetSocketAddress,
                proxy: Proxy,
                protocol: Protocol?
            ) {
                Log.w(TAG, "[${elapsedMs()}ms] connectEnd -> $inetSocketAddress ($protocol)")
            }

            override fun requestBodyEnd(call: Call, byteCount: Long) {
                Log.w(TAG, "[${elapsedMs()}ms] requestBodyEnd -> $byteCount bytes terkirim ke buffer")
            }

            override fun responseHeadersStart(call: Call) {
                Log.w(TAG, "[${elapsedMs()}ms] responseHeadersStart")
            }

            override fun callFailed(call: Call, ioe: IOException) {
                Log.e(TAG, "[${elapsedMs()}ms] callFailed -> ${ioe::class.java.simpleName}: ${ioe.message}")
            }
        }
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .dns(ipv4FirstDns)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .retryOnConnectionFailure(false)
            .connectTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .callTimeout(150, TimeUnit.SECONDS)
            .eventListenerFactory(diagnosticListenerFactory)
            .build()
    }

    fun uploadProfilePhoto(
        context: Context,
        imageUri: Uri,
        fileName: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        uploadToBucket(
            context = context,
            bucket = BUCKET_PROFILE_PHOTOS,
            fileUri = imageUri,
            fileName = fileName,
            fallbackMimeType = "image/jpeg",
            allowedMimeTypes = setOf("image/jpeg", "image/jpg", "image/png", "image/webp"),
            maxBytes = MAX_IMAGE_BYTES,
            isImageBucket = true,
            returnObjectPathOnly = false,
            onSuccess = onSuccess,
            onError = onError
        )
    }

    fun uploadBookCover(
        context: Context,
        imageUri: Uri,
        fileName: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        uploadToBucket(
            context = context,
            bucket = BUCKET_BOOK_COVERS,
            fileUri = imageUri,
            fileName = fileName,
            fallbackMimeType = "image/jpeg",
            allowedMimeTypes = setOf("image/jpeg", "image/jpg", "image/png", "image/webp"),
            maxBytes = MAX_IMAGE_BYTES,
            isImageBucket = true,
            returnObjectPathOnly = false,
            onSuccess = onSuccess,
            onError = onError
        )
    }

    fun uploadEbookPdf(
        context: Context,
        pdfUri: Uri,
        fileName: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        uploadToBucket(
            context = context,
            bucket = BUCKET_EBOOKS,
            fileUri = pdfUri,
            fileName = fileName,
            fallbackMimeType = "application/pdf",
            allowedMimeTypes = setOf("application/pdf"),
            maxBytes = MAX_PDF_BYTES,
            isImageBucket = false,
            returnObjectPathOnly = false,
            onSuccess = onSuccess,
            onError = onError
        )
    }

    /**
     * Upload dokumen identitas ke bucket PRIVATE `member-identities`.
     * Mengembalikan object path (misal: "users/{uid}/ktm_123.jpg") untuk disimpan ke Firestore.
     */
    fun uploadMemberIdentity(
        context: Context,
        imageUri: Uri,
        fileName: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        uploadToBucket(
            context = context,
            bucket = BUCKET_MEMBER_IDENTITIES,
            fileUri = imageUri,
            fileName = fileName,
            fallbackMimeType = "image/jpeg",
            allowedMimeTypes = setOf("image/jpeg", "image/jpg", "image/png", "image/webp"),
            maxBytes = MAX_IMAGE_BYTES,
            isImageBucket = true,
            returnObjectPathOnly = true,
            onSuccess = onSuccess,
            onError = onError
        )
    }

    /**
     * Membuat Signed URL sementara untuk membuka file di bucket PRIVATE.
     * Default berlaku 1 jam (3600 detik).
     */
    fun createSignedUrl(
        bucket: String,
        objectPath: String,
        expiresInSeconds: Int = 3600,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val cleanPath = objectPath.trim().trimStart('/')
        if (cleanPath.isBlank()) {
            postError(onError, "Path dokumen kosong")
            return
        }

        Thread {
            try {
                val baseUrl = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
                val anonKey = BuildConfig.SUPABASE_ANON_KEY.trim()
                if (baseUrl.isBlank() || anonKey.isBlank()) {
                    postError(onError, "Konfigurasi Supabase belum lengkap")
                    return@Thread
                }

                val endpoint = "$baseUrl/storage/v1/object/sign/$bucket/$cleanPath"
                val jsonBody = JSONObject().put("expiresIn", expiresInSeconds).toString()

                val reqBuilder = Request.Builder()
                    .url(endpoint)
                    .addHeader("apikey", anonKey)
                    .addHeader("Content-Type", "application/json")
                    .post(jsonBody.toRequestBody("application/json".toMediaTypeOrNull()))

                if (isJwtKey(anonKey)) {
                    reqBuilder.addHeader("Authorization", "Bearer $anonKey")
                }

                client.newCall(reqBuilder.build()).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (response.isSuccessful && bodyStr.isNotBlank()) {
                        val json = JSONObject(bodyStr)
                        val signedPath = json.optString("signedURL").ifBlank { json.optString("signedUrl") }
                        if (signedPath.isNotBlank()) {
                            val fullUrl = when {
                                signedPath.startsWith("http") -> signedPath
                                signedPath.startsWith("/storage/") -> "$baseUrl$signedPath"
                                else -> "$baseUrl/storage/v1$signedPath"
                            }
                            postSuccess(onSuccess, fullUrl)
                        } else {
                            postError(onError, "Signed URL tidak ditemukan pada respons Supabase")
                        }
                    } else {
                        postError(onError, "Gagal membuat akses dokumen (${response.code})")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error createSignedUrl", e)
                postError(onError, formatErrorMessage(e))
            }
        }.start()
    }

    fun resolveImageExtension(context: Context, uri: Uri): String {
        val mime = context.contentResolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()
        return when (mime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
    }

    private fun uploadToBucket(
        context: Context,
        bucket: String,
        fileUri: Uri,
        fileName: String,
        fallbackMimeType: String,
        allowedMimeTypes: Set<String>,
        maxBytes: Long,
        isImageBucket: Boolean,
        returnObjectPathOnly: Boolean,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val appContext = context.applicationContext
        val cleanName = fileName.trim()
            .trimStart('/')
            .replace(Regex("[^a-zA-Z0-9._/-]"), "_")
            .replace(Regex("/+"), "/")
            .ifBlank { "${System.currentTimeMillis()}" }

        Thread {
            var originalTemp: File? = null
            var uploadFile: File? = null
            try {
                val baseUrl = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
                val anonKey = BuildConfig.SUPABASE_ANON_KEY.trim()
                if (baseUrl.isBlank() || anonKey.isBlank()) {
                    postError(onError, "Konfigurasi Supabase belum lengkap di local.properties")
                    return@Thread
                }

                val detectedMime = appContext.contentResolver
                    .getType(fileUri)
                    ?.lowercase(Locale.ROOT)
                    ?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                val rawMime = detectedMime ?: fallbackMimeType
                val normalizedMime = if (rawMime == "image/jpg") "image/jpeg" else rawMime

                if (normalizedMime !in allowedMimeTypes) {
                    postError(onError, "Format file tidak didukung ($normalizedMime)")
                    return@Thread
                }

                val rawTemp = copyUriToTempFile(appContext, fileUri, maxBytes)
                originalTemp = rawTemp
                if (rawTemp == null) {
                    postError(onError, "File tidak bisa dibaca dari perangkat")
                    return@Thread
                }
                if (rawTemp.length() <= 0L) {
                    postError(onError, "Ukuran file kosong")
                    return@Thread
                }

                val prepared = if (isImageBucket) {
                    compressImageIfNeeded(appContext, rawTemp, normalizedMime)
                } else {
                    rawTemp to normalizedMime
                }
                val finalFile = prepared.first
                uploadFile = finalFile
                val finalMime = prepared.second

                val uploadUrl = "$baseUrl/storage/v1/object/$bucket/$cleanName"
                val publicUrl = "$baseUrl/storage/v1/object/public/$bucket/$cleanName"
                val keyType = if (isJwtKey(anonKey)) "jwt" else "non-jwt"

                Log.w(
                    TAG,
                    "Mulai upload -> $bucket/$cleanName (${finalFile.length()} bytes, $finalMime, key=$keyType)"
                )

                val requestBuilder = Request.Builder()
                    .url(uploadUrl)
                    .addHeader("apikey", anonKey)
                    .addHeader("x-upsert", "true")
                    .addHeader("Connection", "close")
                    .post(finalFile.asRequestBody(finalMime.toMediaTypeOrNull()))

                if (isJwtKey(anonKey)) {
                    requestBuilder.addHeader("Authorization", "Bearer $anonKey")
                }

                client.newCall(requestBuilder.build()).execute().use { response ->
                    if (response.isSuccessful) {
                        val result = if (returnObjectPathOnly) cleanName else publicUrl
                        Log.w(TAG, "Upload sukses (${response.code}): $result")
                        postSuccess(onSuccess, result)
                    } else {
                        val errBody = runCatching { response.body?.string()?.take(200).orEmpty() }.getOrDefault("")
                        val detail = if (errBody.isNotBlank()) " (${response.code}: $errBody)" else " (${response.code})"
                        Log.e(TAG, "Upload gagal$detail -> $bucket/$cleanName")
                        postError(onError, "Upload gagal$detail")
                    }
                }
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "Validasi file gagal: ${e.message}")
                postError(onError, e.message ?: "Ukuran file melebihi batas")
            } catch (e: Exception) {
                Log.e(TAG, "Error upload ke $bucket/$cleanName", e)
                postError(onError, formatErrorMessage(e))
            } finally {
                runCatching { uploadFile?.delete() }
                if (originalTemp != null && originalTemp != uploadFile) {
                    runCatching { originalTemp.delete() }
                }
            }
        }.start()
    }

    private fun copyUriToTempFile(
        context: Context,
        uri: Uri,
        maxBytes: Long
    ): File? {
        val dir = File(context.cacheDir, "supabase_uploads").apply { mkdirs() }
        val outFile = File(dir, "upload_${System.nanoTime()}.tmp")
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { stream ->
                FileOutputStream(outFile).use { fos ->
                    val buffer = ByteArray(16 * 1024)
                    var totalRead = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read == -1) break
                        totalRead += read
                        if (totalRead > maxBytes) {
                            val limitMb = maxBytes / (1024L * 1024L)
                            throw IllegalArgumentException("Ukuran file maksimal $limitMb MB")
                        }
                        fos.write(buffer, 0, read)
                    }
                    fos.flush()
                }
            }
            outFile
        } catch (e: Exception) {
            runCatching { outFile.delete() }
            throw e
        }
    }

    private fun compressImageIfNeeded(
        context: Context,
        sourceFile: File,
        normalizedMime: String
    ): Pair<File, String> {
        if (sourceFile.length() <= COMPRESS_THRESHOLD_BYTES) {
            return sourceFile to normalizedMime
        }

        val dir = File(context.cacheDir, "supabase_uploads").apply { mkdirs() }
        val compressedFile = File(dir, "compressed_${System.nanoTime()}.jpg")
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return sourceFile to normalizedMime
            }

            val sampleOpts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds, MAX_IMAGE_DIMENSION, MAX_IMAGE_DIMENSION)
            }
            val decoded = BitmapFactory.decodeFile(sourceFile.absolutePath, sampleOpts)
                ?: return sourceFile to normalizedMime

            val scaled = if (decoded.width > MAX_IMAGE_DIMENSION || decoded.height > MAX_IMAGE_DIMENSION) {
                val ratio = minOf(
                    MAX_IMAGE_DIMENSION.toFloat() / decoded.width,
                    MAX_IMAGE_DIMENSION.toFloat() / decoded.height
                )
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                decoded
            }

            FileOutputStream(compressedFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 85, fos)
                fos.flush()
            }

            if (scaled !== decoded) decoded.recycle()
            scaled.recycle()

            if (compressedFile.length() in 1 until sourceFile.length()) {
                runCatching { sourceFile.delete() }
                compressedFile to "image/jpeg"
            } else {
                runCatching { compressedFile.delete() }
                sourceFile to normalizedMime
            }
        } catch (_: Exception) {
            runCatching { compressedFile.delete() }
            sourceFile to normalizedMime
        }
    }

    private fun calculateInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        var sampleSize = 1
        val halfHeight = options.outHeight / 2
        val halfWidth = options.outWidth / 2
        while ((halfHeight / sampleSize) >= reqHeight && (halfWidth / sampleSize) >= reqWidth) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun isJwtKey(key: String): Boolean {
        val parts = key.split('.')
        return parts.size == 3 && parts.all { it.isNotBlank() } && key.startsWith("eyJ")
    }

    private fun formatErrorMessage(e: Exception): String {
        val raw = e.message.orEmpty()
        return when {
            e is SocketTimeoutException ->
                "Koneksi timeout saat mengunggah (coba pindah dari Wi-Fi ke data seluler)"
            e is UnknownHostException ->
                "Server Supabase tidak terjangkau (cek koneksi internet / DNS HP)"
            e is SocketException && raw.contains("Connection reset", ignoreCase = true) ->
                "Koneksi di-reset saat mengirim berkas (coba matikan Wi-Fi & pakai data seluler)"
            e is SocketException && raw.contains("Broken pipe", ignoreCase = true) ->
                "Koneksi terputus di tengah upload (Broken pipe), coba pakai data seluler"
            e is IOException && raw.contains("PROTOCOL_ERROR", ignoreCase = true) ->
                "Koneksi terputus saat mengirim berkas (PROTOCOL_ERROR), coba ulangi"
            raw.isNotBlank() -> raw
            else -> "Terjadi kesalahan saat upload"
        }
    }

    private fun postSuccess(callback: (String) -> Unit, url: String) {
        mainHandler.post { callback(url) }
    }

    private fun postError(callback: (String) -> Unit, message: String) {
        mainHandler.post { callback(message) }
    }
}