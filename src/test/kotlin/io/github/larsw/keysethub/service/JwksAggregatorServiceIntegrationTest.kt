package io.github.larsw.keysethub.service

import arrow.core.Some
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.*
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import io.github.larsw.keysethub.KeysetHubApplication
import io.github.larsw.keysethub.TestJwkData
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

@SpringBootTest(classes = [KeysetHubApplication::class])
class JwksAggregatorServiceIntegrationTest(
    private val aggregatorService: JwksAggregatorService
) : FunSpec() {

    companion object {
        private val wireMockServer = WireMockServer(wireMockConfig().dynamicPort())

        @JvmStatic
        @DynamicPropertySource
        fun configureProperties(registry: DynamicPropertyRegistry) {
            wireMockServer.start()
            val baseUrl = wireMockServer.baseUrl()

            registry.add("keyset-hub.refresh-interval") { "PT1H" }
            registry.add("keyset-hub.oidc-providers[0].name") { "provider-alpha" }
            registry.add("keyset-hub.oidc-providers[0].well-known-url") { "$baseUrl/alpha/.well-known/openid-configuration" }
            registry.add("keyset-hub.oidc-providers[1].name") { "provider-beta" }
            registry.add("keyset-hub.oidc-providers[1].well-known-url") { "$baseUrl/beta/.well-known/openid-configuration" }

            val jwkSetAlpha = TestJwkData.generateJwkSet(2, "alpha")
            val jwkSetBeta = TestJwkData.generateJwkSet(4, "beta")

            // Provider Alpha stubs
            wireMockServer.stubFor(
                get(urlEqualTo("/alpha/.well-known/openid-configuration"))
                    .willReturn(
                        aResponse()
                            .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                            .withBody(TestJwkData.createOpenIdConfigResponse("$baseUrl/alpha/jwks"))
                    )
            )
            wireMockServer.stubFor(
                get(urlEqualTo("/alpha/jwks"))
                    .willReturn(
                        aResponse()
                            .withHeader("Content-Type", "application/jwk-set+json")
                            .withBody(jwkSetAlpha.toString())
                    )
            )

            // Provider Beta stubs
            wireMockServer.stubFor(
                get(urlEqualTo("/beta/.well-known/openid-configuration"))
                    .willReturn(
                        aResponse()
                            .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                            .withBody(TestJwkData.createOpenIdConfigResponse("$baseUrl/beta/jwks"))
                    )
            )
            wireMockServer.stubFor(
                get(urlEqualTo("/beta/jwks"))
                    .willReturn(
                        aResponse()
                            .withHeader("Content-Type", "application/jwk-set+json")
                            .withBody(jwkSetBeta.toString())
                    )
            )
        }
    }

    init {
        beforeSpec {
            // Wait for initial fetch to complete
            Thread.sleep(2000)
        }

        afterSpec {
            wireMockServer.stop()
        }

        test("getMergedJwkSet should return all keys from all providers") {
            val mergedJwkSet = aggregatorService.getMergedJwkSet()

            mergedJwkSet.keys.size shouldBe 6 // 2 + 4 keys
        }

        test("getProviderJwkSet should return JWK set for specific provider") {
            val result = aggregatorService.getProviderJwkSet("provider-alpha")

            result.shouldBeInstanceOf<Some<*>>()
            (result as Some).value.keys.size shouldBe 2
        }

        test("getProviderNames should return all provider names") {
            val names = aggregatorService.getProviderNames()

            names shouldContainExactlyInAnyOrder listOf("provider-alpha", "provider-beta")
        }

        test("getCacheStats should return correct statistics") {
            val stats = aggregatorService.getCacheStats()

            stats.providerCount shouldBe 2
            stats.totalKeys shouldBe 6
        }

        test("getAllFetchAttempts should return successful fetch attempts") {
            val attempts = aggregatorService.getAllFetchAttempts()

            attempts.keys shouldContainExactlyInAnyOrder listOf("provider-alpha", "provider-beta")
            attempts.values.forEach { providerAttempts ->
                providerAttempts.any { it.success } shouldBe true
            }
        }
    }
}

