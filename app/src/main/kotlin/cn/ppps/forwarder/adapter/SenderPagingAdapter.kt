package cn.ppps.forwarder.adapter

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.paging.PagingDataAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import cn.ppps.forwarder.R
import cn.ppps.forwarder.adapter.SenderPagingAdapter.MyViewHolder
import cn.ppps.forwarder.database.entity.Sender
import cn.ppps.forwarder.databinding.AdapterSendersCardViewListItemBinding
import cn.ppps.forwarder.entity.setting.BarkSetting
import cn.ppps.forwarder.utils.STATUS_OFF

@Suppress("EmptyMethod")
class SenderPagingAdapter(private val itemClickListener: OnItemClickListener) : PagingDataAdapter<Sender, MyViewHolder>(diffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MyViewHolder {
        val binding = AdapterSendersCardViewListItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return MyViewHolder(binding)
    }

    override fun onBindViewHolder(holder: MyViewHolder, position: Int) {
        val item = getItem(position)
        if (item != null) {
            holder.binding.ivImage.setImageResource(item.imageId)
            holder.binding.tvName.text = item.name
            val setting = runCatching { Gson().fromJson(item.jsonSetting, BarkSetting::class.java) }.getOrNull()
            holder.binding.tvEndpoint.text = maskEndpoint(setting?.server.orEmpty())
            val enabled = item.status != STATUS_OFF
            holder.binding.tvStatus.setText(if (enabled) R.string.bark_configured_enabled else R.string.bark_configured_paused)
            holder.binding.tvStatus.setTextColor(
                ContextCompat.getColor(holder.itemView.context, if (enabled) R.color.notifybridge_success else R.color.notifybridge_warning)
            )
            holder.binding.cardView.setOnClickListener { view -> itemClickListener.onItemClicked(view, item) }

            holder.binding.ivCopy.setOnClickListener { view: View? ->
                itemClickListener.onItemClicked(view, item)
            }
            holder.binding.ivEdit.setOnClickListener { view: View? ->
                itemClickListener.onItemClicked(view, item)
            }
            holder.binding.ivDelete.setOnClickListener { view: View? ->
                itemClickListener.onItemClicked(view, item)
            }
        }
    }

    private fun maskEndpoint(server: String): String {
        if (server.isBlank()) return ""
        return runCatching {
            val uri = android.net.Uri.parse(server)
            val firstPath = uri.pathSegments.firstOrNull()
            buildString {
                append(uri.host ?: server)
                if (!firstPath.isNullOrBlank()) append("/••••••••")
            }
        }.getOrDefault("••••••••")
    }

    class MyViewHolder(val binding: AdapterSendersCardViewListItemBinding) : RecyclerView.ViewHolder(binding.root)
    interface OnItemClickListener {
        fun onItemClicked(view: View?, item: Sender)
        fun onItemRemove(view: View?, id: Int)
    }

    companion object {
        var diffCallback: DiffUtil.ItemCallback<Sender> = object : DiffUtil.ItemCallback<Sender>() {
            override fun areItemsTheSame(oldItem: Sender, newItem: Sender): Boolean {
                return oldItem.id == newItem.id
            }

            @SuppressLint("DiffUtilEquals")
            override fun areContentsTheSame(oldItem: Sender, newItem: Sender): Boolean {
                return oldItem === newItem
            }
        }
    }
}
