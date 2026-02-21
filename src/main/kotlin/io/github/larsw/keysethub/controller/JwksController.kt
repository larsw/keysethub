package io.github.larsw.keysethub.controller

import arrow.core.getOrElse
import io.github.larsw.keysethub.model.CacheStats
import io.github.larsw.keysethub.model.FetchAttempt
import io.github.larsw.keysethub.service.JwksAggregatorService
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@RestController
class JwksController(
    private val aggregatorService: JwksAggregatorService,
    private val circuitBreakerRegistry: CircuitBreakerRegistry
) {
    companion object {
        const val APPLICATION_JWK_SET_JSON = "application/jwk-set+json"
    }

    @GetMapping("/oauth2/jwks", produces = [APPLICATION_JWK_SET_JSON])
    suspend fun getJwks(): String {
        val jwkSet = aggregatorService.getMergedJwkSet()
        return jwkSet.toString()
    }

    @GetMapping("/oauth2/jwks/{providerName}", produces = [APPLICATION_JWK_SET_JSON])
    suspend fun getProviderJwks(@PathVariable providerName: String): ResponseEntity<String> {
        return aggregatorService.getProviderJwkSet(providerName)
            .map { jwkSet -> ResponseEntity.ok(jwkSet.toString()) }
            .getOrElse { ResponseEntity.notFound().build() }
    }

    @GetMapping("/oauth2/providers", produces = [MediaType.APPLICATION_JSON_VALUE])
    suspend fun getProviders(): List<String> {
        return aggregatorService.getProviderNames()
    }

    @GetMapping("/admin/stats", produces = [MediaType.APPLICATION_JSON_VALUE])
    suspend fun getStats(): CacheStats {
        return aggregatorService.getCacheStats()
    }

    @GetMapping("/admin/fetch-attempts", produces = [MediaType.APPLICATION_JSON_VALUE])
    suspend fun getFetchAttempts(): Map<String, List<FetchAttempt>> {
        return aggregatorService.getAllFetchAttempts()
    }

    @GetMapping("/admin/circuit-breakers", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun getCircuitBreakers(): Map<String, CircuitBreakerStatus> {
        return circuitBreakerRegistry.allCircuitBreakers.associate { cb ->
            cb.name to CircuitBreakerStatus(
                state = cb.state.name,
                failureRate = cb.metrics.failureRate,
                slowCallRate = cb.metrics.slowCallRate,
                numberOfBufferedCalls = cb.metrics.numberOfBufferedCalls,
                numberOfFailedCalls = cb.metrics.numberOfFailedCalls,
                numberOfSuccessfulCalls = cb.metrics.numberOfSuccessfulCalls,
                numberOfSlowCalls = cb.metrics.numberOfSlowCalls,
                numberOfNotPermittedCalls = cb.metrics.numberOfNotPermittedCalls
            )
        }
    }

    @GetMapping("/health", produces = [MediaType.APPLICATION_JSON_VALUE])
    suspend fun health(): Map<String, Any> {
        val stats = aggregatorService.getCacheStats()
        val circuitBreakers = circuitBreakerRegistry.allCircuitBreakers.associate { cb ->
            cb.name to cb.state.name
        }
        return mapOf(
            "status" to if (stats.providerCount > 0) "UP" else "DEGRADED",
            "providers" to stats.providerCount,
            "totalKeys" to stats.totalKeys,
            "circuitBreakers" to circuitBreakers
        )
    }
}

data class CircuitBreakerStatus(
    val state: String,
    val failureRate: Float,
    val slowCallRate: Float,
    val numberOfBufferedCalls: Int,
    val numberOfFailedCalls: Int,
    val numberOfSuccessfulCalls: Int,
    val numberOfSlowCalls: Int,
    val numberOfNotPermittedCalls: Long
)
