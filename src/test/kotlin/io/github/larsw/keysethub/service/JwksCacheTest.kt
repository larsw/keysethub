package io.github.larsw.keysethub.service

import arrow.core.Some
import arrow.core.None
import io.github.larsw.keysethub.model.FetchAttempt
import io.github.larsw.keysethub.model.ProviderJwks
import io.github.larsw.keysethub.TestJwkData
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.time.Instant

class JwksCacheTest : FunSpec({

    test("updateProvider should store provider JWKs in cache") {
        val cache = JwksCache()
        val jwkSet = TestJwkData.generateJwkSet(2, "test")
        val providerJwks = ProviderJwks(
            providerName = "test-provider",
            jwkSet = jwkSet,
            fetchedAt = Instant.now()
        )

        cache.updateProvider(providerJwks)

        val result = cache.getProviderJwks("test-provider")
        result.shouldBeInstanceOf<Some<ProviderJwks>>()
        result.value.providerName shouldBe "test-provider"
        result.value.jwkSet.keys.size shouldBe 2
    }

    test("getProviderJwks should return None for unknown provider") {
        val cache = JwksCache()

        val result = cache.getProviderJwks("unknown-provider")

        result.shouldBeInstanceOf<None>()
    }

    test("getProviderNames should return all cached provider names") {
        val cache = JwksCache()
        cache.updateProvider(ProviderJwks("provider-a", TestJwkData.generateJwkSet(1, "a"), Instant.now()))
        cache.updateProvider(ProviderJwks("provider-b", TestJwkData.generateJwkSet(1, "b"), Instant.now()))
        cache.updateProvider(ProviderJwks("provider-c", TestJwkData.generateJwkSet(1, "c"), Instant.now()))

        val names = cache.getProviderNames()

        names shouldContainExactlyInAnyOrder listOf("provider-a", "provider-b", "provider-c")
    }

    test("getMergedJwkSet should return all keys from all providers") {
        val cache = JwksCache()
        cache.updateProvider(ProviderJwks("provider-a", TestJwkData.generateJwkSet(2, "a"), Instant.now()))
        cache.updateProvider(ProviderJwks("provider-b", TestJwkData.generateJwkSet(3, "b"), Instant.now()))

        val merged = cache.getMergedJwkSet()

        merged.keys.size shouldBe 5
    }

    test("getMergedJwkSet should return empty set when no providers are cached") {
        val cache = JwksCache()

        val merged = cache.getMergedJwkSet()

        merged.keys.size shouldBe 0
    }

    test("recordFetchAttempt should store fetch attempts") {
        val cache = JwksCache()
        val attempt = FetchAttempt(
            providerName = "test-provider",
            timestamp = Instant.now(),
            success = true,
            keysCount = 5
        )

        cache.recordFetchAttempt(attempt)

        val attempts = cache.getFetchAttempts("test-provider")
        attempts.size shouldBe 1
        attempts.first().success shouldBe true
        attempts.first().keysCount shouldBe 5
    }

    test("recordFetchAttempt should limit stored attempts to MAX_FETCH_ATTEMPTS_PER_PROVIDER") {
        val cache = JwksCache()

        // Record 150 attempts (more than the limit of 100)
        repeat(150) { index ->
            cache.recordFetchAttempt(
                FetchAttempt(
                    providerName = "test-provider",
                    timestamp = Instant.now(),
                    success = true,
                    keysCount = index
                )
            )
        }

        val attempts = cache.getFetchAttempts("test-provider")
        attempts.size shouldBe 100
        // Should keep the most recent attempts (last 100)
        attempts.first().keysCount shouldBe 50
        attempts.last().keysCount shouldBe 149
    }

    test("getAllFetchAttempts should return attempts for all providers") {
        val cache = JwksCache()
        cache.recordFetchAttempt(FetchAttempt("provider-a", Instant.now(), true, keysCount = 1))
        cache.recordFetchAttempt(FetchAttempt("provider-b", Instant.now(), false, errorMessage = "error"))

        val allAttempts = cache.getAllFetchAttempts()

        allAttempts.keys shouldContainExactlyInAnyOrder listOf("provider-a", "provider-b")
        allAttempts["provider-a"]!!.first().success shouldBe true
        allAttempts["provider-b"]!!.first().success shouldBe false
    }

    test("getCacheStats should return correct statistics") {
        val cache = JwksCache()
        cache.updateProvider(ProviderJwks("provider-a", TestJwkData.generateJwkSet(2, "a"), Instant.now()))
        cache.updateProvider(ProviderJwks("provider-b", TestJwkData.generateJwkSet(3, "b"), Instant.now()))
        cache.recordFetchAttempt(FetchAttempt("provider-a", Instant.now(), true, keysCount = 2))
        cache.recordFetchAttempt(FetchAttempt("provider-b", Instant.now(), true, keysCount = 3))

        val stats = cache.getCacheStats()

        stats.providerCount shouldBe 2
        stats.totalKeys shouldBe 5
        stats.providers.size shouldBe 2
    }

    test("updateProvider should replace existing provider data") {
        val cache = JwksCache()
        val initialJwkSet = TestJwkData.generateJwkSet(2, "initial")
        val updatedJwkSet = TestJwkData.generateJwkSet(5, "updated")

        cache.updateProvider(ProviderJwks("test-provider", initialJwkSet, Instant.now()))
        cache.updateProvider(ProviderJwks("test-provider", updatedJwkSet, Instant.now()))

        val result = cache.getProviderJwks("test-provider")
        result.shouldBeInstanceOf<Some<ProviderJwks>>()
        result.value.jwkSet.keys.size shouldBe 5
    }
})

