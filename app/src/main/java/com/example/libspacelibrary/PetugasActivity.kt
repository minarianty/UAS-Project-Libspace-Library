package com.example.libspacelibrary

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

class PetugasActivity : AppCompatActivity() {

    private data class Petugas(
        var nama: String,
        val id: String,
        val email: String,
        var jabatan: String,
        val tanggal: String,
        val aktivitas: String,
        var aktif: Boolean,
        val inisial: String
    )

    private val petugasList = mutableListOf(
        Petugas(
            "Siti Aminah, S.S.I.", "LIB-STF-02", "siti.aminah@perpustakaan.id",
            "Petugas Sirkulasi Lt. 1", "12 Jan 2024", "Hari ini, 09:42 WIB", true, "SA"
        ),
        Petugas(
            "Budi Santoso, S.Kom.", "LIB-STF-05", "budi.santoso@perpustakaan.id",
            "Petugas Sirkulasi Lt. 2", "04 Mar 2024", "Kemarin, 16:15 WIB", true, "BS"
        ),
        Petugas(
            "Rina Kartika, A.Md.", "LIB-STF-08", "rina.kartika@perpustakaan.id",
            "Petugas Layanan Referensi", "19 Nov 2023", "14 Agu 2024, 11:20 WIB", false, "RK"
        )
    )

