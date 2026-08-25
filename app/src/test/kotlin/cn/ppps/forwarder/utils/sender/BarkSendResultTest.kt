package cn.ppps.forwarder.utils.sender

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarkSendResultTest {

    @Test
    fun code200IsSuccess() {
        val result = BarkSendResult.fromResponse("""{"code":200,"message":"success","timestamp":1}""")

        assertEquals(BarkSendOutcome.SUCCESS, result.outcome)
        assertEquals(2, result.logStatus)
        assertTrue(result.isSuccess)
        assertFalse(result.shouldRetry)
    }

    @Test
    fun explicitBarkFailureIsNotWorkerSuccessOrRetry() {
        val sensitiveMessage = "invalid device-key-123"
        val result = BarkSendResult.fromResponse("""{"code":400,"message":"$sensitiveMessage"}""")

        assertEquals(BarkSendOutcome.BUSINESS_FAILURE, result.outcome)
        assertEquals(0, result.logStatus)
        assertFalse(result.isSuccess)
        assertFalse(result.shouldRetry)
        assertFalse(result.detail.contains(sensitiveMessage))
    }

    @Test
    fun malformedResponseIsParseFailure() {
        val result = BarkSendResult.fromResponse("not-json")

        assertEquals(BarkSendOutcome.PARSE_FAILURE, result.outcome)
        assertEquals(0, result.logStatus)
        assertFalse(result.shouldRetry)
    }

    @Test
    fun uncertainNetworkAndTimeoutResultsNeverAutoRetry() {
        val network = BarkSendResult.networkFailure("offline")
        val timeout = BarkSendResult.timeout("timeout")

        assertEquals(BarkSendOutcome.NETWORK_FAILURE, network.outcome)
        assertEquals(BarkSendOutcome.TIMEOUT, timeout.outcome)
        assertFalse(network.shouldRetry)
        assertFalse(timeout.shouldRetry)
    }
}
