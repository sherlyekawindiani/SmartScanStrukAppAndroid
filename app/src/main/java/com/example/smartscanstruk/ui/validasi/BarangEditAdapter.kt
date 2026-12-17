package com.example.smartscanstruk.ui.validasi

import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.smartscanstruk.R
import com.example.smartscanstruk.data.model.BarangDraft
import java.text.NumberFormat
import java.util.Locale

/**
 * Adapter daftar barang yang bisa diedit, dihapus, dan menampilkan peringatan 'perluDicek'.
 */
class BarangEditAdapter(
    private val onItemChanged: (
        tempId: String,
        nama: String?,
        quantity: Int?,
        harga: Double?
    ) -> Unit,
    private val onDeleteClick: (tempId: String) -> Unit
) : ListAdapter<BarangDraft, BarangEditAdapter.BarangViewHolder>(DiffCallback) {

    private val rupiahFormatter = NumberFormat.getCurrencyInstance(Locale("id", "ID")).apply {
        maximumFractionDigits = 0
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BarangViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_barang_edit, parent, false)
        return BarangViewHolder(view)
    }

    override fun onBindViewHolder(holder: BarangViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class BarangViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val cardItem: com.google.android.material.card.MaterialCardView? =
            itemView.findViewById(R.id.card_item_barang)
        private val etNama: EditText? = itemView.findViewById(R.id.et_nama_barang)
        private val etQty: EditText? = itemView.findViewById(R.id.et_qty_barang)
        private val etHarga: EditText? = itemView.findViewById(R.id.et_harga_barang)
        private val tvSubtotal: TextView? = itemView.findViewById(R.id.tv_subtotal_barang)
        private val tvWarning: TextView? = itemView.findViewById(R.id.tv_warning_barang)
        private val btnDelete: ImageButton? = itemView.findViewById(R.id.btn_hapus_barang)

        private var namaWatcher: TextWatcher? = null
        private var qtyWatcher: TextWatcher? = null
        private var hargaWatcher: TextWatcher? = null
        private var currentItemId: String? = null

        fun bind(item: BarangDraft) {
            val isSameItem = currentItemId == item.tempId
            currentItemId = item.tempId

            detachWatchers()

            // Sinkronkan nama hanya jika tidak sedang difokuskan atau item baru di-bind
            if (!isSameItem || etNama?.hasFocus() != true) {
                setTextSafely(etNama, item.nama)
            }

            // Sinkronkan qty hanya jika tidak sedang difokuskan atau item baru di-bind
            val qtyStr = if (item.quantity > 0) item.quantity.toString() else ""
            if (!isSameItem || etQty?.hasFocus() != true) {
                setTextSafely(etQty, qtyStr)
            }

            // Sinkronkan harga hanya jika tidak sedang difokuskan atau nilai angka berbeda saat tidak fokus
            val parsedCurrentHarga = ValidasiFormValidator.parseRupiah(etHarga?.text?.toString().orEmpty()) ?: 0.0
            val targetHargaLong = item.harga.coerceAtLeast(0.0).toLong()
            val hargaStr = if (targetHargaLong > 0L) targetHargaLong.toString() else ""
            if (!isSameItem || (etHarga?.hasFocus() != true && parsedCurrentHarga.toLong() != targetHargaLong)) {
                setTextSafely(etHarga, hargaStr)
            }

            val lineSubtotal = item.quantity.coerceAtLeast(0) * item.harga.coerceAtLeast(0.0)
            tvSubtotal?.text = rupiahFormatter.format(lineSubtotal)

            // Sorotan oranye lembut pada kartu & badge peringatan jika AI menandai perluDicek
            if (item.perluDicek) {
                tvWarning?.visibility = View.VISIBLE
                tvWarning?.text = item.alasanCek?.takeIf { it.isNotBlank() }
                    ?: "Perlu diperiksa ulang"
                cardItem?.let { card ->
                    card.strokeColor = com.google.android.material.color.MaterialColors.getColor(
                        card,
                        R.attr.colorWarningBorder,
                        androidx.core.content.ContextCompat.getColor(card.context, R.color.color_warning_border)
                    )
                    card.strokeWidth = card.resources.getDimensionPixelSize(R.dimen.warning_stroke_width)
                }
            } else {
                tvWarning?.visibility = View.GONE
                tvWarning?.text = null
                cardItem?.let { card ->
                    card.strokeColor = com.google.android.material.color.MaterialColors.getColor(
                        card,
                        com.google.android.material.R.attr.colorOutlineVariant,
                        androidx.core.content.ContextCompat.getColor(card.context, R.color.color_outline_variant)
                    )
                    card.strokeWidth = card.resources.getDimensionPixelSize(R.dimen.card_stroke_width)
                }
            }

            btnDelete?.setOnClickListener {
                onDeleteClick(item.tempId)
            }

            attachWatchers(item.tempId)
        }

        private fun setTextSafely(editText: EditText?, newValue: String) {
            editText ?: return
            if (editText.text?.toString() == newValue) return
            editText.setText(newValue)
            val safePos = newValue.length.coerceAtMost(editText.text?.length ?: 0)
            editText.setSelection(safePos)
        }

        private fun attachWatchers(tempId: String) {
            namaWatcher = simpleWatcher { text ->
                if (currentItemId == tempId) {
                    onItemChanged(tempId, text, null, null)
                }
            }.also { etNama?.addTextChangedListener(it) }

            qtyWatcher = simpleWatcher { text ->
                if (currentItemId == tempId) {
                    val cleaned = text.trimStart('0').ifEmpty { "" }
                    if (cleaned != text && etQty?.hasFocus() == true) {
                        setTextSafely(etQty, cleaned)
                    }
                    val parsedQty = cleaned.toIntOrNull() ?: 0
                    onItemChanged(tempId, null, parsedQty, null)
                }
            }.also { etQty?.addTextChangedListener(it) }

            hargaWatcher = simpleWatcher { text ->
                if (currentItemId == tempId) {
                    val digitsOnly = text.filter { it.isDigit() }
                    val normalizedDigits = digitsOnly.trimStart('0')
                    if (normalizedDigits != digitsOnly && etHarga?.hasFocus() == true) {
                        setTextSafely(etHarga, normalizedDigits)
                    }
                    val parsedHarga = normalizedDigits.toDoubleOrNull() ?: 0.0
                    onItemChanged(tempId, null, null, parsedHarga)
                }
            }.also { etHarga?.addTextChangedListener(it) }
        }

        private fun detachWatchers() {
            namaWatcher?.let { etNama?.removeTextChangedListener(it) }
            qtyWatcher?.let { etQty?.removeTextChangedListener(it) }
            hargaWatcher?.let { etHarga?.removeTextChangedListener(it) }
            namaWatcher = null
            qtyWatcher = null
            hargaWatcher = null
        }

        private fun simpleWatcher(onAfterTextChanged: (String) -> Unit): TextWatcher =
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    onAfterTextChanged(s?.toString().orEmpty())
                }
            }
    }

    companion object {
        private val DiffCallback = object : DiffUtil.ItemCallback<BarangDraft>() {
            override fun areItemsTheSame(oldItem: BarangDraft, newItem: BarangDraft): Boolean =
                oldItem.tempId == newItem.tempId

            override fun areContentsTheSame(oldItem: BarangDraft, newItem: BarangDraft): Boolean =
                oldItem == newItem
        }
    }
}