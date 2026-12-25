package com.example.libspacelibrary.petugas

import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.libspacelibrary.R
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Locale

class DetailPembayaranActivity : AppCompatActivity() {

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }

    private lateinit var tvNama: TextView
    private lateinit var tvIdDenda: TextView
    private lateinit var tvNominal: TextView
    private lateinit var tvStatus: TextView

    private lateinit var spinnerMetode: Spinner

    private lateinit var layoutTunai: LinearLayout
    private lateinit var layoutQRIS: LinearLayout

    private lateinit var etUangDiterima: EditText
    private lateinit var etCatatan: EditText

    private lateinit var tvKembalian: TextView

    private var fineDocId = ""
    private var nominalDenda = 0
    private var uangDiterima = 0L
    private var pembayaranTerverifikasi = false
    private var buktiQRISDiperiksa = false
    private var namaPetugasAktif = "Petugas LibSpace"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail_pembayaran)

        PetugasUi.setup(this, "Detail Pembayaran", "denda")

        initViews()
        ambilDataIntent()
        muatNamaPetugas()
        setupSpinner()
        setupButtons()
    }

    private fun initViews() {
        tvNama = findViewById(R.id.tvNamaPembayaran)
        tvIdDenda = findViewById(R.id.tvIdDendaPembayaran)
        tvNominal = findViewById(R.id.tvNominalPembayaran)
        tvStatus = findViewById(R.id.tvStatusPembayaran)

        spinnerMetode = findViewById(R.id.spinnerMetodePembayaran)

        layoutTunai = findViewById(R.id.layoutPembayaranTunai)
        layoutQRIS = findViewById(R.id.layoutPembayaranQRIS)

        etUangDiterima = findViewById(R.id.etUangDiterima)
        etCatatan = findViewById(R.id.etCatatanPembayaran)

        tvKembalian = findViewById(R.id.tvKembalian)
    }

    private fun ambilDataIntent() {
        fineDocId = intent.getStringExtra("fine_id").orEmpty()
        val nama = intent.getStringExtra("nama_member")
        val id = intent.getStringExtra("id_denda")
        val nominal = intent.getIntExtra("nominal_denda", 0)

        if (!nama.isNullOrBlank()) {
            tvNama.text = nama
        }

        if (!id.isNullOrBlank()) {
            tvIdDenda.text = "ID Denda: $id"
        }

        nominalDenda = nominal
        tvNominal.text = "Rp${formatRupiah(nominalDenda)}"
    }

    private fun muatNamaPetugas() {
        val uid = auth.currentUser?.uid ?: return
        db.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                namaPetugasAktif = doc.getString("fullName")
                    ?: doc.getString("name")
                            ?: "Petugas LibSpace"
            }
    }

    private fun setupSpinner() {
        val metode = listOf(
            "Tunai / Kasir",
            "QRIS"
        )

        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            metode
        )
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinnerMetode.adapter = adapter

        spinnerMetode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position == 0) {
                    layoutTunai.visibility = View.VISIBLE
                    layoutQRIS.visibility = View.GONE
                } else {
                    layoutTunai.visibility = View.GONE
                    layoutQRIS.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun setupButtons() {
        findViewById<Button>(R.id.btnKembaliDenda).setOnClickListener {
            finish()
        }

        findViewById<Button>(R.id.btnHitungKembalian).setOnClickListener {
            hitungKembalian()
        }

        findViewById<Button>(R.id.btnPeriksaQRIS).setOnClickListener {
            periksaQRIS()
        }

        findViewById<Button>(R.id.btnKonfirmasiPembayaran).setOnClickListener {
            konfirmasiPembayaran()
        }
    }

    private fun hitungKembalian() {
        val input = etUangDiterima.text.toString().trim()
        if (input.isEmpty()) {
            etUangDiterima.error = "Masukkan uang yang diterima"
            return
        }

        uangDiterima = input.toLongOrNull() ?: 0L
        if (uangDiterima < nominalDenda) {
            tvKembalian.text = "Uang masih kurang"
            Toast.makeText(this, "Uang yang diterima belum mencukupi", Toast.LENGTH_SHORT).show()
            return
        }

        val kembalian = uangDiterima - nominalDenda
        tvKembalian.text = "Kembalian: Rp${formatRupiah(kembalian)}"
    }

    private fun periksaQRIS() {
        AlertDialog.Builder(this)
            .setTitle("Verifikasi Bukti QRIS")
            .setMessage(
                """
                Pastikan bukti pembayaran QRIS telah diperiksa.

                Periksa:
                1. Nominal pembayaran sesuai tagihan.
                2. Status transaksi berhasil.
                3. Bukti pembayaran sesuai dengan tagihan anggota.

                Tandai bukti QRIS sesuai?
                """.trimIndent()
            )
            .setPositiveButton("Bukti Sesuai") { _, _ ->
                buktiQRISDiperiksa = true
                Toast.makeText(this, "Bukti QRIS ditandai sesuai", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun konfirmasiPembayaran() {
        if (pembayaranTerverifikasi) {
            Toast.makeText(this, "Pembayaran sudah diverifikasi", Toast.LENGTH_SHORT).show()
            return
        }

        val metode = spinnerMetode.selectedItem.toString()

        if (spinnerMetode.selectedItemPosition == 0) {
            val input = etUangDiterima.text.toString().trim()
            if (input.isEmpty()) {
                etUangDiterima.error = "Masukkan nominal uang"
                return
            }

            uangDiterima = input.toLongOrNull() ?: 0L
            if (uangDiterima < nominalDenda) {
                Toast.makeText(this, "Uang yang diterima belum mencukupi", Toast.LENGTH_SHORT).show()
                return
            }
        } else {
            if (!buktiQRISDiperiksa) {
                Toast.makeText(this, "Periksa bukti QRIS terlebih dahulu", Toast.LENGTH_SHORT).show()
                return
            }
            uangDiterima = nominalDenda.toLong()
        }

        val catatan = etCatatan.text.toString().trim()
        val pesan = """
            Nama: ${tvNama.text}
            ${tvIdDenda.text}
            Total: Rp${formatRupiah(nominalDenda)}
            Metode: $metode
            Catatan: ${catatan.ifBlank { "-" }}

            Konfirmasi pembayaran ini?
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("Konfirmasi Pembayaran")
            .setMessage(pesan)
            .setPositiveButton("Verifikasi") { _, _ ->
                simpanPembayaranKeFirestore(metode, catatan)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun simpanPembayaranKeFirestore(metode: String, catatan: String) {
        val kembalian = if (metode == "Tunai / Kasir") uangDiterima - nominalDenda else 0L

        if (fineDocId.isBlank()) {
            Toast.makeText(this, "ID dokumen denda tidak ditemukan", Toast.LENGTH_SHORT).show()
            return
        }

        val updates = mapOf(
            "status" to "lunas",
            "paymentMethod" to metode,
            "paidAmount" to uangDiterima,
            "changeAmount" to kembalian,
            "paymentNote" to catatan,
            "verifiedBy" to (auth.currentUser?.uid ?: ""),
            "verifiedByName" to namaPetugasAktif,
            "paidAt" to Timestamp.now()
        )

        db.collection("fines").document(fineDocId)
            .update(updates)
            .addOnSuccessListener {
                pembayaranTerverifikasi = true
                tampilkanBuktiPembayaran(metode, kembalian)
            }
            .addOnFailureListener {
                Toast.makeText(this, "Gagal memperbarui status pembayaran di Firestore", Toast.LENGTH_SHORT).show()
            }
    }

    private fun tampilkanBuktiPembayaran(metode: String, kembalian: Long) {
        tvStatus.text = "Status: Sudah dibayar"
        tvStatus.setTextColor(Color.rgb(46, 125, 50))

        val bukti = """
            LIBSPACE - BUKTI PEMBAYARAN

            Nama Anggota: ${tvNama.text}
            ${tvIdDenda.text}
            Nominal: Rp${formatRupiah(nominalDenda)}
            Metode Pembayaran: $metode
            Kembalian: Rp${formatRupiah(kembalian)}
            Status: LUNAS
            Petugas: $namaPetugasAktif

            Terima kasih telah melakukan pembayaran.
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("Pembayaran Berhasil")
            .setMessage(bukti)
            .setPositiveButton("Selesai") { _, _ ->
                Toast.makeText(this, "Pembayaran berhasil diverifikasi", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNeutralButton("Tutup", null)
            .show()
    }

    private fun formatRupiah(nilai: Long): String {
        return String.format(Locale("id", "ID"), "%,d", nilai).replace(',', '.')
    }

    private fun formatRupiah(nilai: Int): String {
        return formatRupiah(nilai.toLong())
    }
}