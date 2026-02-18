package io.github.larsw.keysethub.model

import java.time.Instant

sealed class JwksFetchError {
    abstract val providerName: String
    abstract val timestamp: Instant
    abstract val message: String

    data class OpenIdConfigFetchError(
        override val providerName: String,
        override val timestamp: Instant,
        override val message: String,
        val url: String,
        val cause: Throwable? = null
    ) : JwksFetchError()

    data class JwksEndpointFetchError(
        override val providerName: String,
        override val timestamp: Instant,
        override val message: String,
        val jwksUri: String,
        val cause: Throwable? = null
    ) : JwksFetchError()

    data class ParseError(
        override val providerName: String,
        override val timestamp: Instant,
        override val message: String,
        val cause: Throwable? = null
    ) : JwksFetchError()
}

