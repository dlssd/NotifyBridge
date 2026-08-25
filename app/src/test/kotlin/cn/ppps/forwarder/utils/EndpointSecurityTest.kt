package cn.ppps.forwarder.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class EndpointSecurityTest {

    @Test
    fun classifiesHttpsHttpAndInvalidEndpoints() {
        assertEquals(
            EndpointTransport.HTTPS,
            EndpointSecurity.classify("https://api.day.app/device-key/"),
        )
        assertEquals(
            EndpointTransport.HTTP_INSECURE,
            EndpointSecurity.classify("http://192.168.1.8:8080/device-key/"),
        )
        assertEquals(EndpointTransport.INVALID, EndpointSecurity.classify("ftp://example.com/key"))
        assertEquals(EndpointTransport.INVALID, EndpointSecurity.classify("not a url"))
    }

    @Test
    fun redactionNeverContainsCredentialsPathQueryOrFragment() {
        val secret = "device-key-123"
        val redacted = EndpointSecurity.redact(
            "https://user:password@api.day.app:8443/$secret/message?token=private#fragment",
        )

        assertEquals("https://api.day.app:8443/***", redacted)
        assertFalse(redacted.contains("user"))
        assertFalse(redacted.contains("password"))
        assertFalse(redacted.contains(secret))
        assertFalse(redacted.contains("private"))
        assertFalse(redacted.contains("message"))
    }

    @Test
    fun malformedEndpointIsNotEchoedBack() {
        val secret = "secret value"

        assertEquals("<invalid-endpoint>", EndpointSecurity.redact(secret))
        assertFalse(EndpointSecurity.redact(secret).contains(secret))
    }
}
