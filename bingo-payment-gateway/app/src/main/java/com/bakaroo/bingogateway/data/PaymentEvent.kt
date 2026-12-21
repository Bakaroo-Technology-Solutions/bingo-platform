package com.bakaroo.bingogateway.data

import androidx.room.*

@Entity(tableName = "payment_events", indices = [Index(value = ["fingerprint"], unique = true), Index(value = ["status", "receivedAtUtc"])])
data class PaymentEvent(
    @PrimaryKey val eventId: String,
    val fingerprint: String,
    val encryptedPayload: ByteArray,
    val status: String = "QUEUED",
    val receivedAtUtc: Long,
    val deliveredAtUtc: Long? = null,
    val attempts: Int = 0,
    val lastErrorCode: String? = null,
)

@Dao
interface PaymentEventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(event: PaymentEvent): Long
    @Query("SELECT * FROM payment_events WHERE status = 'QUEUED' ORDER BY receivedAtUtc LIMIT :limit") suspend fun queued(limit: Int): List<PaymentEvent>
    @Query("SELECT * FROM payment_events ORDER BY receivedAtUtc DESC LIMIT :limit") suspend fun recent(limit: Int): List<PaymentEvent>
    @Query("UPDATE payment_events SET status='DELIVERED', deliveredAtUtc=:at, lastErrorCode=NULL WHERE eventId=:id") suspend fun delivered(id: String, at: Long)
    @Query("UPDATE payment_events SET attempts=attempts+1, lastErrorCode=:code WHERE eventId=:id AND status='QUEUED'") suspend fun failedAttempt(id: String, code: String)
    @Query("UPDATE payment_events SET status='REVIEW_REQUIRED', lastErrorCode=:code WHERE eventId=:id AND status='QUEUED'") suspend fun reviewRequired(id: String, code: String)
    @Query("SELECT COUNT(*) FROM payment_events") suspend fun totalCount(): Int
    @Query("SELECT COUNT(*) FROM payment_events WHERE status='QUEUED'") suspend fun queuedCount(): Int
    @Query("SELECT COUNT(*) FROM payment_events WHERE status='DELIVERED'") suspend fun deliveredCount(): Int
    @Query("SELECT COUNT(*) FROM payment_events WHERE status='QUEUED' AND lastErrorCode IS NOT NULL") suspend fun failedCount(): Int
    @Query("SELECT COUNT(*) FROM payment_events WHERE status='REVIEW_REQUIRED'") suspend fun reviewRequiredCount(): Int
    @Query("SELECT MAX(deliveredAtUtc) FROM payment_events") suspend fun lastDeliveredAt(): Long?
    @Query("DELETE FROM payment_events WHERE status = 'DELIVERED' AND deliveredAtUtc < :cutoffUtc")
    suspend fun pruneDeliveredBefore(cutoffUtc: Long): Int
}

@Database(entities = [PaymentEvent::class], version = 1, exportSchema = true)
abstract class GatewayDatabase : RoomDatabase() {
    abstract fun events(): PaymentEventDao
}
