package io.github.larsw.keysethub.service

import arrow.core.Option
import arrow.core.none
import arrow.core.some
import com.nimbusds.jose.jwk.JWK
import com.nimbusds.jose.jwk.JWKSet
import io.github.larsw.keysethub.model.CacheStats
import io.github.larsw.keysethub.model.FetchAttempt
import io.github.larsw.keysethub.model.ProviderJwks
import io.github.larsw.keysethub.model.ProviderStats
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

@Component
class JwksCache {
    private val logger = LoggerFactory.getLogger(JwksCache::class.java)

    private val providerCache = ConcurrentHashMap<String, ProviderJwks>()
    private val fetchAttempts = ConcurrentHashMap<String, MutableList<FetchAttempt>>()
    private val mutex = Mutex()

    private companion object {
        const val MAX_FETCH_ATTEMPTS_PER_PROVIDER = 100
    }

    suspend fun updateProvider(providerJwks: ProviderJwks) {
        mutex.withLock {
            providerCache[providerJwks.providerName] = providerJwks
            logger.debug("Updated cache for provider: {} with {} keys",
                providerJwks.providerName,
                providerJwks.jwkSet.keys.size)
        }
    }

    suspend fun getProviderJwks(providerName: String): Option<ProviderJwks> {
        return mutex.withLock {
            providerCache[providerName]?.some() ?: none()
        }
    }

    suspend fun getProviderNames(): List<String> {
        return mutex.withLock {
            providerCache.keys.toList()
        }
    }

    suspend fun getMergedJwkSet(): JWKSet {
        return mutex.withLock {
            val allKeys: List<JWK> = providerCache.values.flatMap { it.jwkSet.keys }
            JWKSet(allKeys)
        }
    }

    suspend fun recordFetchAttempt(attempt: FetchAttempt) {
        mutex.withLock {
            val attempts = fetchAttempts.getOrPut(attempt.providerName) { mutableListOf() }
            attempts.add(attempt)
            // Keep only the last N attempts per provider
            if (attempts.size > MAX_FETCH_ATTEMPTS_PER_PROVIDER) {
                val excess = attempts.size - MAX_FETCH_ATTEMPTS_PER_PROVIDER
                repeat(excess) { attempts.removeAt(0) }
            }
        }
    }

    suspend fun getFetchAttempts(providerName: String): List<FetchAttempt> {
        return mutex.withLock {
            fetchAttempts[providerName]?.toList() ?: emptyList()
        }
    }

    suspend fun getAllFetchAttempts(): Map<String, List<FetchAttempt>> {
        return mutex.withLock {
            fetchAttempts.mapValues { it.value.toList() }
        }
    }

    suspend fun getCacheStats(): CacheStats {
        return mutex.withLock {
            CacheStats(
                providerCount = providerCache.size,
                totalKeys = providerCache.values.sumOf { it.jwkSet.keys.size },
                providers = providerCache.map { (name, jwks) ->
                    ProviderStats(
                        name = name,
                        keyCount = jwks.jwkSet.keys.size,
                        lastFetchedAt = jwks.fetchedAt,
                        lastAttempt = fetchAttempts[name]?.lastOrNull()
                    )
                }
            )
        }
    }
}