    private lateinit var adapter: PetugasAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_petugas)

        AdminUi.setup(this, "Pengguna", "pengguna")
        AdminUi.setupPenggunaSubnav(this, "petugas")

        adapter = PetugasAdapter(petugasList)
        findViewById<RecyclerView>(R.id.rvPetugas).apply {
            layoutManager = LinearLayoutManager(this@PetugasActivity)
            this.adapter = this@PetugasActivity.adapter
        }

        findViewById<Button>(R.id.btnTambahPetugas).setOnClickListener {
            findViewById<ScrollView>(R.id.scrollPetugas).smoothScrollTo(
                0, findViewById<View>(R.id.formPetugas).top
            )
            findViewById<EditText>(R.id.etNamaPetugasBaru).requestFocus()
            AdminUi.toast(this, "Membuka form registrasi petugas baru")
        }

        findViewById<Button>(R.id.btnDaftarkanPetugas).setOnClickListener { daftarkanPetugas() }
    }

    private fun daftarkanPetugas() {
        val nama = findViewById<EditText>(R.id.etNamaPetugasBaru).text.toString().trim()
        val email = findViewById<EditText>(R.id.etEmailPetugasBaru).text.toString().trim()
        val jabatan = findViewById<EditText>(R.id.etJabatanPetugasBaru).text.toString().trim()
        val role = findViewById<Spinner>(R.id.spRolePetugasBaru).selectedItem.toString()

        when {
            nama.isEmpty() -> {
                findViewById<EditText>(R.id.etNamaPetugasBaru).error = "Nama wajib diisi"
                return
            }
            email.isEmpty() || !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches() -> {
                findViewById<EditText>(R.id.etEmailPetugasBaru).error = "Email tidak valid"
                return
            }
            jabatan.isEmpty() -> {
                findViewById<EditText>(R.id.etJabatanPetugasBaru).error = "Jabatan wajib diisi"
                return
            }
        }

        val inisial = nama.split(" ").take(2).joinToString("") { it.first().uppercase() }
        petugasList.add(
            0, Petugas(
                nama, "LIB-STF-${(petugasList.size + 10)}", email,
                "$jabatan ($role)", "Hari ini", "Belum ada aktivitas", true, inisial
            )
        )
        adapter.notifyDataSetChanged()
        listOf(R.id.etNamaPetugasBaru, R.id.etEmailPetugasBaru, R.id.etJabatanPetugasBaru)
            .forEach { findViewById<EditText>(it).text.clear() }
        AdminUi.toast(this, "Akun $nama berhasil didaftarkan")
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun createSheetBase(
        title: String,
        subtitle: String,
        badgeDanger: Boolean? = null,
        centerMessage: String? = null,
        centerDescription: String? = null
    ): Pair<BottomSheetDialog, LinearLayout> {
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)
        val dialog = BottomSheetDialog(this)
        val radiusTop = dp(22).toFloat()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(ContextCompat.getColor(this@PetugasActivity, R.color.surface_container_lowest))
                cornerRadii = floatArrayOf(radiusTop, radiusTop, radiusTop, radiusTop, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(18), dp(12), dp(18), dp(18))
        }

        root.addView(View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(ContextCompat.getColor(this@PetugasActivity, R.color.border))
            }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
        })

        root.addView(TextView(this).apply {
            text = title
            textSize = 16f
            includeFontPadding = true
            setTextColor(ContextCompat.getColor(this@PetugasActivity, R.color.on_surface))
            if (boldFont != null) typeface = boldFont
        })
        root.addView(TextView(this).apply {
            text = subtitle
            textSize = 11.5f
            includeFontPadding = true
            setTextColor(ContextCompat.getColor(this@PetugasActivity, R.color.muted))
            setPadding(0, dp(2), 0, dp(12))
            if (regularFont != null) typeface = regularFont
        })

        root.addView(View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@PetugasActivity, R.color.border_soft))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                bottomMargin = dp(14)
            }
        })

        if (badgeDanger != null) {
            val badgeCard = MaterialCardView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(54), dp(54)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                radius = dp(27).toFloat()
                cardElevation = 0f
                strokeWidth = 0
                setCardBackgroundColor(
                    ContextCompat.getColor(
                        this@PetugasActivity,
                        if (badgeDanger) R.color.error_container else R.color.secondary_container
                    )
                )
            }
            badgeCard.addView(ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER)
                setPadding(dp(2), dp(2), dp(2), dp(2))
                setImageResource(R.drawable.ic_sheet_account_status)
                ImageViewCompat.setImageTintList(
                    this,
                    ContextCompat.getColorStateList(
                        this@PetugasActivity,
                        if (badgeDanger) R.color.error else R.color.primary
                    )
                )
            })
            root.addView(badgeCard)
        }

        if (!centerMessage.isNullOrBlank()) {
            root.addView(TextView(this).apply {
                text = centerMessage
                textSize = 14f
                gravity = Gravity.CENTER
                includeFontPadding = true
                setTextColor(ContextCompat.getColor(this@PetugasActivity, R.color.on_surface))
                setPadding(dp(8), dp(12), dp(8), dp(6))
                if (boldFont != null) typeface = boldFont
            })
        }

        if (!centerDescription.isNullOrBlank()) {
            root.addView(TextView(this).apply {
                text = centerDescription
                textSize = 12f
                gravity = Gravity.CENTER
                includeFontPadding = true
                setLineSpacing(dp(3).toFloat(), 1f)
                setTextColor(ContextCompat.getColor(this@PetugasActivity, R.color.muted))
                setPadding(dp(8), 0, dp(8), dp(6))
                if (regularFont != null) typeface = regularFont
            })
        }

        dialog.setOnShowListener {
            val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
            sheet?.setBackgroundColor(Color.TRANSPARENT)
            sheet?.let {
                val behavior = BottomSheetBehavior.from(it)
                behavior.isFitToContents = true
                behavior.skipCollapsed = true
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
            }
        }
        return dialog to root
    }

    private fun toggleStatus(petugas: Petugas) {
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val (dialog, root) = createSheetBase(
            title = if (petugas.aktif) "Nonaktifkan Akun" else "Aktifkan Akun",
            subtitle = petugas.nama,
            badgeDanger = petugas.aktif,
            centerMessage = if (petugas.aktif) "Nonaktifkan \"${petugas.nama}\"?" else "Aktifkan kembali \"${petugas.nama}\"?",
            centerDescription = if (petugas.aktif) {
                "Akun petugas tidak akan bisa memproses transaksi sampai diaktifkan kembali."
            } else {
                "Akun petugas akan kembali aktif."
            }
        )

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }
        val btnBatal = MaterialButton(this).apply {
            text = "Batal"
            isAllCaps = false
            textSize = 12f
            cornerRadius = dp(12)
            backgroundTintList = ContextCompat.getColorStateList(this@PetugasActivity, R.color.surface_container)
            setTextColor(ContextCompat.getColor(this@PetugasActivity, R.color.on_surface))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        val btnYa = MaterialButton(this).apply {
            text = if (petugas.aktif) "Nonaktifkan" else "Aktifkan"
            isAllCaps = false
            textSize = 12f
            cornerRadius = dp(12)
            backgroundTintList = ContextCompat.getColorStateList(
                this@PetugasActivity,
                if (petugas.aktif) R.color.error else R.color.primary
            )
            setTextColor(ContextCompat.getColor(this@PetugasActivity, R.color.white))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.25f).apply { marginStart = dp(10) }
            setOnClickListener {
                isEnabled = false
                btnBatal.isEnabled = false
                text = "Memproses..."
                petugas.aktif = !petugas.aktif
                adapter.notifyDataSetChanged()
                dialog.dismiss()
                AdminUi.toast(
                    this@PetugasActivity,
                    if (petugas.aktif) "Akun ${petugas.nama} diaktifkan"
                    else "Akun ${petugas.nama} dinonaktifkan"
                )
            }
        }
        row.addView(btnBatal)
        row.addView(btnYa)
        root.addView(row)

        dialog.setContentView(root)
        dialog.show()
    }

    private fun editPetugas(petugas: Petugas) {
        val boldFont = ResourcesCompat.getFont(this, R.font.poppins_bold)
        val regularFont = ResourcesCompat.getFont(this, R.font.poppins_regular)
        val (dialog, root) = createSheetBase(
            title = "Edit Data Petugas",
            subtitle = petugas.id
        )

        fun field(label: String, value: String): EditText {
            root.addView(TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@PetugasActivity, R.color.on_surface))
                setPadding(0, dp(8), 0, dp(4))
                if (boldFont != null) typeface = boldFont
            })
            return EditText(this).apply {
                setText(value)
                textSize = 12.5f
                setBackgroundResource(R.drawable.bg_input)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                if (regularFont != null) typeface = regularFont
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46))
            }.also { root.addView(it) }
        }

        val etNama = field("Nama Lengkap", petugas.nama)
        val etJabatan = field("Jabatan", petugas.jabatan)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }
        val btnBatal = MaterialButton(this).apply {
            text = "Batal"
            isAllCaps = false
            textSize = 12f
            cornerRadius = dp(12)
            backgroundTintList = ContextCompat.getColorStateList(this@PetugasActivity, R.color.surface_container)
            setTextColor(ContextCompat.getColor(this@PetugasActivity, R.color.on_surface))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        val btnSimpan = MaterialButton(this).apply {
            text = "Simpan"
            isAllCaps = false
            textSize = 12f
            cornerRadius = dp(12)
            backgroundTintList = ContextCompat.getColorStateList(this@PetugasActivity, R.color.primary)
            setTextColor(ContextCompat.getColor(this@PetugasActivity, R.color.white))
            if (boldFont != null) typeface = boldFont
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.25f).apply { marginStart = dp(10) }
            setOnClickListener {
                if (etNama.text.isNotBlank()) {
                    petugas.nama = etNama.text.toString().trim()
                    petugas.jabatan = etJabatan.text.toString().trim()
                    adapter.notifyDataSetChanged()
                    dialog.dismiss()
                    AdminUi.toast(this@PetugasActivity, "Data petugas diperbarui")
                } else {
                    etNama.error = "Nama wajib diisi"
                }
            }
        }
        row.addView(btnBatal)
        row.addView(btnSimpan)
        root.addView(row)

        dialog.setContentView(root)
        dialog.show()
    }

    private inner class PetugasAdapter(private val items: MutableList<Petugas>) :
        RecyclerView.Adapter<PetugasAdapter.PetugasViewHolder>() {

        inner class PetugasViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val avatar: TextView = view.findViewById(R.id.tvAvatarPetugas)
            val nama: TextView = view.findViewById(R.id.tvNamaPetugas)
            val status: TextView = view.findViewById(R.id.tvStatusPetugas)
            val id: TextView = view.findViewById(R.id.tvIdPetugas)
            val email: TextView = view.findViewById(R.id.tvEmailPetugas)
            val jabatan: TextView = view.findViewById(R.id.tvJabatanPetugas)
            val tanggal: TextView = view.findViewById(R.id.tvTanggalPetugas)
            val aktivitas: TextView = view.findViewById(R.id.tvAktivitasPetugas)
            val edit: Button = view.findViewById(R.id.btnEditPetugas)
            val toggle: Button = view.findViewById(R.id.btnTogglePetugas)
            val log: Button = view.findViewById(R.id.btnAktivitasPetugas)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PetugasViewHolder =
            PetugasViewHolder(layoutInflater.inflate(R.layout.item_petugas, parent, false))

        override fun onBindViewHolder(holder: PetugasViewHolder, position: Int) {
            val petugas = items[position]
            holder.avatar.text = petugas.inisial
            holder.nama.text = petugas.nama
            holder.status.text = if (petugas.aktif) "Aktif" else "Nonaktif"
            holder.status.setBackgroundResource(
                if (petugas.aktif) R.drawable.bg_pill_lime else R.drawable.bg_pill_error
            )
            holder.id.text = petugas.id
            holder.email.text = petugas.email
            holder.jabatan.text = petugas.jabatan
            holder.tanggal.text = petugas.tanggal
            holder.aktivitas.text = "◷  Aktivitas terakhir: ${petugas.aktivitas}"
            holder.toggle.text = if (petugas.aktif) "◉ Nonaktifkan" else "◉ Aktifkan"
            holder.edit.setOnClickListener { editPetugas(petugas) }
            holder.toggle.setOnClickListener { toggleStatus(petugas) }
            holder.log.setOnClickListener {
                AdminUi.toast(this@PetugasActivity, "Menampilkan log aktivitas ${petugas.id}")
            }
        }

        override fun getItemCount() = items.size
    }
}