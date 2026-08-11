package com.example.vehiclerfidtracker

import android.graphics.Color
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.vehiclerfidtracker.databinding.ItemVehicleBinding

class VehicleAdapter(
    private val onLongClick: (VehicleEntry) -> Unit
) : ListAdapter<VehicleEntry, VehicleAdapter.ViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemVehicleBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemVehicleBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(entry: VehicleEntry) {
            binding.textVehicleNumber.text = entry.vehicleNumber
            binding.textOwnerName.text = entry.ownerName
            binding.textRfidCode.text = if (entry.rfidCode.isNotBlank()) "RFID/Card: ${entry.rfidCode}" else ""

            val sourceLabel = when (entry.source) {
                "NFC_SCAN" -> "NFC scan"
                "PLATE_SCAN" -> "Plate photo scan"
                else -> "Manual entry"
            }
            val time = DateFormat.format("yyyy-MM-dd HH:mm", entry.timestamp)
            binding.textMeta.text = "$sourceLabel • $time"

            binding.textDirection.text = entry.direction
            if (entry.direction == "IN") {
                binding.textDirection.setBackgroundColor(Color.parseColor("#DFF5E3"))
                binding.textDirection.setTextColor(Color.parseColor("#1B7A3D"))
            } else {
                binding.textDirection.setBackgroundColor(Color.parseColor("#FCE4E4"))
                binding.textDirection.setTextColor(Color.parseColor("#B32424"))
            }

            binding.root.setOnLongClickListener {
                onLongClick(entry)
                true
            }
        }
    }

    companion object {
        val DIFF = object : DiffUtil.ItemCallback<VehicleEntry>() {
            override fun areItemsTheSame(a: VehicleEntry, b: VehicleEntry) = a.id == b.id
            override fun areContentsTheSame(a: VehicleEntry, b: VehicleEntry) = a == b
        }
    }
}
