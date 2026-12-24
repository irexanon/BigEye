package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BigEyeDatabase
import com.example.data.local.ConnectionEventEntity
import com.example.data.local.DomainRuleEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var db: BigEyeDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, BigEyeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertTrue("Expected non-blank app_name", appName.isNotBlank())
    }

    @Test
    fun `passive bucket deltas and blocked connections aggregate into totals`() = runTest {
        val dao = db.bigEyeDao()
        val now = System.currentTimeMillis()

        dao.mergeSocketDelta(
            uid = 10123,
            packageName = "com.example.target",
            appName = "Target App",
            domain = "cdn.target.com",
            bytesSentDelta = 1200L,
            bytesReceivedDelta = 4800L,
            timestamp = now,
            isSystem = false,
        )

        dao.recordConnectionWithAggregates(
            ConnectionEventEntity(
                uid = 10123,
                packageName = "com.example.target",
                appName = "Target App",
                domain = "ads.target.com",
                remoteIp = "1.2.3.4",
                remotePort = 443,
                protocol = "DNS",
                blocked = true,
                timestamp = now,
            ),
            isSystem = false,
        )

        val totals = dao.observeTrafficTotalsSince(now - 3_600_000L).first()
        assertEquals(1200L, totals.totalSent)
        assertEquals(4800L, totals.totalReceived)
        assertEquals(1, totals.blockedCount)

        val appStats = dao.getAppStats(10123)
        assertEquals(1, appStats?.blockedCount)
        assertEquals(2, appStats?.domainCount)

        dao.upsertDomainRule(
            DomainRuleEntity(
                uid = 10123,
                domain = "ads.target.com",
                blockTraffic = true,
                resolvedIpsCsv = "1.2.3.4",
            )
        )
        val rules = dao.observeDomainRulesForUid(10123).first()
        assertEquals(1, rules.size)
        assertEquals("ads.target.com", rules[0].domain)
    }
}
