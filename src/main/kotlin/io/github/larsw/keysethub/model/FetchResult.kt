package io.github.larsw.keysethub.model

import com.nimbusds.jose.jwk.JWKSet
import java.time.Instant

data class ProviderJwks(
    val providerName: String,
    val jwkSet: JWKSet,
    val fetchedAt: Instant
)

data class FetchAttempt(
    val providerName: String,
    val timestamp: Instant,
    val success: Boolean,
    val errorMessage: String? = null,
    val keysCount: Int? = null
)

