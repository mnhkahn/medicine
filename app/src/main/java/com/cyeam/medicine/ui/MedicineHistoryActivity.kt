package com.cyeam.medicine.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.cyeam.medicine.R
import com.cyeam.medicine.data.MedicineDatabase
import com.cyeam.medicine.data.MedicineRecord
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MedicineHistoryActivity : AppCompatActivity() {

    private val db by lazy { MedicineDatabase.getDatabase(this) }
    private lateinit var viewModel: HistoryViewModel
    private lateinit var adapter: RecordAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
        configureSystemBars()

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        val rv = findViewById<RecyclerView>(R.id.rv_history)
        val tvStatTotal = findViewById<TextView>(R.id.tvStatTotal)
        val tvStatToday = findViewById<TextView>(R.id.tvStatToday)
        val tvHistoryEmpty = findViewById<TextView>(R.id.tvHistoryEmpty)

        adapter = RecordAdapter()
        rv.adapter = adapter
        rv.layoutManager = LinearLayoutManager(this)

        viewModel = ViewModelProvider(
            this,
            HistoryViewModelFactory(db)
        )[HistoryViewModel::class.java]

        viewModel.records.observe(this) { list ->
            adapter.submitList(list)
            val completedList = list.filter { it.isCompleted }
            val startOfToday = startOfTodayMillis()
            val todayCount = completedList.count { it.takeTime >= startOfToday }

            tvStatTotal.text = getString(R.string.history_unit_times, completedList.size)
            tvStatToday.text = getString(R.string.history_unit_times, todayCount)

            val isEmpty = list.isEmpty()
            tvHistoryEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
            rv.visibility = if (isEmpty) View.GONE else View.VISIBLE
        }
    }

    private fun configureSystemBars() {
        window.statusBarColor = ContextCompat.getColor(this, R.color.bg_primary)
        window.navigationBarColor = ContextCompat.getColor(this, R.color.bg_secondary)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    private fun startOfTodayMillis(): Long {
        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}

class RecordAdapter : ListAdapter<MedicineRecord, RecordAdapter.VH>(
    object : DiffUtil.ItemCallback<MedicineRecord>() {
        override fun areItemsTheSame(old: MedicineRecord, new: MedicineRecord) = old.id == new.id
        override fun areContentsTheSame(old: MedicineRecord, new: MedicineRecord) = old == new
    }
) {
    private val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val name: TextView = itemView.findViewById(R.id.tv_name)
        val time: TextView = itemView.findViewById(R.id.tv_time)
        val status: TextView = itemView.findViewById(R.id.tv_status)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_record, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val context = holder.itemView.context
        holder.name.text = item.medicineName
        holder.time.text = formatter.format(Date(item.takeTime))
        if (item.isCompleted) {
            holder.status.text = context.getString(R.string.history_status_done)
            holder.status.setBackgroundResource(R.drawable.bg_pill_done)
            holder.status.setTextColor(ContextCompat.getColor(context, R.color.accent_done))
        } else {
            holder.status.text = context.getString(R.string.history_status_not_taken)
            holder.status.setBackgroundResource(R.drawable.bg_pill_cycle)
            holder.status.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        }
    }
}

class HistoryViewModel(val db: MedicineDatabase) : ViewModel() {
    val records = db.recordDao().getAllRecords()
}

class HistoryViewModelFactory(private val db: MedicineDatabase) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(HistoryViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return HistoryViewModel(db) as T
        }
        throw IllegalArgumentException("Unknown ViewModel")
    }
}
