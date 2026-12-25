package com.example.libspacelibrary.reader

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.libspacelibrary.LocalLibraryStore
import com.example.libspacelibrary.R
import com.google.android.material.button.MaterialButton
import com.google.firebase.firestore.FirebaseFirestore
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.Locale

class EbookReaderActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_TITLE = "reader_title"
        const val EXTRA_BOOK_ID = "reader_book_id"
        const val EXTRA_PDF_URL = "reader_pdf_url"
        private const val REQUEST_PDF = 401
    }

    private var bookId = ""
    private var bookTitle = ""
    private var pageIndex = 0
    private var fileDescriptor: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null

    private val firestore by lazy { FirebaseFirestore.getInstance() }
    private val httpClient = OkHttpClient()
    private var downloadCall: Call? = null

    private lateinit var root: View
    private lateinit var tvContent: TextView
    private lateinit var ivPage: ImageView
    private lateinit var cardPdfContainer: View
    private lateinit var tvPage: TextView
    private lateinit var progressPdfLoading: ProgressBar
    private lateinit var btnOpenPdf: MaterialButton
    private lateinit var btnPrev: MaterialButton
    private lateinit var btnNext: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ebook_reader)

        root = findViewById(R.id.readerRoot)
        tvContent = findViewById(R.id.tvReaderContent)
        ivPage = findViewById(R.id.ivPdfPage)
        cardPdfContainer = findViewById(R.id.cardPdfContainer)
        tvPage = findViewById(R.id.tvReaderPage)
        progressPdfLoading = findViewById(R.id.progressPdfLoading)
        btnOpenPdf = findViewById(R.id.btnReaderOpenPdf)
        btnPrev = findViewById(R.id.btnReaderPrevPage)
        btnNext = findViewById(R.id.btnReaderNextPage)

        bookId = intent.getStringExtra(EXTRA_BOOK_ID).orEmpty()
        bookTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val directPdfUrl = intent.getStringExtra(EXTRA_PDF_URL).orEmpty()

        findViewById<TextView>(R.id.tvReaderTitle).text =
            bookTitle.ifBlank { "Pembaca E-book" }

        findViewById<MaterialButton>(R.id.btnReaderBack).setOnClickListener { finish() }
        btnOpenPdf.setOnClickListener { choosePdf() }
        btnPrev.setOnClickListener { showPage(pageIndex - 1) }
        btnNext.setOnClickListener { showPage(pageIndex + 1) }
        btnPrev.isEnabled = false
        btnNext.isEnabled = false

        findViewById<MaterialButton>(R.id.btnReaderBookmark).setOnClickListener {
            LocalLibraryStore.saveBookmarkPage(this, bookId.ifBlank { bookTitle }, pageIndex)
            Toast.makeText(this, "Penanda disimpan di halaman ${pageIndex + 1}.", Toast.LENGTH_SHORT).show()
        }

        findViewById<MaterialButton>(R.id.btnReaderTheme).setOnClickListener {
            val night = root.tag == "night"
            if (night) {
                root.setBackgroundColor(getColor(R.color.surface))
                tvContent.setTextColor(getColor(R.color.muted))
                root.tag = "day"
            } else {
                root.setBackgroundColor(Color.parseColor("#0F172A"))
                tvContent.setTextColor(Color.parseColor("#E2E8F0"))
                root.tag = "night"
            }
        }

        if (directPdfUrl.isNotBlank()) {
            loadPdfFromUrl(directPdfUrl)
        } else {
            resolvePdfUrlFromFirestore()
        }
    }

    private fun resolvePdfUrlFromFirestore() {
        setLoading(true, "Mencari file E-book di database...")

        // 1. Cek langsung dokumen di koleksi books
        if (bookId.isNotBlank()) {
            firestore.collection("books").document(bookId).get()
                .addOnSuccessListener { doc ->
                    val url = extractPdfUrl(doc)
                    if (url.isNotBlank()) {
                        loadPdfFromUrl(url)
                    } else {
                        // 2. Cek dokumen di koleksi ebooks berdasarkan docId
                        firestore.collection("ebooks").document(bookId).get()
                            .addOnSuccessListener { eDoc ->
                                val eUrl = extractPdfUrl(eDoc)
                                if (eUrl.isNotBlank()) {
                                    loadPdfFromUrl(eUrl)
                                } else {
                                    searchPdfByTitleOrLocalFallback()
                                }
                            }
                            .addOnFailureListener { searchPdfByTitleOrLocalFallback() }
                    }
                }
                .addOnFailureListener { searchPdfByTitleOrLocalFallback() }
        } else {
            searchPdfByTitleOrLocalFallback()
        }
    }

    private fun searchPdfByTitleOrLocalFallback() {
        val targetTitle = bookTitle.trim().lowercase(Locale.ROOT)
        if (targetTitle.isBlank()) {
            fallbackToLocalOrManual("URL PDF tidak ditemukan di database.")
            return
        }

        firestore.collection("ebooks").get()
            .addOnSuccessListener { snap ->
                val matchedUrl = snap.documents.firstOrNull { doc ->
                    val t = (doc.getString("title") ?: doc.getString("judul")).orEmpty()
                        .trim().lowercase(Locale.ROOT)
                    t == targetTitle
                }?.let { extractPdfUrl(it) }.orEmpty()

                if (matchedUrl.isNotBlank()) {
                    loadPdfFromUrl(matchedUrl)
                } else {
                    firestore.collection("books").get()
                        .addOnSuccessListener { bSnap ->
                            val bUrl = bSnap.documents.firstOrNull { doc ->
                                val t = (doc.getString("title") ?: doc.getString("judul")).orEmpty()
                                    .trim().lowercase(Locale.ROOT)
                                t == targetTitle
                            }?.let { extractPdfUrl(it) }.orEmpty()

                            if (bUrl.isNotBlank()) {
                                loadPdfFromUrl(bUrl)
                            } else {
                                fallbackToLocalOrManual("File PDF untuk buku ini belum diunggah di database.")
                            }
                        }
                        .addOnFailureListener {
                            fallbackToLocalOrManual("Gagal terhubung ke database.")
                        }
                }
            }
            .addOnFailureListener {
                fallbackToLocalOrManual("Gagal mengambil data E-book dari server.")
            }
    }

    private fun extractPdfUrl(doc: com.google.firebase.firestore.DocumentSnapshot): String {
        val candidates = listOf("pdfUrl", "ebookUrl", "fileUrl", "pdf_url", "ebook_url", "url")
        for (key in candidates) {
            val value = doc.getString(key)?.trim().orEmpty()
            if (value.startsWith("http://", ignoreCase = true) ||
                value.startsWith("https://", ignoreCase = true)
            ) {
                return value
            }
        }
        return ""
    }

    private fun loadPdfFromUrl(url: String) {
        val cacheKey = (bookId.ifBlank { bookTitle }).replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val cachedFile = File(cacheDir, "ebook_$cacheKey.pdf")

        if (cachedFile.exists() && cachedFile.length() > 1024L) {
            openPdfFile(cachedFile, LocalLibraryStore.bookmarkPage(this, bookId.ifBlank { bookTitle }))
            return
        }

        setLoading(true, "Mengunduh PDF E-book...")
        val request = runCatching { Request.Builder().url(url).build() }.getOrNull()
        if (request == null) {
            fallbackToLocalOrManual("URL PDF tidak valid.")
            return
        }

        downloadCall?.cancel()
        downloadCall = httpClient.newCall(request)
        downloadCall?.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    fallbackToLocalOrManual("Gagal mengunduh PDF: ${e.localizedMessage}")
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    if (!res.isSuccessful) {
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            fallbackToLocalOrManual("Server PDF menolak akses (HTTP ${res.code}).")
                        }
                        return
                    }
                    val bytes = res.body?.bytes()
                    if (bytes == null || bytes.isEmpty()) {
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            fallbackToLocalOrManual("File PDF kosong.")
                        }
                        return
                    }
                    runCatching {
                        cachedFile.writeBytes(bytes)
                    }.onSuccess {
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            openPdfFile(cachedFile, LocalLibraryStore.bookmarkPage(this@EbookReaderActivity, bookId.ifBlank { bookTitle }))
                        }
                    }.onFailure { err ->
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            fallbackToLocalOrManual("Gagal menyimpan cache PDF: ${err.localizedMessage}")
                        }
                    }
                }
            }
        })
    }

    private fun openPdfFile(file: File, startPage: Int) {
        try {
            closePdf()
            fileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            pdfRenderer = PdfRenderer(fileDescriptor!!)
            val pageCount = pdfRenderer?.pageCount ?: 0
            if (pageCount == 0) throw IllegalStateException("PDF tidak memiliki halaman.")
            setLoading(false, "")
            btnOpenPdf.visibility = View.GONE
            cardPdfContainer.visibility = View.VISIBLE
            tvContent.visibility = View.GONE
            showPage(startPage.coerceIn(0, pageCount - 1))
        } catch (e: Exception) {
            fallbackToLocalOrManual("File PDF tidak dapat dibuka: ${e.localizedMessage}")
        }
    }

    private fun fallbackToLocalOrManual(message: String) {
        val savedUri = LocalLibraryStore.pdfUri(this, bookId)
        if (!savedUri.isNullOrBlank()) {
            try {
                openPdfUri(Uri.parse(savedUri), LocalLibraryStore.bookmarkPage(this, bookId))
                return
            } catch (_: Exception) {
                closePdf()
            }
        }
        setLoading(false, "PDF belum tersedia")
        cardPdfContainer.visibility = View.GONE
        tvContent.visibility = View.VISIBLE
        tvContent.text = "$message\n\nKamu tetap dapat memilih file PDF dari perangkat jika diperlukan."
        btnOpenPdf.visibility = View.VISIBLE
    }

    private fun setLoading(loading: Boolean, statusText: String) {
        progressPdfLoading.visibility = if (loading) View.VISIBLE else View.GONE
        if (statusText.isNotBlank()) tvPage.text = statusText
        if (loading) {
            cardPdfContainer.visibility = View.GONE
            tvContent.visibility = View.VISIBLE
            tvContent.text = statusText
            btnOpenPdf.visibility = View.GONE
        }
    }

    private fun choosePdf() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_PDF)
    }

    @Deprecated("Deprecated in Android API; retained for compatibility with the current project.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PDF && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {}
            LocalLibraryStore.savePdfUri(this, bookId, uri.toString())
            try {
                openPdfUri(uri, LocalLibraryStore.bookmarkPage(this, bookId))
            } catch (error: Exception) {
                fallbackToLocalOrManual(error.message ?: "File PDF tidak dapat dibuka.")
            }
        }
    }

    private fun openPdfUri(uri: Uri, startPage: Int) {
        closePdf()
        fileDescriptor = contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("File PDF tidak dapat dibuka.")
        pdfRenderer = PdfRenderer(fileDescriptor!!)
        val pageCount = pdfRenderer?.pageCount ?: 0
        if (pageCount == 0) throw IllegalStateException("PDF tidak memiliki halaman.")
        setLoading(false, "")
        btnOpenPdf.visibility = View.GONE
        cardPdfContainer.visibility = View.VISIBLE
        tvContent.visibility = View.GONE
        showPage(startPage.coerceIn(0, pageCount - 1))
    }

    private fun showPage(index: Int) {
        val renderer = pdfRenderer ?: return
        if (index !in 0 until renderer.pageCount) return

        val page = renderer.openPage(index)
        try {
            val maxWidth = resources.displayMetrics.widthPixels - (32 * resources.displayMetrics.density).toInt()
            val scale = maxWidth.toFloat() / page.width.toFloat()
            val width = maxWidth.coerceAtLeast(1)
            val height = (page.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            ivPage.setImageBitmap(bitmap)
            pageIndex = index
            tvPage.text = "Halaman ${pageIndex + 1} dari ${renderer.pageCount}"
            LocalLibraryStore.saveBookmarkPage(this, bookId.ifBlank { bookTitle }, pageIndex)
            btnPrev.isEnabled = pageIndex > 0
            btnNext.isEnabled = pageIndex < renderer.pageCount - 1
        } finally {
            page.close()
        }
    }

    private fun closePdf() {
        try { pdfRenderer?.close() } catch (_: Exception) {}
        try { fileDescriptor?.close() } catch (_: Exception) {}
        pdfRenderer = null
        fileDescriptor = null
    }

    override fun onDestroy() {
        downloadCall?.cancel()
        closePdf()
        super.onDestroy()
    }
}