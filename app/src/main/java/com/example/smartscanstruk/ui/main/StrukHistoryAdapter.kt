package com.example.smartscanstruk.ui.main

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.smartscanstruk.R
import com.example.smartscanstruk.databinding.ItemStrukBinding
import com.example.smartscanstruk.databinding.ItemStrukHeaderBinding

/**
 * Adapter RecyclerView berkelompok (Header waktu + Item struk) berbasis ListAdapter dan DiffUtil.
 */
class StrukHistoryAdapter(
    private val onItemClick: (StrukListItem.StrukItem) -> Unit
) : ListAdapter<StrukListItem, RecyclerView.ViewHolder>(DiffCallback) {

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is StrukListItem.Header -> VIEW_TYPE_HEADER
        is StrukListItem.StrukItem -> VIEW_TYPE_ITEM
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> HeaderViewHolder(
                ItemStrukHeaderBinding.inflate(inflater, parent, false)
            )
            VIEW_TYPE_ITEM -> StrukItemViewHolder(
                ItemStrukBinding.inflate(inflater, parent, false),
                onItemClick
            )
            else -> throw IllegalArgumentException("Unknown viewType: $viewType")
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is StrukListItem.Header -> (holder as HeaderViewHolder).bind(item)
            is StrukListItem.StrukItem -> (holder as StrukItemViewHolder).bind(item)
        }
    }

    /** Mengembalikan item struk pada [position] jika bukan header, atau null jika header. */
    fun getSwipeableItemAt(position: Int): StrukListItem.StrukItem? {
        if (position !in 0 until itemCount) return null
        return getItem(position) as? StrukListItem.StrukItem
    }

    class HeaderViewHolder(
        private val binding: ItemStrukHeaderBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: StrukListItem.Header) {
            binding.tvHeaderTanggal.text = item.title
        }
    }

    class StrukItemViewHolder(
        private val binding: ItemStrukBinding,
        private val onItemClick: (StrukListItem.StrukItem) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundItem: StrukListItem.StrukItem? = null

        init {
            binding.cardStrukItem.setOnClickListener {
                boundItem?.let(onItemClick)
            }
        }

        fun bind(item: StrukListItem.StrukItem) {
            boundItem = item
            val context = binding.root.context
            binding.tvStrukKeterangan.text = item.keterangan
            binding.tvStrukKode.text = item.kode
            binding.tvJumlahBarang.text = context.getString(
                R.string.label_jumlah_barang,
                item.jumlahBarang
            )
            binding.tvStrukTotal.text = CurrencyFormatter.formatRupiah(item.totalHarga)
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<StrukListItem>() {
        override fun areItemsTheSame(oldItem: StrukListItem, newItem: StrukListItem): Boolean =
            oldItem.stableId == newItem.stableId

        override fun areContentsTheSame(oldItem: StrukListItem, newItem: StrukListItem): Boolean =
            oldItem == newItem
    }

    companion object {
        const val VIEW_TYPE_HEADER = 0
        const val VIEW_TYPE_ITEM = 1
    }
}
