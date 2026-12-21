package com.bakaroo.bingogateway.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PaymentEventDaoTest {
    private lateinit var db: GatewayDatabase
    @Before fun setup() { db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), GatewayDatabase::class.java).build() }
    @After fun close() { db.close() }

    @Test fun duplicateFingerprintIsIgnoredAndAcknowledgementIsIdempotent() = runBlocking {
        val dao = db.events()
        val original = PaymentEvent("event-1", "fp-1", byteArrayOf(1, 2, 3), receivedAtUtc = 10)
        assertNotEquals(-1L, dao.insert(original))
        assertEquals(-1L, dao.insert(original.copy(eventId = "event-2")))
        assertEquals(1, dao.queuedCount())
        dao.delivered("event-1", 20)
        dao.delivered("event-1", 21)
        assertEquals(0, dao.queuedCount())
        assertEquals(1, dao.deliveredCount())
        assertEquals(21L, dao.lastDeliveredAt())
    }

    @Test fun queuedEventsSurviveDatabaseReopenAndDeliveredHistoryExpires() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "gateway-persistence-test.db"
        context.deleteDatabase(databaseName)
        val persistent = Room.databaseBuilder(context, GatewayDatabase::class.java, databaseName).build()
        val dao = persistent.events()
        dao.insert(PaymentEvent("queued", "queued-fp", byteArrayOf(1), receivedAtUtc = 10))
        dao.insert(PaymentEvent("old-delivered", "old-fp", byteArrayOf(2), receivedAtUtc = 20))
        dao.insert(PaymentEvent("recent-delivered", "recent-fp", byteArrayOf(3), receivedAtUtc = 30))
        dao.delivered("old-delivered", 100)
        dao.delivered("recent-delivered", 900)
        persistent.close()

        val reopened = Room.databaseBuilder(context, GatewayDatabase::class.java, databaseName).build()
        try {
            val reopenedDao = reopened.events()
            assertEquals(1, reopenedDao.queuedCount())
            assertEquals(3, reopenedDao.totalCount())
            assertEquals(1, reopenedDao.pruneDeliveredBefore(500))
            assertEquals(2, reopenedDao.totalCount())
            assertEquals(1, reopenedDao.queuedCount())
            assertEquals(1, reopenedDao.deliveredCount())
        } finally {
            reopened.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test fun receivingSimExceptionsRemainLocalAndAreNotQueuedForDelivery() = runBlocking {
        val dao = db.events()
        val exception = PaymentEvent(
            "exception-event",
            "exception-fingerprint",
            byteArrayOf(1, 2, 3),
            status = "REVIEW_REQUIRED",
            receivedAtUtc = 10,
            lastErrorCode = "AMBIGUOUS_RECEIVING_SIM",
        )

        assertNotEquals(-1L, dao.insert(exception))
        assertEquals(1, dao.reviewRequiredCount())
        assertEquals(0, dao.queuedCount())
        assertEquals("AMBIGUOUS_RECEIVING_SIM", dao.recent(1).single().lastErrorCode)
    }
}
