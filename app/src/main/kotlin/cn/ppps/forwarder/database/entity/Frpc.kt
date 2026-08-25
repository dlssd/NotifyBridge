package cn.ppps.forwarder.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Date

/**
 * Legacy Room entity retained only to keep the existing schema and historical databases readable.
 * NotifyBridge no longer exposes or executes FRP configurations.
 */
@Entity(tableName = "Frpc")
data class Frpc(
    @PrimaryKey
    @ColumnInfo(name = "uid") var uid: String = "",
    @ColumnInfo(name = "name") var name: String = "",
    @ColumnInfo(name = "config") var config: String = "",
    @ColumnInfo(name = "autorun", defaultValue = "0") var autorun: Int = 0,
    @ColumnInfo(name = "time") var time: Date = Date(),
)
