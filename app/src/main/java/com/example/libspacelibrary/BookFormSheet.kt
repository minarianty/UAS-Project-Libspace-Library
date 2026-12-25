package com.example.libspacelibrary

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.ImageViewCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import java.io.File
import java.io.FileOutputStream
import java.text.Normalizer
import java.util.Locale

class BookFormSheet(
    private val activity: AppCompatActivity,
    private val onSaved: ((String) -> Unit)? = null
) {

    enum class BookFormat(val code: String, val label: String, val desc: String) {
        FISIK(
            "FISIK",
            "Fisik",
            "Koleksi cetak di rak (memakai jumlah eksemplar & kondisi fisik)."
        ),
        EBOOK(
            "EBOOK",
            "E-book",
            "Koleksi digital PDF (tanpa stok rak fisik)."
        ),
        FISIK_EBOOK(
            "FISIK_EBOOK",
            "Fisik & E-book",
            "Tersedia versi cetak di rak sekaligus file PDF digital."
        )
    }

    data class BookDraft(
        val id: String = "",
        val title: String = "",
        val author: String = "",
        val isbn: String = "",
        val year: String = "2024",
        val publisher: String = "",
        val category: String = "",
        val hasLegacyKategori: Boolean = false,
        val format: BookFormat = BookFormat.FISIK,
        val condition: String = "Baik",
        val totalStock: Int = 5,
        val availableStock: Int = 5,
        val borrowedStock: Int = 0,
        val status: String = "Tersedia",
        val coverKey: String = "",
        val coverUrl: String = "",
        val pdfUrl: String = "",
        val pdfName: String = "",
        val pdfSizeBytes: Long = 0L,
        val synopsis: String = "",
        val pages: Int = 0,
        val language: String = ""
    )

    private val kondisiOptions = listOf("Baik", "Rusak Ringan", "Rusak Berat")
    private val maxPdfBytes = 45L * 1024L * 1024L

    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }

    private val coverLauncher: ActivityResultLauncher<String> =
        activity.registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null && activeCoverPreview != null) {
                processSelectedCover(uri)
            }
        }

    private val pdfLauncher: ActivityResultLauncher<String> =
        activity.registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null && activePdfTitle != null) {
                processSelectedPdf(uri)
            }
        }

    private var selectedCoverUri: Uri? = null
    private var selectedCoverBitmap: Bitmap? = null
    private var isProcessingCover = false

    private var selectedPdfUri: Uri? = null
    private var selectedPdfName: String = ""
    private var selectedPdfSizeBytes: Long = 0L

    private var activeExisting: BookDraft? = null
    private var activeCoverPreview: ImageView? = null
    private var activeCoverInfo: TextView? = null
    private var activeRemoveCoverBtn: MaterialButton? = null

    private var activePdfTitle: TextView? = null
    private var activePdfSub: TextView? = null
    private var activeRemovePdfBtn: MaterialButton? = null

    @SuppressLint("ClickableViewAccessibility")
    fun show(
        existing: BookDraft? = null,
        defaultFormat: BookFormat = BookFormat.FISIK,
        categories: List<String> = emptyList(),
        existingCategoryLower: Set<String> = emptySet()
    ) {
        val isEdit = existing != null
        activeExisting = existing
        deleteTempCoverFile(selectedCoverUri)
        selectedCoverUri = null
        selectedCoverBitmap = null
        isProcessingCover = false
        selectedPdfUri = null
        selectedPdfName = existing?.pdfName.orEmpty()
        selectedPdfSizeBytes = existing?.pdfSizeBytes ?: 0L

        var selectedFormat = existing?.format ?: defaultFormat
        val allCategories = categories.distinctBy { it.lowercase(Locale.ROOT) }.sortedBy { it.lowercase(Locale.ROOT) }
        val knownCategoryLower = existingCategoryLower.toMutableSet()

        lateinit var dialog: BottomSheetDialog
        val (d, root) = createBottomSheetBase(
            title = if (isEdit) "Edit Buku" else "Tambah Buku Baru",
            subtitle = if (isEdit) existing!!.title else "Satu form untuk buku fisik, e-book PDF, atau keduanya",
            lockDrag = true,
            canceledOnTouchOutside = false,
            showHeaderClose = false
        ) {
            dialog.dismiss()
        }
        dialog = d

        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = true
            isNestedScrollingEnabled = false
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            }
        }

        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(14))
        }
        scroll.addView(body)

        // ========== SAMPUL BUKU ==========
        body.addView(buildLabel("Foto Sampul Buku", topMarginDp = 2))
        val coverBox = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card_surface_soft)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }

        val previewCard = MaterialCardView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(60), dp(82))
            radius = dp(10).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = color(R.color.border_soft)
            setCardBackgroundColor(color(R.color.surface_container))
        }
        val ivPreview = ImageView(activity).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            contentDescription = "Preview sampul buku"
        }
        previewCard.addView(ivPreview)
        coverBox.addView(previewCard)

        val coverControls = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            }
        }
        val btnPickCover = buildActionButton(
            text = if (isEdit) "Ganti Foto dari Galeri" else "Pilih Foto dari Galeri",
            bgColorRes = R.color.secondary_container,
            textColorRes = R.color.primary,
            heightDp = 36
        ).apply {
            icon = ContextCompat.getDrawable(activity, R.drawable.ic_action_cloud_upload)
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            iconPadding = dp(6)
            iconSize = dp(16)
            iconTint = ContextCompat.getColorStateList(activity, R.color.primary)
            textSize = 11f
            setOnClickListener { coverLauncher.launch("image/*") }
        }
        val btnRemoveCover = buildActionButton(
            text = "Hapus Foto Pilihan",
            bgColorRes = R.color.error_container,
            textColorRes = R.color.error,
            heightDp = 30
        ).apply {
            textSize = 10.5f
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(30)
            ).apply { topMargin = dp(6) }
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener {
                deleteTempCoverFile(selectedCoverUri)
                selectedCoverUri = null
                selectedCoverBitmap = null
                isProcessingCover = false
                updateCoverPreview()
            }
        }
        val tvCoverInfo = poppinsText("", 10f, bold = false, colorRes = R.color.muted).apply {
            setPadding(0, dp(5), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        coverControls.addView(btnPickCover)
        coverControls.addView(btnRemoveCover)
        coverControls.addView(tvCoverInfo)
        coverBox.addView(coverControls)
        body.addView(coverBox)

        // ========== FORMAT BUKU ==========
        body.addView(buildLabel("Format Buku", topMarginDp = 12))
        val formatRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val formatButtons = mutableMapOf<BookFormat, MaterialButton>()
        val weights = mapOf(
            BookFormat.FISIK to 0.85f,
            BookFormat.EBOOK to 0.90f,
            BookFormat.FISIK_EBOOK to 1.25f
        )
        BookFormat.values().forEachIndexed { idx, fmt ->
            val btn = buildActionButton(
                text = fmt.label,
                bgColorRes = R.color.surface_container_low,
                textColorRes = R.color.on_surface_variant,
                strokeColorRes = R.color.border_soft,
                heightDp = 38
            ).apply {
                textSize = 10.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                cornerRadius = dp(10)
                setPadding(dp(4), 0, dp(4), 0)
                layoutParams = LinearLayout.LayoutParams(0, dp(38), weights[fmt] ?: 1f).apply {
                    if (idx > 0) marginStart = dp(6)
                }
            }
            formatButtons[fmt] = btn
            formatRow.addView(btn)
        }
        body.addView(formatRow)

        val tvFormatHint = poppinsText(selectedFormat.desc, 10.5f, bold = false, colorRes = R.color.muted).apply {
            setPadding(dp(2), dp(5), dp(2), 0)
        }
        body.addView(tvFormatHint)

        // ========== FIELD UMUM ==========
        body.addView(buildLabel("Judul Buku *"))
        val etJudul = buildRoundedEditText(
            "Contoh: Laut Bercerita",
            existing?.title.orEmpty(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        body.addView(etJudul)

        body.addView(buildLabel("Penulis *"))
        val etPenulis = buildRoundedEditText(
            "Contoh: Leila S. Chudori",
            existing?.author.orEmpty(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        body.addView(etPenulis)

        val isbnYearRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val isbnCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f)
        }
        isbnCol.addView(buildLabel("ISBN"))
        val etIsbn = buildRoundedEditText("978-602-...", existing?.isbn?.takeIf { it != "-" }.orEmpty())
        isbnCol.addView(etIsbn)

        val yearCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.65f).apply {
                marginStart = dp(8)
            }
        }
        yearCol.addView(buildLabel("Tahun"))
        val etTahun = buildRoundedEditText(
            "2024",
            existing?.year?.takeIf { it != "-" } ?: "2024",
            InputType.TYPE_CLASS_NUMBER
        )
        yearCol.addView(etTahun)
        isbnYearRow.addView(isbnCol)
        isbnYearRow.addView(yearCol)
        body.addView(isbnYearRow)

        body.addView(buildLabel("Penerbit"))
        val etPenerbit = buildRoundedEditText(
            "Contoh: Kepustakaan Populer Gramedia",
            existing?.publisher?.takeIf { it != "-" }.orEmpty(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        body.addView(etPenerbit)

        // ========== JUMLAH HALAMAN + BAHASA ==========
        val pagesLangRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val pagesCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.95f)
        }
        pagesCol.addView(buildLabel("Jumlah Halaman"))
        val etHalaman = buildRoundedEditText(
            "Contoh: 320",
            existing?.pages?.takeIf { it > 0 }?.toString().orEmpty(),
            InputType.TYPE_CLASS_NUMBER
        )
        pagesCol.addView(etHalaman)

        val langCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.05f).apply {
                marginStart = dp(8)
            }
        }
        langCol.addView(buildLabel("Bahasa"))
        val etBahasa = buildRoundedEditText(
            "Contoh: Indonesia",
            existing?.language?.takeIf { it != "-" }.orEmpty(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        langCol.addView(etBahasa)
        pagesLangRow.addView(pagesCol)
        pagesLangRow.addView(langCol)
        body.addView(pagesLangRow)

        // ========== KATEGORI + EKSEMPLAR ==========
        var selectedKategori = existing?.category?.takeIf { it.isNotBlank() && it != "-" }
            ?: allCategories.firstOrNull().orEmpty()

        val katStockRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val katCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f)
        }
        katCol.addView(buildLabel("Kategori *"))
        val (katBox, tvKategoriValue) = buildKategoriPickerBox(selectedKategori)

        fun updateKategoriBox() {
            if (selectedKategori.isBlank()) {
                tvKategoriValue.text = "Pilih kategori..."
                tvKategoriValue.setTextColor(color(R.color.outline))
            } else {
                tvKategoriValue.text = selectedKategori
                tvKategoriValue.setTextColor(color(R.color.on_surface))
            }
        }

        katBox.setOnClickListener {
            showCategoryPickerDialog(allCategories, selectedKategori) { chosen ->
                selectedKategori = chosen
                updateKategoriBox()
            }
        }
        updateKategoriBox()
        katCol.addView(katBox)
        katStockRow.addView(katCol)

        val stockCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.65f).apply {
                marginStart = dp(8)
            }
        }
        stockCol.addView(buildLabel(if (isEdit) "Total Stok" else "Eksemplar"))
        val etEksemplar = buildRoundedEditText(
            "5",
            (existing?.totalStock ?: 5).coerceAtLeast(if (isEdit) 0 else 1).toString(),
            InputType.TYPE_CLASS_NUMBER
        )
        stockCol.addView(etEksemplar)
        katStockRow.addView(stockCol)
        body.addView(katStockRow)

        // ========== KONDISI FISIK ==========
        val kondisiSection = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        kondisiSection.addView(buildLabel("Kondisi Fisik"))
        val kondisiIdx = existing?.let { b ->
            kondisiOptions.indexOfFirst { it.equals(b.condition, ignoreCase = true) }
        }?.takeIf { it >= 0 } ?: 0
        val (kondisiBox, spKondisi) = buildRoundedSpinnerBox(kondisiOptions, kondisiIdx)
        kondisiSection.addView(kondisiBox)
        body.addView(kondisiSection)

        // ========== FILE PDF (UPLOAD LANGSUNG KE SUPABASE) ==========
        val ebookSection = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        ebookSection.addView(buildLabel("Berkas PDF E-book (.pdf, maks. 45 MB)", topMarginDp = 12))

        val pdfBox = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card_surface_soft)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { pdfLauncher.launch("application/pdf") }
        }
        val pdfBadge = poppinsText("PDF", 10f, bold = true, colorRes = R.color.on_primary).apply {
            setBackgroundResource(R.drawable.bg_pill_primary)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        }
        val pdfTextCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(10)
                marginEnd = dp(8)
            }
        }
        val tvPdfTitle = poppinsText(
            existing?.pdfName?.takeIf { it.isNotBlank() }
                ?: if (existing?.pdfUrl?.isNotBlank() == true) "File PDF sudah tersimpan" else "Pilih berkas PDF dari HP...",
            12f,
            bold = true,
            colorRes = R.color.on_surface
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        val tvPdfSub = poppinsText(
            when {
                existing?.pdfUrl?.isNotBlank() == true && (existing.pdfSizeBytes > 0L) ->
                    "Tersimpan • ${formatFileSize(existing.pdfSizeBytes)} (tap untuk ganti)"
                existing?.pdfUrl?.isNotBlank() == true ->
                    "Tersimpan di Supabase ebooks (tap untuk ganti)"
                else -> "Bucket Supabase: ebooks"
            },
            10f,
            bold = false,
            colorRes = R.color.muted
        )
        pdfTextCol.addView(tvPdfTitle)
        pdfTextCol.addView(tvPdfSub)

        val btnRemovePdf = buildActionButton(
            text = "×",
            bgColorRes = R.color.error_container,
            textColorRes = R.color.error,
            heightDp = 30
        ).apply {
            visibility = View.GONE
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply {
                marginEnd = dp(6)
            }
            setPadding(0, 0, 0, 0)
            setOnClickListener {
                selectedPdfUri = null
                selectedPdfName = existing?.pdfName.orEmpty()
                selectedPdfSizeBytes = existing?.pdfSizeBytes ?: 0L
                updatePdfUI()
            }
        }
        val btnBrowsePdf = poppinsText("Jelajahi", 10.5f, bold = true, colorRes = R.color.on_primary_fixed).apply {
            setBackgroundResource(R.drawable.bg_pill_secondary)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        pdfBox.addView(pdfBadge)
        pdfBox.addView(pdfTextCol)
        pdfBox.addView(btnRemovePdf)
        pdfBox.addView(btnBrowsePdf)
        ebookSection.addView(pdfBox)
        body.addView(ebookSection)

        fun refreshFormatUI() {
            val regularFont = ResourcesCompat.getFont(activity, R.font.poppins_regular)
            val boldFont = ResourcesCompat.getFont(activity, R.font.poppins_bold)
            formatButtons.forEach { (fmt, btn) ->
                val active = fmt == selectedFormat
                btn.backgroundTintList = ColorStateList.valueOf(
                    color(if (active) R.color.primary else R.color.surface_container_low)
                )
                btn.setTextColor(color(if (active) R.color.white else R.color.on_surface_variant))
                if (active) {
                    btn.strokeWidth = 0
                    if (boldFont != null) btn.typeface = boldFont
                } else {
                    btn.strokeWidth = dp(1)
                    btn.strokeColor = ColorStateList.valueOf(color(R.color.border_soft))
                    if (regularFont != null) btn.typeface = regularFont
                }
            }

            tvFormatHint.text = selectedFormat.desc
            val hasPhysical = selectedFormat != BookFormat.EBOOK
            val hasEbook = selectedFormat != BookFormat.FISIK

            kondisiSection.visibility = if (hasPhysical) View.VISIBLE else View.GONE
            ebookSection.visibility = if (hasEbook) View.VISIBLE else View.GONE
            stockCol.visibility = if (hasPhysical) View.VISIBLE else View.GONE

            val kp = katCol.layoutParams as LinearLayout.LayoutParams
            kp.weight = if (hasPhysical) 1.35f else 1f
            katCol.layoutParams = kp
        }

        formatButtons.forEach { (fmt, btn) ->
            btn.setOnClickListener {
                selectedFormat = fmt
                refreshFormatUI()
            }
        }
        refreshFormatUI()

        // ========== SINOPSIS BUKU ==========
        body.addView(buildLabel("Sinopsis Buku (Opsional)", topMarginDp = 12))
        val etSinopsis = buildMultilineEditText(
            hint = "Tulis ringkasan singkat isi buku...",
            initialValue = existing?.synopsis?.takeIf { it != "-" }.orEmpty(),
            minLinesCount = 4,
            maxLinesCount = 6
        )
        body.addView(etSinopsis)

        // ========== URL SAMPUL ==========
        body.addView(buildLabel("URL Sampul (Opsional)", topMarginDp = 12))
        val etCoverUrl = buildRoundedEditText(
            "https://... (kosongkan jika upload foto)",
            existing?.coverUrl.orEmpty(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        )
        body.addView(etCoverUrl)

        root.addView(scroll)

        // ========== STICKY FOOTER (SATU AKSI BATAL) ==========
        root.addView(View(activity).apply {
            setBackgroundColor(color(R.color.border_soft))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(10)
            }
        })

        val footerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val btnCancel = buildActionButton(
            text = "Batal",
            bgColorRes = R.color.error_container,
            textColorRes = R.color.error,
            heightDp = 46
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        val btnSave = buildActionButton(
            text = if (isEdit) "Simpan Perubahan" else "Simpan Buku",
            bgColorRes = R.color.primary,
            textColorRes = R.color.white,
            heightDp = 46
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1.45f).apply {
                marginStart = dp(10)
            }
        }
        footerRow.addView(btnCancel)
        footerRow.addView(btnSave)
        root.addView(footerRow)

        activeCoverPreview = ivPreview
        activeCoverInfo = tvCoverInfo
        activeRemoveCoverBtn = btnRemoveCover
        activePdfTitle = tvPdfTitle
        activePdfSub = tvPdfSub
        activeRemovePdfBtn = btnRemovePdf

        updateCoverPreview()
        updatePdfUI()

        dialog.setOnDismissListener {
            deleteTempCoverFile(selectedCoverUri)
            selectedCoverUri = null
            selectedCoverBitmap = null
            isProcessingCover = false
            selectedPdfUri = null
            activeExisting = null
            activeCoverPreview = null
            activeCoverInfo = null
            activeRemoveCoverBtn = null
            activePdfTitle = null
            activePdfSub = null
            activeRemovePdfBtn = null
        }

        btnSave.setOnClickListener {
            if (isProcessingCover) {
                AdminUi.toast(activity, "Tunggu sebentar, foto sampul sedang diproses")
                return@setOnClickListener
            }

            val judul = etJudul.text.toString().trim()
            val penulis = etPenulis.text.toString().trim()
            val isbn = etIsbn.text.toString().trim()
            val tahunText = etTahun.text.toString().trim()
            val penerbit = etPenerbit.text.toString().trim()
            val halamanText = etHalaman.text.toString().trim()
            val halamanParsed = halamanText.toIntOrNull()
            val bahasa = etBahasa.text.toString().trim()
            val sinopsis = etSinopsis.text.toString().trim()
            val kategori = allCategories.firstOrNull { it.equals(selectedKategori.trim(), ignoreCase = true) }
                ?: selectedKategori.trim()
            val hasPhysical = selectedFormat != BookFormat.EBOOK
            val hasEbook = selectedFormat != BookFormat.FISIK
            val kondisi = if (hasPhysical) {
                spKondisi.selectedItem?.toString()?.trim().orEmpty().ifBlank { "Baik" }
            } else ""
            val eksemplar = etEksemplar.text.toString().trim().toIntOrNull() ?: 0
            val existingPdfUrl = if (hasEbook) existing?.pdfUrl.orEmpty().trim() else ""
            val existingPdfName = if (hasEbook) existing?.pdfName.orEmpty() else ""
            val existingPdfSize = if (hasEbook) existing?.pdfSizeBytes ?: 0L else 0L
            val pdfUriToUpload = if (hasEbook) selectedPdfUri else null
            val coverUriToUpload = selectedCoverUri
            val manualCoverUrl = etCoverUrl.text.toString().trim()
            val preservedCoverKey = if (isEdit && manualCoverUrl == existing?.coverUrl) {
                existing.coverKey
            } else {
                ""
            }

            when {
                judul.isEmpty() -> {
                    etJudul.error = "Judul wajib diisi"
                    etJudul.requestFocus()
                    return@setOnClickListener
                }
                penulis.isEmpty() -> {
                    etPenulis.error = "Penulis wajib diisi"
                    etPenulis.requestFocus()
                    return@setOnClickListener
                }
                tahunText.isNotBlank() && tahunText.toIntOrNull() == null -> {
                    etTahun.error = "Tahun tidak valid"
                    etTahun.requestFocus()
                    return@setOnClickListener
                }
                halamanText.isNotBlank() && (halamanParsed == null || halamanParsed < 0) -> {
                    etHalaman.error = "Jumlah halaman tidak valid"
                    etHalaman.requestFocus()
                    return@setOnClickListener
                }
                kategori.isEmpty() -> {
                    AdminUi.toast(activity, "Pilih atau tambah kategori terlebih dahulu")
                    return@setOnClickListener
                }
                hasPhysical && !isEdit && eksemplar < 1 -> {
                    etEksemplar.error = "Minimal 1 eksemplar"
                    etEksemplar.requestFocus()
                    return@setOnClickListener
                }
                hasPhysical && isEdit && eksemplar < (existing?.borrowedStock ?: 0) -> {
                    etEksemplar.error = "Tidak boleh kurang dari stok dipinjam (${existing?.borrowedStock ?: 0})"
                    etEksemplar.requestFocus()
                    return@setOnClickListener
                }
                isEdit && !hasPhysical && (existing?.borrowedStock ?: 0) > 0 -> {
                    AdminUi.toast(
                        activity,
                        "Masih ada ${existing?.borrowedStock ?: 0} buku fisik dipinjam. Pilih Fisik & E-book dulu."
                    )
                    return@setOnClickListener
                }
                coverUriToUpload == null && manualCoverUrl.isNotBlank() &&
                        !manualCoverUrl.startsWith("http://") && !manualCoverUrl.startsWith("https://") -> {
                    etCoverUrl.error = "URL sampul harus diawali http:// atau https://"
                    etCoverUrl.requestFocus()
                    return@setOnClickListener
                }
            }

            fun setSavingState(saving: Boolean, label: String) {
                btnSave.isEnabled = !saving
                btnCancel.isEnabled = !saving
                btnPickCover.isEnabled = !saving
                pdfBox.isEnabled = !saving
                btnSave.text = label
            }

            fun ensureCategoryExists(catName: String) {
                val key = catName.trim().lowercase(Locale.ROOT)
                if (key.isBlank() || key in knownCategoryLower) return
                knownCategoryLower += key
                firestore.collection("categories").add(
                    hashMapOf(
                        "name" to catName.trim(),
                        "description" to "Kategori koleksi ${catName.trim()}",
                        "isActive" to true,
                        "iconKey" to "book",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            fun commitToFirestore(
                finalCoverKey: String,
                finalCoverUrl: String,
                finalPdfUrl: String,
                finalPdfName: String,
                finalPdfSize: Long
            ) {
                setSavingState(true, "Menyimpan...")
                val yearVal = tahunText.toIntOrNull() ?: 0
                val pagesVal = (halamanParsed ?: 0).coerceAtLeast(0)
                val borrowed = if (hasPhysical && isEdit) existing?.borrowedStock ?: 0 else 0
                val total = if (hasPhysical) eksemplar else 0
                val available = if (hasPhysical) (total - borrowed).coerceAtLeast(0) else 0
                val nextStatus = when {
                    isEdit && existing?.status == "Diarsipkan" -> "Diarsipkan"
                    hasPhysical && total > 0 && available == 0 -> "Dipinjam Penuh"
                    else -> "Tersedia"
                }

                if (isEdit) {
                    val updates = hashMapOf<String, Any>(
                        "title" to judul,
                        "author" to penulis,
                        "isbn" to isbn,
                        "year" to yearVal,
                        "publisher" to penerbit,
                        "category" to kategori,
                        "synopsis" to sinopsis,
                        "pages" to pagesVal,
                        "language" to bahasa,
                        "format" to selectedFormat.code,
                        "hasPhysical" to hasPhysical,
                        "hasEbook" to hasEbook,
                        "condition" to kondisi,
                        "pdfUrl" to if (hasEbook) finalPdfUrl else "",
                        "pdfName" to if (hasEbook) finalPdfName else "",
                        "pdfSizeBytes" to if (hasEbook) finalPdfSize else 0L,
                        "totalStock" to total,
                        "availableStock" to available,
                        "borrowedStock" to borrowed,
                        "status" to nextStatus,
                        "coverKey" to finalCoverKey,
                        "coverUrl" to finalCoverUrl,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (existing!!.hasLegacyKategori) {
                        updates["kategori"] = kategori
                    }

                    firestore.collection("books").document(existing.id)
                        .update(updates)
                        .addOnSuccessListener {
                            ensureCategoryExists(kategori)
                            dialog.dismiss()
                            AdminUi.toast(activity, "Perubahan \"$judul\" disimpan")
                            onSaved?.invoke(existing.id)
                        }
                        .addOnFailureListener { e ->
                            setSavingState(false, "Simpan Perubahan")
                            AdminUi.toast(activity, "Gagal menyimpan: ${e.localizedMessage}")
                        }
                } else {
                    val data = hashMapOf<String, Any>(
                        "title" to judul,
                        "author" to penulis,
                        "isbn" to isbn,
                        "year" to yearVal,
                        "publisher" to penerbit,
                        "category" to kategori,
                        "synopsis" to sinopsis,
                        "pages" to pagesVal,
                        "language" to bahasa,
                        "format" to selectedFormat.code,
                        "hasPhysical" to hasPhysical,
                        "hasEbook" to hasEbook,
                        "condition" to kondisi,
                        "pdfUrl" to if (hasEbook) finalPdfUrl else "",
                        "pdfName" to if (hasEbook) finalPdfName else "",
                        "pdfSizeBytes" to if (hasEbook) finalPdfSize else 0L,
                        "totalStock" to total,
                        "availableStock" to available,
                        "borrowedStock" to 0,
                        "borrowCount" to 0L,
                        "status" to "Tersedia",
                        "coverKey" to finalCoverKey,
                        "coverUrl" to finalCoverUrl,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    firestore.collection("books").add(data)
                        .addOnSuccessListener { ref ->
                            ensureCategoryExists(kategori)
                            dialog.dismiss()
                            AdminUi.toast(activity, "Buku \"$judul\" (${selectedFormat.label}) ditambahkan")
                            onSaved?.invoke(ref.id)
                        }
                        .addOnFailureListener { e ->
                            setSavingState(false, "Simpan Buku")
                            AdminUi.toast(activity, "Gagal menyimpan: ${e.localizedMessage}")
                        }
                }
            }

            fun uploadPdfIfNeeded(finalCoverKey: String, finalCoverUrl: String) {
                if (pdfUriToUpload != null) {
                    setSavingState(true, "Upload PDF...")
                    val storagePdfName = "ebook_${System.currentTimeMillis()}_${slugify(judul)}.pdf"
                    SupabaseStorageHelper.uploadEbookPdf(
                        context = activity,
                        pdfUri = pdfUriToUpload,
                        fileName = storagePdfName,
                        onSuccess = { uploadedPdfUrl ->
                            if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) return@uploadEbookPdf
                            commitToFirestore(
                                finalCoverKey = finalCoverKey,
                                finalCoverUrl = finalCoverUrl,
                                finalPdfUrl = uploadedPdfUrl,
                                finalPdfName = selectedPdfName.ifBlank { storagePdfName },
                                finalPdfSize = selectedPdfSizeBytes
                            )
                        },
                        onError = { err ->
                            if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) return@uploadEbookPdf
                            setSavingState(false, if (isEdit) "Simpan Perubahan" else "Simpan Buku")
                            AdminUi.toast(activity, "Upload PDF gagal: $err")
                        }
                    )
                } else {
                    commitToFirestore(
                        finalCoverKey = finalCoverKey,
                        finalCoverUrl = finalCoverUrl,
                        finalPdfUrl = existingPdfUrl,
                        finalPdfName = existingPdfName,
                        finalPdfSize = existingPdfSize
                    )
                }
            }

            if (coverUriToUpload != null) {
                setSavingState(true, "Upload Sampul...")
                val ext = SupabaseStorageHelper.resolveImageExtension(activity, coverUriToUpload)
                val coverFileName = "cover_${System.currentTimeMillis()}_${slugify(judul)}.$ext"
                SupabaseStorageHelper.uploadBookCover(
                    context = activity,
                    imageUri = coverUriToUpload,
                    fileName = coverFileName,
                    onSuccess = { uploadedCoverUrl ->
                        if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) return@uploadBookCover
                        uploadPdfIfNeeded(finalCoverKey = "", finalCoverUrl = uploadedCoverUrl)
                    },
                    onError = { err ->
                        if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) return@uploadBookCover
                        setSavingState(false, if (isEdit) "Simpan Perubahan" else "Simpan Buku")
                        AdminUi.toast(activity, "Upload sampul gagal: $err")
                    }
                )
            } else {
                uploadPdfIfNeeded(finalCoverKey = preservedCoverKey, finalCoverUrl = manualCoverUrl)
            }
        }

        dialog.show()
    }

    // ==================== PDF & COVER HELPERS ====================

    private fun processSelectedPdf(uri: Uri) {
        val name = queryFileName(uri, "ebook.pdf")
        val size = queryFileSize(uri)
        val mime = activity.contentResolver.getType(uri).orEmpty()
        val looksPdf = name.lowercase(Locale.ROOT).endsWith(".pdf") ||
                mime.equals("application/pdf", ignoreCase = true)
        if (!looksPdf) {
            AdminUi.toast(activity, "Format tidak valid: pilih berkas .pdf")
            return
        }
        if (size > maxPdfBytes) {
            AdminUi.toast(activity, "Ukuran PDF maksimal 45 MB (${formatFileSize(size)})")
            return
        }
        selectedPdfUri = uri
        selectedPdfName = if (name.lowercase(Locale.ROOT).endsWith(".pdf")) name else "$name.pdf"
        selectedPdfSizeBytes = size
        updatePdfUI()
    }

    private fun updatePdfUI() {
        val titleTv = activePdfTitle ?: return
        val subTv = activePdfSub ?: return
        val removeBtn = activeRemovePdfBtn ?: return
        val existing = activeExisting

        if (selectedPdfUri != null) {
            titleTv.text = selectedPdfName
            subTv.text = if (selectedPdfSizeBytes > 0L) {
                "Siap diunggah • ${formatFileSize(selectedPdfSizeBytes)}"
            } else {
                "Siap diunggah ke bucket ebooks"
            }
            subTv.setTextColor(color(R.color.primary))
            removeBtn.visibility = View.VISIBLE
        } else if (existing?.pdfUrl?.isNotBlank() == true) {
            titleTv.text = existing.pdfName.ifBlank { "Berkas PDF sudah tersimpan" }
            subTv.text = if (existing.pdfSizeBytes > 0L) {
                "Tersimpan • ${formatFileSize(existing.pdfSizeBytes)} (tap untuk ganti)"
            } else {
                "Tersimpan di Supabase ebooks (tap untuk ganti)"
            }
            subTv.setTextColor(color(R.color.muted))
            removeBtn.visibility = View.GONE
        } else {
            titleTv.text = "Pilih berkas PDF dari HP..."
            subTv.text = "Bucket Supabase: ebooks"
            subTv.setTextColor(color(R.color.muted))
            removeBtn.visibility = View.GONE
        }
    }

    private fun processSelectedCover(uri: Uri) {
        val mime = activity.contentResolver.getType(uri).orEmpty().ifBlank { "tidak diketahui" }
        isProcessingCover = true
        activeCoverInfo?.text = "Memproses preview foto..."
        activeCoverInfo?.setTextColor(color(R.color.muted))

        Thread {
            val decoded = loadBitmapFromUri(uri, 1200)
            val bitmap = decoded.getOrNull()
            val tempUri = if (bitmap != null) saveBitmapToTempJpeg(bitmap) else null

            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed || activeCoverPreview == null) {
                    deleteTempCoverFile(tempUri)
                    return@runOnUiThread
                }
                isProcessingCover = false
                if (bitmap != null) {
                    deleteTempCoverFile(selectedCoverUri)
                    selectedCoverBitmap = bitmap
                    selectedCoverUri = tempUri ?: uri
                    updateCoverPreview()
                } else {
                    updateCoverPreview()
                    activeCoverInfo?.text = "Gagal memuat foto ($mime)"
                    activeCoverInfo?.setTextColor(color(R.color.error))
                }
            }
        }.start()
    }

    private fun updateCoverPreview() {
        val iv = activeCoverPreview ?: return
        val tv = activeCoverInfo ?: return
        val btnRemove = activeRemoveCoverBtn ?: return
        val existing = activeExisting

        val bitmap = selectedCoverBitmap
        if (selectedCoverUri != null && bitmap != null) {
            iv.setPadding(0, 0, 0, 0)
            ImageViewCompat.setImageTintList(iv, null)
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.setImageBitmap(bitmap)
            btnRemove.visibility = View.VISIBLE
            tv.text = "Foto siap diunggah ke Supabase saat disimpan."
            tv.setTextColor(color(R.color.primary))
            return
        }

        btnRemove.visibility = View.GONE
        val p = dp(16)
        iv.setPadding(p, p, p, p)
        ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(color(R.color.primary)))
        iv.scaleType = ImageView.ScaleType.CENTER_INSIDE
        iv.setImageResource(R.drawable.ic_stat_book)
        tv.text = if (existing?.coverUrl?.isNotBlank() == true) {
            "Sampul saat ini dipertahankan. Pilih foto untuk mengganti."
        } else {
            "JPG, PNG, atau WebP (maks. 5 MB)."
        }
        tv.setTextColor(color(R.color.muted))
    }

    // ==================== CATEGORY PICKER DIALOG (TANPA SHEET BERTUMPUK) ====================

    private fun showCategoryPickerDialog(
        categories: List<String>,
        currentValue: String,
        onSelect: (String) -> Unit
    ) {
        val dialog = Dialog(activity).apply {
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setCancelable(true)
            setCanceledOnTouchOutside(true)
        }

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(color(R.color.surface_container_lowest))
            }
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }

        root.addView(poppinsText("Pilih Kategori", 15.5f, bold = true, colorRes = R.color.on_surface))
        root.addView(
            poppinsText("Pilih dari daftar atau ketik untuk membuat kategori baru", 11f, bold = false, colorRes = R.color.muted)
                .apply { setPadding(0, dp(2), 0, dp(10)) }
        )

        val etQuery = buildRoundedEditText(
            "Cari atau ketik kategori baru...",
            "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        root.addView(etQuery)

        val addNewCard = MaterialCardView(activity).apply {
            radius = dp(12).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = color(R.color.primary)
            setCardBackgroundColor(color(R.color.secondary_container))
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val tvAddNewTitle = poppinsText("", 12f, bold = true, colorRes = R.color.primary).apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        addNewCard.addView(tvAddNewTitle)
        root.addView(addNewCard)

        addNewCard.setOnClickListener {
            val newCat = etQuery.text.toString().trim()
            if (newCat.isNotEmpty()) {
                val matched = categories.firstOrNull { it.equals(newCat, ignoreCase = true) } ?: newCat
                dialog.dismiss()
                onSelect(matched)
            }
        }

        val listBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val maxHeight = (activity.resources.displayMetrics.heightPixels * 0.34f).toInt()
        val scroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                maxHeight
            ).apply { topMargin = dp(8) }
            addView(listBox)
        }
        root.addView(scroll)

        val btnBatal = buildActionButton(
            text = "Batal",
            bgColorRes = R.color.error_container,
            textColorRes = R.color.error,
            heightDp = 40
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(40)
            ).apply { topMargin = dp(12) }
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(btnBatal)

        fun render() {
            val q = etQuery.text?.toString()?.trim().orEmpty()
            val exact = q.isNotEmpty() && categories.any { it.equals(q, ignoreCase = true) }
            if (q.isNotEmpty() && !exact) {
                addNewCard.visibility = View.VISIBLE
                tvAddNewTitle.text = "+ Tambah \"$q\""
            } else {
                addNewCard.visibility = View.GONE
            }
            val matches = if (q.isEmpty()) categories else categories.filter { it.contains(q, ignoreCase = true) }
            listBox.removeAllViews()
            matches.forEachIndexed { idx, opt ->
                val selected = opt.equals(currentValue, ignoreCase = true)
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(10).toFloat()
                        setColor(color(if (selected) R.color.secondary_container else R.color.surface_container_low))
                    }
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { if (idx > 0) topMargin = dp(6) }
                    setOnClickListener {
                        dialog.dismiss()
                        onSelect(opt)
                    }
                }
                row.addView(
                    poppinsText(opt, 12f, bold = selected, colorRes = if (selected) R.color.primary else R.color.on_surface)
                        .apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
                )
                if (selected) {
                    row.addView(poppinsText("Aktif", 10f, bold = true, colorRes = R.color.primary))
                }
                listBox.addView(row)
            }
        }

        etQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = render()
            override fun afterTextChanged(s: Editable?) = Unit
        })

        render()
        dialog.setContentView(root)
        val width = (activity.resources.displayMetrics.widthPixels * 0.90f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    // ==================== UI & UTIL HELPERS ====================

    private fun createBottomSheetBase(
        title: String,
        subtitle: String?,
        lockDrag: Boolean = false,
        canceledOnTouchOutside: Boolean = true,
        showHeaderClose: Boolean = false,
        onClose: () -> Unit
    ): Pair<BottomSheetDialog, LinearLayout> {
        val dialog = BottomSheetDialog(activity)
        dialog.setCanceledOnTouchOutside(canceledOnTouchOutside)
        val radiusTop = dp(22).toFloat()
        val basePadH = dp(18)
        val basePadTop = dp(12)
        val basePadBottom = dp(18)
        val maxSheetHeight = (activity.resources.displayMetrics.heightPixels * 0.92f).toInt()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                maxSheetHeight
            )
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(color(R.color.surface_container_lowest))
                cornerRadii = floatArrayOf(radiusTop, radiusTop, radiusTop, radiusTop, 0f, 0f, 0f, 0f)
            }
            setPadding(basePadH, basePadTop, basePadH, basePadBottom)
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val extraBottom = maxOf(navBottom, imeBottom)
            v.setPadding(basePadH, basePadTop, basePadH, basePadBottom + extraBottom)
            insets
        }

        root.addView(View(activity).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(color(R.color.border))
            }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(12)
            }
        })

        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (showHeaderClose) marginEnd = dp(10)
            }
        }
        titleCol.addView(poppinsText(title, 16f, bold = true, colorRes = R.color.on_surface).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (!subtitle.isNullOrBlank()) {
            titleCol.addView(poppinsText(subtitle, 11.5f, bold = false, colorRes = R.color.muted).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            })
        }
        headerRow.addView(titleCol)
        if (showHeaderClose) {
            val btnClose = poppinsText("Tutup", 12f, bold = true, colorRes = R.color.primary).apply {
                setPadding(dp(10), dp(6), dp(4), dp(6))
                isClickable = true
                isFocusable = true
                setOnClickListener { onClose() }
            }
            headerRow.addView(btnClose)
        }
        root.addView(headerRow)

        root.addView(View(activity).apply {
            setBackgroundColor(color(R.color.border_soft))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
        })

        dialog.setOnShowListener {
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
            sheet?.setBackgroundColor(Color.TRANSPARENT)
            sheet?.let {
                it.layoutParams = it.layoutParams.apply {
                    height = maxSheetHeight
                }
                val behavior = BottomSheetBehavior.from(it)
                behavior.peekHeight = maxSheetHeight
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
                if (lockDrag) {
                    behavior.isDraggable = false
                    behavior.isHideable = false
                }
                ViewCompat.requestApplyInsets(root)
            }
        }
        dialog.setContentView(root)
        return dialog to root
    }

    private fun poppinsText(text: String, sizeSp: Float, bold: Boolean, colorRes: Int): TextView {
        val font = ResourcesCompat.getFont(
            activity,
            if (bold) R.font.poppins_bold else R.font.poppins_regular
        )
        return TextView(activity).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color(colorRes))
            includeFontPadding = false
            if (font != null) typeface = font
        }
    }

    private fun buildLabel(text: String, topMarginDp: Int = 10): TextView {
        return poppinsText(text, 12f, bold = true, colorRes = R.color.on_surface).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(topMarginDp)
                bottomMargin = dp(5)
            }
        }
    }

    private fun buildRoundedEditText(
        hint: String,
        initialValue: String,
        inputType: Int = InputType.TYPE_CLASS_TEXT
    ): EditText {
        val font = ResourcesCompat.getFont(activity, R.font.poppins_regular)
        return EditText(activity).apply {
            this.hint = hint
            this.inputType = inputType
            setText(initialValue)
            textSize = 12.5f
            setTextColor(color(R.color.on_surface))
            setHintTextColor(color(R.color.outline))
            includeFontPadding = false
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(12), 0, dp(12), 0)
            maxLines = 1
            isSingleLine = true
            if (font != null) typeface = font
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46)
            )
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildMultilineEditText(
        hint: String,
        initialValue: String,
        minLinesCount: Int = 4,
        maxLinesCount: Int = 6
    ): EditText {
        val font = ResourcesCompat.getFont(activity, R.font.poppins_regular)
        return EditText(activity).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(initialValue)
            textSize = 12.5f
            setTextColor(color(R.color.on_surface))
            setHintTextColor(color(R.color.outline))
            includeFontPadding = false
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setLineSpacing(dp(2).toFloat(), 1f)
            gravity = Gravity.TOP or Gravity.START
            isSingleLine = false
            minLines = minLinesCount
            maxLines = maxLinesCount
            setHorizontallyScrolling(false)
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            if (font != null) typeface = font
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnTouchListener { v, event ->
                val canScroll = v.canScrollVertically(1) || v.canScrollVertically(-1)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        if (canScroll) v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            }
        }
    }

    private fun buildKategoriPickerBox(initialValue: String): Pair<FrameLayout, TextView> {
        val container = FrameLayout(activity).apply {
            setBackgroundResource(R.drawable.bg_input)
            isClickable = true
            isFocusable = true
            val outValue = TypedValue()
            if (activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true) &&
                outValue.resourceId != 0
            ) {
                foreground = ContextCompat.getDrawable(activity, outValue.resourceId)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46)
            )
        }
        val tvValue = poppinsText(
            initialValue.ifBlank { "Pilih kategori..." },
            12.5f,
            bold = false,
            colorRes = if (initialValue.isBlank()) R.color.outline else R.color.on_surface
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(34), 0)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val chevron = poppinsText("▾", 14f, bold = true, colorRes = R.color.muted).apply {
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)
        }
        container.addView(tvValue)
        container.addView(chevron)
        return container to tvValue
    }

    private fun buildRoundedSpinnerBox(items: List<String>, selectedIndex: Int): Pair<FrameLayout, Spinner> {
        val container = FrameLayout(activity).apply {
            setBackgroundResource(R.drawable.bg_input)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46)
            )
        }
        val regularFont = ResourcesCompat.getFont(activity, R.font.poppins_regular)
        val spinner = Spinner(activity).apply {
            background = null
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            adapter = object : ArrayAdapter<String>(activity, android.R.layout.simple_spinner_item, items) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val v = super.getView(position, convertView, parent) as TextView
                    v.textSize = 12.5f
                    v.setPadding(dp(12), 0, dp(30), 0)
                    v.setTextColor(color(R.color.on_surface))
                    if (regularFont != null) v.typeface = regularFont
                    return v
                }
                override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val v = super.getDropDownView(position, convertView, parent) as TextView
                    v.textSize = 12.5f
                    v.setPadding(dp(14), dp(11), dp(14), dp(11))
                    v.setTextColor(color(R.color.on_surface))
                    if (regularFont != null) v.typeface = regularFont
                    return v
                }
            }.apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            if (selectedIndex in items.indices) setSelection(selectedIndex)
        }
        val chevron = poppinsText("▾", 13f, bold = true, colorRes = R.color.muted).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END or Gravity.CENTER_VERTICAL
            ).apply { marginEnd = dp(12) }
        }
        container.addView(spinner)
        container.addView(chevron)
        return container to spinner
    }

    private fun buildActionButton(
        text: String,
        bgColorRes: Int,
        textColorRes: Int,
        strokeColorRes: Int? = null,
        heightDp: Int = 44
    ): MaterialButton {
        val boldFont = ResourcesCompat.getFont(activity, R.font.poppins_bold)
        return MaterialButton(activity).apply {
            this.text = text
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textSize = 12f
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(8), 0, dp(8), 0)
            includeFontPadding = false
            gravity = Gravity.CENTER
            cornerRadius = dp(12)
            backgroundTintList = ColorStateList.valueOf(color(bgColorRes))
            setTextColor(color(textColorRes))
            if (strokeColorRes != null) {
                strokeWidth = dp(1)
                strokeColor = ColorStateList.valueOf(color(strokeColorRes))
            } else {
                strokeWidth = 0
            }
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(heightDp)
            )
        }
    }

    private fun queryFileName(uri: Uri, fallback: String): String {
        var name = fallback
        runCatching {
            activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst() && !c.isNull(idx)) {
                    name = c.getString(idx).orEmpty().ifEmpty { fallback }
                }
            }
        }
        return name
    }

    private fun queryFileSize(uri: Uri): Long {
        var size = 0L
        runCatching {
            activity.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && c.moveToFirst() && !c.isNull(idx)) {
                    size = c.getLong(idx)
                }
            }
        }
        return size.coerceAtLeast(0L)
    }

    private fun formatFileSize(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    private fun slugify(raw: String): String {
        val normalized = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return normalized.replace(Regex("[^a-z0-9]+"), "_").trim('_').take(32).ifBlank { "book" }
    }

    private fun loadBitmapFromUri(uri: Uri, maxDim: Int): Result<Bitmap> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(activity.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                if (w > maxDim || h > maxDim) {
                    val scale = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
                    decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                }
            }
        } else {
            val bytes = activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("Stream kosong")
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw IllegalStateException("Decode gagal")
        }
    }

    private fun saveBitmapToTempJpeg(bitmap: Bitmap): Uri? = runCatching {
        val dir = File(activity.cacheDir, "cover_uploads").apply { mkdirs() }
        val outFile = File(dir, "cover_${System.currentTimeMillis()}.jpg")
        FileOutputStream(outFile).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        Uri.fromFile(outFile)
    }.getOrNull()

    private fun deleteTempCoverFile(uri: Uri?) {
        if (uri == null || uri.scheme != "file") return
        val path = uri.path ?: return
        val file = File(path)
        val allowed = File(activity.cacheDir, "cover_uploads")
        if (file.parentFile?.absolutePath == allowed.absolutePath && file.exists()) {
            runCatching { file.delete() }
        }
    }

    private fun color(resId: Int): Int = ContextCompat.getColor(activity, resId)
    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).toInt()
}