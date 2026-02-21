package io.github.larsw.keysethub.service

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import com.nimbusds.jose.jwk.JWKSet
import io.github.larsw.keysethub.config.OidcProvider
import io.github.larsw.keysethub.model.JwksFetchError
import io.github.larsw.keysethub.model.ProviderJwks
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.github.resilience4j.kotlin.circuitbreaker.executeSuspendFunction
import io.github.resilience4j.kotlin.retry.executeSuspendFunction
import io.github.resilience4j.retry.Retry
import io.github.resilience4j.retry.RetryRegistry
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import org.springframework.web.reactive.function.client.awaitBody
import java.time.Instant

@Service
class OidcDiscoveryService(
    webClientBuilder: WebClient.Builder,
    circuitBreakerRegistry: CircuitBreakerRegistry,
    retryRegistry: RetryRegistry
) {
    private val logger = LoggerFactory.getLogger(OidcDiscoveryService::class.java)
    private val webClient = webClientBuilder.build()

    private val oidcDiscoveryCircuitBreaker: CircuitBreaker = circuitBreakerRegistry.circuitBreaker("oidcDiscovery")
    private val jwksFetchCircuitBreaker: CircuitBreaker = circuitBreakerRegistry.circuitBreaker("jwksFetch")
    private val oidcDiscoveryRetry: Retry = retryRegistry.retry("oidcDiscovery")
    private val jwksFetchRetry: Retry = retryRegistry.retry("jwksFetch")

    init {
        // Log circuit breaker state transitions
        oidcDiscoveryCircuitBreaker.eventPublisher
            .onStateTransition { event ->
                logger.warn("OIDC Discovery circuit breaker state transition: {} -> {}",
                    event.stateTransition.fromState,
                    event.stateTransition.toState)
            }

        jwksFetchCircuitBreaker.eventPublisher
            .onStateTransition { event ->
                logger.warn("JWKS Fetch circuit breaker state transition: {} -> {}",
                    event.stateTransition.fromState,
                    event.stateTransition.toState)
            }

        // Log retry attempts
        oidcDiscoveryRetry.eventPublisher
            .onRetry { event ->
                logger.info("OIDC Discovery retry attempt #{} due to: {}",
                    event.numberOfRetryAttempts,
                    event.lastThrowable?.message)
            }

        jwksFetchRetry.eventPublisher
            .onRetry { event ->
                logger.info("JWKS Fetch retry attempt #{} due to: {}",
                    event.numberOfRetryAttempts,
                    event.lastThrowable?.message)
            }
    }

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
        logger.debug("Fetching OpenID configuration from: {}", provider.wellKnownUrl)

        val config = try {
            oidcDiscoveryRetry.executeSuspendFunction {
                oidcDiscoveryCircuitBreaker.executeSuspendFunction {
                    webClient.get()
                        .uri(provider.wellKnownUrl)
                        .retrieve()
                        .awaitBody<Map<String, Any>>()
                }
            }
        } catch (e: Exception) {
            val errorMessage = when (e) {
                is WebClientResponseException -> "HTTP ${e.statusCode}: ${e.statusText}"
                else -> e.message ?: "Unknown error"
            }
            raise(
                JwksFetchError.OpenIdConfigFetchError(
                    providerName = provider.name,
                    timestamp = Instant.now(),
                    message = "Failed to fetch OpenID configuration after retries: $errorMessage",
                    url = provider.wellKnownUrl,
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
            jwksFetchRetry.executeSuspendFunction {
                jwksFetchCircuitBreaker.executeSuspendFunction {
                    webClient.get()
                        .uri(jwksUri)
                        .retrieve()
                        .awaitBody<String>()
                }
            }
        } catch (e: Exception) {
            val errorMessage = when (e) {
                is WebClientResponseException -> "HTTP ${e.statusCode}: ${e.statusText}"
                else -> e.message ?: "Unknown error"
            }
            raise(
                JwksFetchError.JwksEndpointFetchError(
                    providerName = providerName,
                    timestamp = Instant.now(),
                    message = "Failed to fetch JWKS after retries: $errorMessage",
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

