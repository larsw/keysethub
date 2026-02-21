package io.github.larsw.keysethub.service

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.*
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import io.github.larsw.keysethub.KeysetHubApplication
import io.github.larsw.keysethub.TestJwkData
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

@SpringBootTest(classes = [KeysetHubApplication::class])
class JwksAggregatorServiceFailureTest(
    private val aggregatorService: JwksAggregatorService
) : FunSpec() {

    companion object {
        private val wireMockServer = WireMockServer(wireMockConfig().dynamicPort())

        /**
         * Configures dynamic properties; stubs successful/failing OIDC provider endpoints
         */
        @JvmStatic
        @DynamicPropertySource
        fun configureProperties(registry: DynamicPropertyRegistry) {
            wireMockServer.start()
            val baseUrl = wireMockServer.baseUrl()

            registry.add("keyset-hub.refresh-interval") { "PT1H" }
            registry.add("keyset-hub.oidc-providers[0].name") { "successful-provider" }
            registry.add("keyset-hub.oidc-providers[0].well-known-url") { "$baseUrl/success/.well-known/openid-configuration" }
            registry.add("keyset-hub.oidc-providers[1].name") { "failing-provider" }
            registry.add("keyset-hub.oidc-providers[1].well-known-url") { "$baseUrl/fail/.well-known/openid-configuration" }

            val successJwkSet = TestJwkData.generateJwkSet(3, "success")

            // Successful provider stubs
            wireMockServer.stubFor(
                get(urlEqualTo("/success/.well-known/openid-configuration"))
                    .willReturn(
                        aResponse()
                            .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                            .withBody(TestJwkData.createOpenIdConfigResponse("$baseUrl/success/jwks"))
                    )
            )
            // Mocks successful JWKS endpoint for WireMock server
            wireMockServer.stubFor(
                get(urlEqualTo("/success/jwks"))
                    .willReturn(
                        aResponse()
                            .withHeader("Content-Type", "application/jwk-set+json")
                            .withBody(successJwkSet.toString())
                    )
            )

            // Failing provider - returns 500 error
            wireMockServer.stubFor(
                get(urlEqualTo("/fail/.well-known/openid-configuration"))
                    .willReturn(
                        aResponse()
                            .withStatus(500)
                            .withBody("Internal Server Error")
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

        test("service should successfully fetch from working provider even when another fails") {
            val mergedJwkSet = aggregatorService.getMergedJwkSet()

            // Should still have keys from the successful provider
            mergedJwkSet.keys.size shouldBe 3
        }

        test("failing provider should be recorded as failed fetch attempt") {
            val attempts = aggregatorService.getAllFetchAttempts()

            val failingAttempts = attempts["failing-provider"]!!
            failingAttempts.any { !it.success } shouldBe true
        }

        test("successful provider should be recorded as successful fetch attempt") {
            val attempts = aggregatorService.getAllFetchAttempts()

            val successAttempts = attempts["successful-provider"]!!
            successAttempts.any { it.success } shouldBe true
            successAttempts.first { it.success }.keysCount shouldBe 3
        }

        test("cache stats should reflect only successful providers") {
            val stats = aggregatorService.getCacheStats()

            stats.providerCount shouldBe 1
            stats.totalKeys shouldBe 3
        }
    }
}

