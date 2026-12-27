package com.bakaroo.bingogateway.data

import androidx.room.*

@Entity(tableName = "payment_events", indices = [Index(value = ["fingerprint"]), Index(value = ["status", "receivedAtUtc"])])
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
    @Query("SELECT EXISTS(SELECT 1 FROM payment_events WHERE fingerprint = :fingerprint)")
    suspend fun hasFingerprint(fingerprint: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfNewPrimaryKey(event: PaymentEvent): Long

    @Transaction
    suspend fun insert(event: PaymentEvent): Long =
        if (hasFingerprint(event.fingerprint)) -1L else insertIfNewPrimaryKey(event)

    @Query("SELECT * FROM payment_events WHERE status IN ('QUEUED','RETRYING') ORDER BY receivedAtUtc LIMIT :limit") suspend fun queued(limit: Int): List<PaymentEvent>
    @Query("SELECT * FROM payment_events ORDER BY receivedAtUtc DESC LIMIT :limit") suspend fun recent(limit: Int): List<PaymentEvent>
    @Query("UPDATE payment_events SET status='DELIVERED', deliveredAtUtc=:at, lastErrorCode=NULL WHERE eventId=:id") suspend fun delivered(id: String, at: Long)
    @Query("UPDATE payment_events SET status='RETRYING', attempts=attempts+1, lastErrorCode=:code WHERE eventId=:id AND status IN ('QUEUED','RETRYING')") suspend fun retrying(id: String, code: String)
    @Query("UPDATE payment_events SET status='TEMPORARILY_BLOCKED', lastErrorCode=:code WHERE eventId=:id AND status IN ('QUEUED','RETRYING')") suspend fun temporarilyBlocked(id: String, code: String)
    @Query("UPDATE payment_events SET status='TEMPORARILY_BLOCKED', lastErrorCode=:code WHERE status IN ('QUEUED','RETRYING')") suspend fun blockAllEligible(code: String): Int
    @Query("UPDATE payment_events SET status='REVIEW_REQUIRED', lastErrorCode=:code WHERE eventId=:id AND status IN ('QUEUED','RETRYING','TEMPORARILY_BLOCKED')") suspend fun reviewRequired(id: String, code: String)
    @Query("UPDATE payment_events SET status='PERMANENTLY_INVALID', lastErrorCode=:code WHERE eventId=:id AND status IN ('QUEUED','RETRYING')") suspend fun permanentlyInvalid(id: String, code: String)
    @Query("UPDATE payment_events SET status='QUEUED', lastErrorCode=NULL WHERE status='TEMPORARILY_BLOCKED' AND lastErrorCode IN ('GATEWAY_CONFIGURATION_UNAVAILABLE','CREDENTIAL_REJECTED','PROVIDER_INGESTION_PAUSED','PROVIDER_CONFIGURATION_INVALID','UNSUPPORTED_PARSER_VERSION','GATEWAY_RECEIVING_ACCOUNT_INACTIVE')") suspend fun unblockAfterConfigurationRecovery(): Int
    @Query("UPDATE payment_events SET status='RETRYING', lastErrorCode=NULL WHERE eventId=:id AND status='REVIEW_REQUIRED' AND lastErrorCode IN ('GATEWAY_SIM_ASSIGNMENT_MISMATCH','GATEWAY_ASSIGNMENT_VERSION_INVALID','GATEWAY_ASSIGNMENT_TIME_INVALID','GATEWAY_RECEIVING_ACCOUNT_INACTIVE','GATEWAY_DEVICE_NOT_ACTIVE')") suspend fun authorizedRetry(id: String): Int
    @Query("SELECT COUNT(*) FROM payment_events") suspend fun totalCount(): Int
    @Query("SELECT COUNT(*) FROM payment_events WHERE status='QUEUED'") suspend fun queuedCount(): Int
    @Query("SELECT COUNT(*) FROM payment_events WHERE status IN ('QUEUED','RETRYING')") suspend fun activeUploadCount(): Int
    @Query("SELECT COUNT(*) FROM payment_events WHERE status='TEMPORARILY_BLOCKED'") suspend fun temporarilyBlockedCount(): Int
    @Query("SELECT COUNT(*) FROM payment_events WHERE status='PERMANENTLY_INVALID'") suspend fun permanentlyInvalidCount(): Int
    @Query("SELECT COUNT(*) FROM payment_events WHERE status='DELIVERED'") suspend fun deliveredCount(): Int
    @Query("SELECT COUNT(*) FROM payment_events WHERE status='RETRYING'") suspend fun failedCount(): Int
    @Query("SELECT COUNT(*) FROM payment_events WHERE status='REVIEW_REQUIRED'") suspend fun reviewRequiredCount(): Int
    @Query("SELECT MAX(deliveredAtUtc) FROM payment_events") suspend fun lastDeliveredAt(): Long?
    @Query("DELETE FROM payment_events WHERE status = 'DELIVERED' AND deliveredAtUtc < :cutoffUtc")
    suspend fun pruneDeliveredBefore(cutoffUtc: Long): Int
}

@Database(entities = [PaymentEvent::class], version = 2, exportSchema = true)
abstract class GatewayDatabase : RoomDatabase() {
    abstract fun events(): PaymentEventDao

    companion object {
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                database.execSQL("DROP INDEX IF EXISTS index_payment_events_fingerprint")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_payment_events_fingerprint ON payment_events(fingerprint)")
            }
        }
    }
}
