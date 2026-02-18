package io.github.larsw.keysethub.controller

import io.github.larsw.keysethub.model.CacheStats
import io.github.larsw.keysethub.service.JwksAggregatorService
import io.github.larsw.keysethub.model.FetchAttempt
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
class JwksController(
    private val aggregatorService: JwksAggregatorService
) {
    @GetMapping("/oauth2/jwks", produces = [MediaType.APPLICATION_JSON_VALUE])
    suspend fun getJwks(): String {
        val jwkSet = aggregatorService.getMergedJwkSet()
        return jwkSet.toString()
    }

    @GetMapping("/admin/stats", produces = [MediaType.APPLICATION_JSON_VALUE])
    suspend fun getStats(): CacheStats {
        return aggregatorService.getCacheStats()
    }

    @GetMapping("/admin/fetch-attempts", produces = [MediaType.APPLICATION_JSON_VALUE])
    suspend fun getFetchAttempts(): Map<String, List<FetchAttempt>> {
        return aggregatorService.getAllFetchAttempts()
    }

    @GetMapping("/health", produces = [MediaType.APPLICATION_JSON_VALUE])
    suspend fun health(): Map<String, Any> {
        val stats = aggregatorService.getCacheStats()
        return mapOf(
            "status" to if (stats.providerCount > 0) "UP" else "DEGRADED",
            "providers" to stats.providerCount,
            "totalKeys" to stats.totalKeys
        )
    }
}

