package cn.ppps.forwarder.utils

import java.net.URI
import java.util.Locale

enum class EndpointTransport {
    HTTPS,
    HTTP_INSECURE,
    INVALID,
}

/**
 * Security-only endpoint metadata. It deliberately never returns user info, path,
 * query, or fragment because Bark commonly stores its device key in the path.
 */
object EndpointSecurity {

    fun classify(endpoint: String): EndpointTransport {
        val uri = parse(endpoint) ?: return EndpointTransport.INVALID
        if (uri.host.isNullOrBlank()) return EndpointTransport.INVALID
        return when (uri.scheme?.lowercase(Locale.ROOT)) {
            "https" -> EndpointTransport.HTTPS
            "http" -> EndpointTransport.HTTP_INSECURE
            else -> EndpointTransport.INVALID
        }
    }

    fun redact(endpoint: String): String {
        val uri = parse(endpoint) ?: return "<invalid-endpoint>"
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return "<invalid-endpoint>"
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return "<invalid-endpoint>"
        val port = if (uri.port >= 0) ":${uri.port}" else ""
        return "$scheme://$host$port/***"
    }

    private fun parse(endpoint: String): URI? = try {
        URI(endpoint.trim())
    } catch (_: Exception) {
        null
    }
}
