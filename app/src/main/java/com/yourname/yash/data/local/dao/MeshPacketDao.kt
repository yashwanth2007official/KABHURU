package com.yourname.yash.data.local.dao

import androidx.room.*
import com.yourname.yash.data.local.entities.MeshPacketLocal

@Dao
interface MeshPacketDao {
    @Query("SELECT * FROM mesh_packets ORDER BY ts DESC LIMIT 1000")
    suspend fun getAllPackets(): List<MeshPacketLocal>

    @Query("SELECT mid FROM mesh_packets")
    suspend fun getAllPacketIds(): List<String>

    @Query("SELECT mid FROM mesh_packets ORDER BY ts DESC LIMIT 100")
    suspend fun getRecentPacketIds(): List<String>

    @Query("SELECT * FROM mesh_packets WHERE mid = :mid")
    suspend fun getPacketById(mid: String): MeshPacketLocal?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPacket(packet: MeshPacketLocal)

    @Query("DELETE FROM mesh_packets WHERE ts < :threshold")
    suspend fun pruneOldPackets(threshold: Long)
}
