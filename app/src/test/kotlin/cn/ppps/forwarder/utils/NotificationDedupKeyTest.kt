package cn.ppps.forwarder.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NotificationDedupKeyTest {

    @Test
    fun sameNotificationBuildsSameKey() {
        val first = key(uid = 10301, title = "Buyer A")
        val second = key(uid = 10301, title = "Buyer A")

        assertEquals(first, second)
    }

    @Test
    fun differentUidBuildsDifferentKey() {
        assertNotEquals(
            key(uid = 10301, title = "Buyer A"),
            key(uid = 99910301, title = "Buyer A"),
        )
    }

    @Test
    fun differentTitleBuildsDifferentKey() {
        assertNotEquals(
            key(uid = 10301, title = "Buyer A"),
            key(uid = 10301, title = "Buyer B"),
        )
    }

    @Test
    fun unknownLegacyUidIsStableAndDistinctFromRealUid() {
        val legacy = key(uid = -1, title = "Buyer A")

        assertEquals(legacy, key(uid = -1, title = "Buyer A"))
        assertNotEquals(legacy, key(uid = 10301, title = "Buyer A"))
    }

    private fun key(uid: Int, title: String): String = NotificationDedupKey.create(
        type = "app",
        packageName = "com.taobao.idlefish",
        uid = uid,
        title = title,
        text = "Are you there?",
    )
}
