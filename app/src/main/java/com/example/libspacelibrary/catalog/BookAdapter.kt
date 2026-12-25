package com.example.libspacelibrary.catalog

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.libspacelibrary.R
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class BookAdapter(
    private val onDetailClick: (Book) -> Unit
) : RecyclerView.Adapter<BookAdapter.BookViewHolder>() {

    private var books: List<Book> = emptyList()

    private val httpClient = OkHttpClient()
    private val activeCalls = ConcurrentHashMap<ImageView, Call>()
    private val coverCache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun submitList(newBooks: List<Book>) {
        books = newBooks.toList()
        notifyDataSetChanged()
    }

    fun clearPendingCalls() {
        val calls = activeCalls.values.toList()
        activeCalls.clear()
        calls.forEach { it.cancel() }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BookViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_book, parent, false)
        return BookViewHolder(view, httpClient, activeCalls, coverCache)
    }

    override fun onBindViewHolder(holder: BookViewHolder, position: Int) {
        holder.bind(books[position], onDetailClick)
    }

    override fun getItemCount(): Int = books.size

    class BookViewHolder(
        itemView: View,
        private val httpClient: OkHttpClient,
        private val activeCalls: ConcurrentHashMap<ImageView, Call>,
        private val coverCache: LruCache<String, Bitmap>
    ) : RecyclerView.ViewHolder(itemView) {

        private val ivBookCover = itemView.findViewById<ImageView>(R.id.ivBookCover)
        private val tvBookFormat = itemView.findViewById<TextView>(R.id.tvBookFormat)
        private val tvAvailability = itemView.findViewById<TextView>(R.id.tvAvailability)
        private val tvBookRating = itemView.findViewById<TextView>(R.id.tvBookRating)
        private val tvReviewCount = itemView.findViewById<TextView>(R.id.tvReviewCount)
        private val tvBookTitle = itemView.findViewById<TextView>(R.id.tvBookTitle)
        private val tvBookAuthor = itemView.findViewById<TextView>(R.id.tvBookAuthor)
        private val btnBookDetail = itemView.findViewById<View>(R.id.btnBookDetail)

        fun bind(book: Book, onDetailClick: (Book) -> Unit) {
            bindCoverImage(book)

            val density = itemView.resources.displayMetrics.density
            val radius = 8f * density

            val hasPhysical = book.formats.any { it.equals("Fisik", true) }
            val hasEbook = book.formats.any { it.equals("E-book", true) }

            tvBookFormat.text = when {
                hasPhysical && hasEbook -> "Fisik & E-book"
                hasEbook -> "E-book"
                hasPhysical -> "Fisik"
                else -> book.formats.joinToString(" / ").ifBlank { "-" }
            }
            tvBookFormat.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setColor(Color.parseColor("#E8EEF8"))
            }
            tvBookFormat.setTextColor(Color.parseColor("#2B4170"))

            if (book.availableFormats.isNotEmpty()) {
                tvAvailability.text = "Tersedia"
                tvAvailability.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = radius
                    setColor(Color.parseColor("#EAF3B2"))
                }
                tvAvailability.setTextColor(Color.parseColor("#434A1A"))
            } else {
                tvAvailability.text = "Dipinjam"
                tvAvailability.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = radius
                    setColor(Color.parseColor("#FEE2E2"))
                }
                tvAvailability.setTextColor(Color.parseColor("#991B1B"))
            }

            tvBookRating.text = if (book.rating > 0) {
                "★ " + String.format(Locale.getDefault(), "%.1f", book.rating)
            } else {
                "★ —"
            }

            tvReviewCount.text = if (book.reviewCount > 0) {
                "(${book.reviewCount} ulasan)"
            } else {
                "Belum ada ulasan"
            }

            tvBookTitle.text = book.title
            tvBookAuthor.text = book.author

            val clickListener = View.OnClickListener { onDetailClick(book) }
            itemView.setOnClickListener(clickListener)
            btnBookDetail.setOnClickListener(clickListener)
        }

        private fun bindCoverImage(book: Book) {
            activeCalls.remove(ivBookCover)?.cancel()

            val url = book.coverUrl.trim()
            val isHttpUrl = url.startsWith("http://", ignoreCase = true) ||
                    url.startsWith("https://", ignoreCase = true)

            if (!isHttpUrl) {
                ivBookCover.tag = "local:${book.coverResId}"
                ivBookCover.setImageResource(book.coverResId)
                return
            }

            val cached = coverCache.get(url)
            if (cached != null) {
                ivBookCover.tag = url
                ivBookCover.setImageBitmap(cached)
                return
            }

            ivBookCover.tag = url
            ivBookCover.setImageResource(book.coverResId)

            val request = runCatching { Request.Builder().url(url).build() }.getOrNull() ?: return
            val call = httpClient.newCall(request)
            activeCalls[ivBookCover] = call

            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    activeCalls.remove(ivBookCover, call)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        val bytes = if (res.isSuccessful) {
                            runCatching { res.body?.bytes() }.getOrNull()
                        } else {
                            null
                        }
                        val bitmap = if (bytes != null && bytes.isNotEmpty()) {
                            decodeSampledBitmap(bytes, 300, 420)
                        } else {
                            null
                        }

                        if (bitmap != null) {
                            coverCache.put(url, bitmap)
                        }

                        ivBookCover.post {
                            activeCalls.remove(ivBookCover, call)
                            if (ivBookCover.tag == url && bitmap != null) {
                                ivBookCover.setImageBitmap(bitmap)
                            }
                        }
                    }
                }
            })
        }

        private fun decodeSampledBitmap(bytes: ByteArray, reqW: Int, reqH: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            if (bounds.outHeight > reqH || bounds.outWidth > reqW) {
                val halfH = bounds.outHeight / 2
                val halfW = bounds.outWidth / 2
                while ((halfH / sample) >= reqH && (halfW / sample) >= reqW) {
                    sample *= 2
                }
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }
    }
}