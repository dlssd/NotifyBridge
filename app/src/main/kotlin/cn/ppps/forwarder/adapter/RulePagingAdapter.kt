package cn.ppps.forwarder.adapter

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.paging.PagingDataAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import cn.ppps.forwarder.R
import cn.ppps.forwarder.adapter.RulePagingAdapter.MyViewHolder
import cn.ppps.forwarder.database.entity.Rule
import cn.ppps.forwarder.databinding.AdapterRulesCardViewListItemBinding
import cn.ppps.forwarder.utils.FILED_MULTI_MATCH
import cn.ppps.forwarder.utils.FILED_PACKAGE_NAME
import cn.ppps.forwarder.utils.FILED_UID
import cn.ppps.forwarder.utils.STATUS_OFF
import cn.ppps.forwarder.utils.TYPE_BARK

@Suppress("EmptyMethod")
class RulePagingAdapter(private val itemClickListener: OnItemClickListener) : PagingDataAdapter<Rule, MyViewHolder>(diffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MyViewHolder {
        val binding = AdapterRulesCardViewListItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return MyViewHolder(binding)
    }

    override fun onBindViewHolder(holder: MyViewHolder, position: Int) {
        val item = getItem(position)
        if (item != null) {
            val context = holder.itemView.context
            val packageName = extractCondition(item, FILED_PACKAGE_NAME)
            val uid = extractCondition(item, FILED_UID)
            val appLabel = packageName?.let { resolveAppLabel(context, it) }
            holder.binding.ivRuleImage.setImageDrawable(
                packageName?.let { resolveAppIcon(context, it) }
                    ?: ContextCompat.getDrawable(context, item.imageId)
            )
            holder.binding.tvRuleMatch.text = item.title.ifBlank {
                appLabel ?: context.getString(R.string.rule_unnamed)
            }
            holder.binding.tvRuleApp.text = buildString {
                append(appLabel ?: packageName ?: uid?.let { "UID $it" } ?: context.getString(R.string.rule_all_apps))
                if (!packageName.isNullOrBlank() && appLabel != packageName) append(" · ").append(packageName)
                if (!uid.isNullOrBlank() && !packageName.isNullOrBlank()) append(" · UID ").append(uid)
            }
            holder.binding.tvRuleDestination.text = if (item.senderList.any { it.type == TYPE_BARK }) {
                context.getString(R.string.rule_send_to_bark)
            } else {
                context.getString(R.string.rule_bark_not_configured)
            }
            val enabled = item.status != STATUS_OFF
            holder.binding.tvRuleStatus.setText(if (enabled) R.string.status_enabled else R.string.status_disabled)
            holder.binding.tvRuleStatus.setTextColor(
                ContextCompat.getColor(context, if (enabled) R.color.notifybridge_success else R.color.notifybridge_warning)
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

    private fun extractCondition(rule: Rule, field: String): String? {
        if (rule.filed == field) return rule.value.takeIf { it.isNotBlank() }
        if (rule.filed != FILED_MULTI_MATCH) return null
        return rule.value.lineSequence().map { it.trim() }.firstNotNullOfOrNull { line ->
            val parts = line.split(Regex("\\s+"), limit = 5)
            if (parts.size == 5 && parts[2] == field) parts[4].trim().takeIf { it.isNotBlank() } else null
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveAppLabel(context: android.content.Context, packageName: String): String =
        runCatching {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(packageName)

    @Suppress("DEPRECATION")
    private fun resolveAppIcon(context: android.content.Context, packageName: String) =
        runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()

    class MyViewHolder(val binding: AdapterRulesCardViewListItemBinding) : RecyclerView.ViewHolder(binding.root)
    interface OnItemClickListener {
        fun onItemClicked(view: View?, item: Rule)
        fun onItemRemove(view: View?, id: Int)
    }

    companion object {
        var diffCallback: DiffUtil.ItemCallback<Rule> = object : DiffUtil.ItemCallback<Rule>() {
            override fun areItemsTheSame(oldItem: Rule, newItem: Rule): Boolean {
                return oldItem.id == newItem.id
            }

            @SuppressLint("DiffUtilEquals")
            override fun areContentsTheSame(oldItem: Rule, newItem: Rule): Boolean {
                return oldItem === newItem
            }
        }
    }
}
