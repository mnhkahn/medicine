package com.cyeam.medicine.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.cyeam.medicine.R
import com.cyeam.medicine.data.CycleType
import com.cyeam.medicine.data.Medicine
import com.cyeam.medicine.data.MedicineType

data class MedicineCardItem(
    val medicine: Medicine,
    val isCompletedToday: Boolean
)

class MedicineAdapter(
    private val onPrimaryAction: (MedicineCardItem) -> Unit,
    private val onMoreClick: (View, Medicine) -> Unit
) : ListAdapter<MedicineCardItem, MedicineAdapter.MedicineViewHolder>(DiffCallback) {

    inner class MedicineViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val viewAccentBar: View = itemView.findViewById(R.id.viewAccentBar)
        val tvTime: TextView = itemView.findViewById(R.id.tvTime)
        val tvCycleBadge: TextView = itemView.findViewById(R.id.tvCycleBadge)
        val tvTodayStatus: TextView = itemView.findViewById(R.id.tvTodayStatus)
        val btnMore: ImageButton = itemView.findViewById(R.id.btnMore)
        val tvName: TextView = itemView.findViewById(R.id.tvName)
        val tvTypeBadge: TextView = itemView.findViewById(R.id.tvTypeBadge)
        val tvDosage: TextView = itemView.findViewById(R.id.tvDosage)
        val btnAction: TextView = itemView.findViewById(R.id.btnAction)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MedicineViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_medicine, parent, false)
        return MedicineViewHolder(view)
    }

    override fun onBindViewHolder(holder: MedicineViewHolder, position: Int) {
        val item = getItem(position)
        val medicine = item.medicine
        val context = holder.itemView.context
        val isKegel = medicine.type == MedicineType.KEGEL

        // 左侧 4dp 语义色条
        holder.viewAccentBar.setBackgroundColor(
            ContextCompat.getColor(
                context,
                if (isKegel) R.color.accent_kegel else R.color.accent_medicine
            )
        )

        // 顶部行：时间 + 周期胶囊 + 今日打卡状态
        holder.tvTime.text = String.format("%02d:%02d", medicine.timeHour, medicine.timeMinute)
        holder.tvCycleBadge.text = when (medicine.cycleType) {
            CycleType.DAILY -> context.getString(R.string.cycle_daily)
            CycleType.WEEKLY -> context.getString(R.string.cycle_weekly)
            CycleType.MONTHLY -> context.getString(R.string.cycle_monthly)
            CycleType.YEARLY -> context.getString(R.string.cycle_yearly)
        }
        holder.tvTodayStatus.visibility = if (item.isCompletedToday) View.VISIBLE else View.GONE

        // 中部：名称 + 类型徽章 + 剂量/目标
        holder.tvName.text = medicine.name
        if (isKegel) {
            holder.tvTypeBadge.text = context.getString(R.string.type_kegel)
            holder.tvTypeBadge.setBackgroundResource(R.drawable.bg_pill_kegel)
            holder.tvTypeBadge.setTextColor(ContextCompat.getColor(context, R.color.accent_kegel))
        } else {
            holder.tvTypeBadge.text = context.getString(R.string.card_badge_medicine)
            holder.tvTypeBadge.setBackgroundResource(R.drawable.bg_pill_medicine)
            holder.tvTypeBadge.setTextColor(ContextCompat.getColor(context, R.color.accent_medicine))
        }

        val dosageLabel = context.getString(if (isKegel) R.string.kegel_item_target else R.string.item_count)
        holder.tvDosage.text = if (medicine.dosage.isBlank()) {
            dosageLabel
        } else {
            "$dosageLabel · ${medicine.dosage}"
        }

        // 右侧主操作胶囊按钮
        when {
            isKegel -> {
                holder.btnAction.text = context.getString(R.string.card_action_practice)
                holder.btnAction.setBackgroundResource(R.drawable.bg_action_btn_kegel)
                holder.btnAction.setTextColor(ContextCompat.getColor(context, R.color.white))
            }
            item.isCompletedToday -> {
                holder.btnAction.text = context.getString(R.string.card_action_checked)
                holder.btnAction.setBackgroundResource(R.drawable.bg_action_btn_done)
                holder.btnAction.setTextColor(ContextCompat.getColor(context, R.color.accent_done))
            }
            else -> {
                holder.btnAction.text = context.getString(R.string.card_action_checkin)
                holder.btnAction.setBackgroundResource(R.drawable.bg_action_btn_medicine)
                holder.btnAction.setTextColor(ContextCompat.getColor(context, R.color.bg_primary))
            }
        }

        holder.btnAction.setOnClickListener { onPrimaryAction(item) }
        holder.itemView.setOnClickListener { onPrimaryAction(item) }
        holder.btnMore.setOnClickListener { onMoreClick(it, medicine) }
        holder.itemView.setOnLongClickListener {
            onMoreClick(holder.btnMore, medicine)
            true
        }
    }

    companion object DiffCallback : DiffUtil.ItemCallback<MedicineCardItem>() {
        override fun areItemsTheSame(oldItem: MedicineCardItem, newItem: MedicineCardItem): Boolean {
            return oldItem.medicine.id == newItem.medicine.id
        }

        override fun areContentsTheSame(oldItem: MedicineCardItem, newItem: MedicineCardItem): Boolean {
            return oldItem == newItem
        }
    }
}
