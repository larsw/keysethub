package io.github.larsw.keysethub.service

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import com.nimbusds.jose.jwk.JWKSet
import io.github.larsw.keysethub.config.OidcProvider
import io.github.larsw.keysethub.model.JwksFetchError
import io.github.larsw.keysethub.model.ProviderJwks
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.awaitBody
import java.time.Instant

@Service
class OidcDiscoveryService(
    webClientBuilder: WebClient.Builder
) {
    private val logger = LoggerFactory.getLogger(OidcDiscoveryService::class.java)
    private val webClient = webClientBuilder.build()

    suspend fun fetchJwks(provider: OidcProvider): Either<JwksFetchError, ProviderJwks> = either {
        val jwksUri = fetchJwksUri(provider).bind()
        val jwkSet = fetchJwkSet(provider.name, jwksUri).bind()

        ProviderJwks(
            providerName = provider.name,
            jwkSet = jwkSet,
            fetchedAt = Instant.now()
        )
    }

    private suspend fun fetchJwksUri(provider: OidcProvider): Either<JwksFetchError, String> = either {
        logger.debug("Fetching OpenID configuration from: {}", provider.url)


        val config = try {
            webClient.get()
                .uri(provider.url)
                .retrieve()
                .awaitBody<Map<String, Any>>()
        } catch (e: Exception) {
            raise(
                JwksFetchError.OpenIdConfigFetchError(
                    providerName = provider.name,
                    timestamp = Instant.now(),
                    message = "Failed to fetch OpenID configuration: ${e.message}",
                    url = provider.url,
                    cause = e
                )
            )
        }

        val jwksUri = config["jwks_uri"] as? String

        ensure(jwksUri != null) {
            JwksFetchError.ParseError(
                providerName = provider.name,
                timestamp = Instant.now(),
                message = "OpenID configuration does not contain jwks_uri"
            )
        }

        logger.debug("Found jwks_uri for {}: {}", provider.name, jwksUri)
        jwksUri
    }

    private suspend fun fetchJwkSet(providerName: String, jwksUri: String): Either<JwksFetchError, JWKSet> = either {
        logger.debug("Fetching JWKS from: {}", jwksUri)

        val jwksJson = try {
            webClient.get()
                .uri(jwksUri)
                .retrieve()
                .awaitBody<String>()
        } catch (e: Exception) {
            raise(
                JwksFetchError.JwksEndpointFetchError(
                    providerName = providerName,
                    timestamp = Instant.now(),
                    message = "Failed to fetch JWKS: ${e.message}",
                    jwksUri = jwksUri,
                    cause = e
                )
            )
        }

        val jwkSet = try {
            JWKSet.parse(jwksJson)
        } catch (e: Exception) {
            raise(
                JwksFetchError.ParseError(
                    providerName = providerName,
                    timestamp = Instant.now(),
                    message = "Failed to parse JWKS: ${e.message}",
                    cause = e
                )
            )
        }

        logger.debug("Successfully parsed {} keys for provider: {}", jwkSet.keys.size, providerName)
        jwkSet
    }
}

