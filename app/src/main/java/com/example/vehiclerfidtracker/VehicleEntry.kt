package com.example.vehiclerfidtracker

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "vehicle_entries")
data class VehicleEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rfidCode: String,             // from NFC scan, external reader, or typed manually ("" if not used)
    val vehicleNumber: String,        // as typed / read, e.g. "WP CAB-1234"
    val vehicleNumberNormalized: String, // uppercase, no spaces/dashes -- used to match plate scans & find last movement
    val ownerName: String,
    val notes: String,
    val direction: String,            // "IN" or "OUT"
    val source: String,               // "NFC_SCAN", "PLATE_SCAN", or "MANUAL"
    val photoPath: String?,           // path to the captured plate photo, if any
    val timestamp: Long = System.currentTimeMillis()
) {
    companion object {
        fun normalizePlate(raw: String): String =
            raw.uppercase().replace(Regex("[^A-Z0-9]"), "")
    }
}
