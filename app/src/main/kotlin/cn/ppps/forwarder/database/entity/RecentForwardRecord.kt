package cn.ppps.forwarder.database.entity

import androidx.room.ColumnInfo
import java.util.Date

/**
 * Read-only projection used by the NotifyBridge dashboard.
 * It is not a Room entity and does not alter the database schema.
 */
data class RecentForwardRecord(
    @ColumnInfo(name = "source_package") val sourcePackage: String,
    @ColumnInfo(name = "notification_title") val notificationTitle: String,
    @ColumnInfo(name = "notification_content") val notificationContent: String,
    @ColumnInfo(name = "forward_time") val forwardTime: Date,
    @ColumnInfo(name = "forward_status") val forwardStatus: Int,
)
