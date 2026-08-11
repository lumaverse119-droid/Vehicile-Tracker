package com.example.vehiclerfidtracker

import androidx.lifecycle.LiveData
import androidx.room.*

@Dao
interface VehicleDao {

    @Query("SELECT * FROM vehicle_entries ORDER BY timestamp DESC")
    fun getAll(): LiveData<List<VehicleEntry>>

    @Query("SELECT * FROM vehicle_entries WHERE rfidCode LIKE '%' || :query || '%' " +
           "OR vehicleNumber LIKE '%' || :query || '%' OR ownerName LIKE '%' || :query || '%' " +
           "ORDER BY timestamp DESC")
    fun search(query: String): LiveData<List<VehicleEntry>>

    // Most recent entry for this plate -- used to auto-suggest IN vs OUT
    @Query("SELECT * FROM vehicle_entries WHERE vehicleNumberNormalized = :normalizedPlate " +
           "ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestByPlate(normalizedPlate: String): VehicleEntry?

    // Best-effort fuzzy lookup for a plate scanned by the camera / OCR, in case OCR
    // misses a character or two -- matches on a partial substring of the normalized plate.
    @Query("SELECT * FROM vehicle_entries WHERE vehicleNumberNormalized LIKE '%' || :normalizedPlate || '%' " +
           "OR :normalizedPlate LIKE '%' || vehicleNumberNormalized || '%' " +
           "ORDER BY timestamp DESC LIMIT 1")
    suspend fun findClosestByPlate(normalizedPlate: String): VehicleEntry?

    @Insert
    suspend fun insert(entry: VehicleEntry): Long

    @Delete
    suspend fun delete(entry: VehicleEntry)
}
