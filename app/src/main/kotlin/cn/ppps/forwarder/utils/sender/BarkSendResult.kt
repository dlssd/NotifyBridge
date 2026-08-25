package cn.ppps.forwarder.utils.sender

import cn.ppps.forwarder.entity.result.BarkResult
import com.google.gson.Gson

enum class BarkSendOutcome {
    SUCCESS,
    BUSINESS_FAILURE,
    NETWORK_FAILURE,
    TIMEOUT,
    PARSE_FAILURE,
    CANCELLED,
    CONFIGURATION_FAILURE,
}

data class BarkSendResult(
    val outcome: BarkSendOutcome,
    val detail: String,
) {
    val isSuccess: Boolean
        get() = outcome == BarkSendOutcome.SUCCESS

    val logStatus: Int
        get() = if (isSuccess) 2 else 0

    // Bark has no idempotency key, so uncertain outcomes must not be retried automatically.
    val shouldRetry: Boolean
        get() = false

    companion object {
        fun fromResponse(response: String): BarkSendResult {
            return try {
                val result = Gson().fromJson(response, BarkResult::class.java)
                    ?: return BarkSendResult(BarkSendOutcome.PARSE_FAILURE, "Bark response was empty")
                if (result.code == 200L) {
                    BarkSendResult(BarkSendOutcome.SUCCESS, "Bark request succeeded (code=200)")
                } else {
                    BarkSendResult(
                        BarkSendOutcome.BUSINESS_FAILURE,
                        "Bark server rejected the request (code=${result.code})",
                    )
                }
            } catch (exception: Exception) {
                BarkSendResult(
                    BarkSendOutcome.PARSE_FAILURE,
                    "Bark response parse failed: ${exception.javaClass.simpleName}",
                )
            }
        }

        fun networkFailure(detail: String) = BarkSendResult(BarkSendOutcome.NETWORK_FAILURE, detail)

        fun timeout(detail: String) = BarkSendResult(BarkSendOutcome.TIMEOUT, detail)

        fun cancelled(detail: String) = BarkSendResult(BarkSendOutcome.CANCELLED, detail)

        fun parseFailure(detail: String) = BarkSendResult(BarkSendOutcome.PARSE_FAILURE, detail)

        fun configurationFailure(detail: String) = BarkSendResult(BarkSendOutcome.CONFIGURATION_FAILURE, detail)
    }
}
