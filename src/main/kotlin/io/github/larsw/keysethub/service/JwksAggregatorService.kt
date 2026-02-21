package io.github.larsw.keysethub.service

import arrow.core.Option
import arrow.fx.coroutines.parMap
import com.nimbusds.jose.jwk.JWKSet
import io.github.larsw.keysethub.config.KeysetHubProperties
import io.github.larsw.keysethub.model.CacheStats
import io.github.larsw.keysethub.model.FetchAttempt
import jakarta.annotation.PostConstruct
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import org.springframework.scheduling.TaskScheduler
import org.springframework.stereotype.Service
import java.time.Instant

@Service
class JwksAggregatorService(
    private val properties: KeysetHubProperties,
    private val discoveryService: OidcDiscoveryService,
    private val cache: JwksCache,
    private val taskScheduler: TaskScheduler
) {
    private val logger = LoggerFactory.getLogger(JwksAggregatorService::class.java)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @PostConstruct
    fun initialize() {
        logger.info("Initializing JwksAggregatorService with {} providers", properties.oidcProviders.size)
        logger.info("Refresh interval: {}", properties.refreshInterval)

        // Initial fetch
        serviceScope.launch {
            refreshAllProviders()
        }

        // Schedule periodic refresh
        taskScheduler.scheduleAtFixedRate(
            { serviceScope.launch { refreshAllProviders() } },
            Instant.now().plus(properties.refreshInterval),
            properties.refreshInterval
        )
    }

    suspend fun refreshAllProviders() {
        logger.info("Starting refresh of all OIDC providers")

        properties.oidcProviders.parMap { provider ->
            logger.debug("Fetching JWKS for provider: {}", provider.name)

            discoveryService.fetchJwks(provider).fold(
                ifLeft = { error ->
                    cache.recordFetchAttempt(
                        FetchAttempt(
                            providerName = provider.name,
                            timestamp = Instant.now(),
                            success = false,
                            errorMessage = error.message
                        )
                    )
                    logger.warn(
                        "Failed to refresh JWKS for provider: {}. Error: {}. Keeping previous cached values.",
                        provider.name,
                        error.message
                    )
                },
                ifRight = { providerJwks ->
                    cache.updateProvider(providerJwks)
                    cache.recordFetchAttempt(
                        FetchAttempt(
                            providerName = provider.name,
                            timestamp = Instant.now(),
                            success = true,
                            keysCount = providerJwks.jwkSet.keys.size
                        )
                    )
                    logger.info(
                        "Successfully refreshed JWKS for provider: {} ({} keys)",
                        provider.name,
                        providerJwks.jwkSet.keys.size
                    )
                }
            )
        }

        val stats = cache.getCacheStats()
        logger.info(
            "Refresh complete. Total providers: {}, Total keys: {}",
            stats.providerCount,
            stats.totalKeys
        )
    }

    suspend fun getMergedJwkSet(): JWKSet {
        return cache.getMergedJwkSet()
    }

    suspend fun getProviderJwkSet(providerName: String): Option<JWKSet> {
        return cache.getProviderJwks(providerName).map { it.jwkSet }
    }

    suspend fun getProviderNames(): List<String> {
        return cache.getProviderNames()
    }

    suspend fun getCacheStats(): CacheStats {
        return cache.getCacheStats()
    }

    suspend fun getAllFetchAttempts(): Map<String, List<FetchAttempt>> {
        return cache.getAllFetchAttempts()
    }
}
