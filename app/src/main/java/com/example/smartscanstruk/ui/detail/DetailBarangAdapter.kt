package com.example.smartscanstruk.ui.detail

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.smartscanstruk.R
import com.example.smartscanstruk.data.model.Barang
import com.example.smartscanstruk.databinding.ItemBarangDetailBinding
import com.example.smartscanstruk.ui.main.CurrencyFormatter

/**
 * Adapter read-only untuk menampilkan daftar item barang pada Layar Detail maupun Layar Ubah Struk.
 */
class DetailBarangAdapter : ListAdapter<Barang, DetailBarangAdapter.BarangViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BarangViewHolder {
        val binding = ItemBarangDetailBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return BarangViewHolder(binding)
    }

    override fun onBindViewHolder(holder: BarangViewHolder, position: Int) {
        holder.bind(
            item = getItem(position),
            showDivider = position < itemCount - 1
        )
    }

    class BarangViewHolder(
        private val binding: ItemBarangDetailBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: Barang, showDivider: Boolean) {
            val context = binding.root.context
            binding.tvItemNama.text = item.nama.ifBlank { "-" }
            binding.tvItemQtyHarga.text = context.getString(
                R.string.detail_qty_price_format,
                item.quantity,
                CurrencyFormatter.formatRupiah(item.harga)
            )
            val lineTotal = hitungSubtotalItem(item)
            binding.tvItemTotal.text = CurrencyFormatter.formatRupiah(lineTotal)
            binding.dividerItem.isVisible = showDivider
        }
    }

    companion object {
        fun hitungSubtotalItem(item: Barang): Double =
            if (item.totalHarga > 0.0) {
                item.totalHarga
            } else {
                item.quantity.coerceAtLeast(0) * item.harga.coerceAtLeast(0.0)
            }

        private object DiffCallback : DiffUtil.ItemCallback<Barang>() {
            override fun areItemsTheSame(oldItem: Barang, newItem: Barang): Boolean =
                oldItem.id == newItem.id && oldItem.nama == newItem.nama

            override fun areContentsTheSame(oldItem: Barang, newItem: Barang): Boolean =
                oldItem == newItem
        }
    }
}
