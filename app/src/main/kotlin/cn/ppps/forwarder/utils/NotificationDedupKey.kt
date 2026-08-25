package cn.ppps.forwarder.utils

/**
 * Builds a collision-safe notification identity before hashing it for the dedup history key.
 * Time is intentionally excluded so repeated delivery within the configured window is detectable.
 */
object NotificationDedupKey {

    fun create(
        type: String,
        packageName: String,
        uid: Int,
        title: String,
        text: String,
    ): String = listOf(
        type,
        packageName,
        uid.toString(),
        title,
        text,
    ).joinToString(separator = "") { value -> "${value.length}:$value" }
}
