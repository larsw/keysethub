package io.github.larsw.keysethub.controller

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.*
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import io.github.larsw.keysethub.EntryPoint
import io.github.larsw.keysethub.TestJwkData
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.test.web.reactive.server.expectBody

@AutoConfigureWebTestClient
@SpringBootTest(
    classes = [EntryPoint::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
class JwksControllerIntegrationTest(
    private val webTestClient: WebTestClient
) : FunSpec() {

    companion object {
        private val wireMockServer = WireMockServer(wireMockConfig().dynamicPort())

        /**
         * Configures dynamic properties and WireMock stubs for providers
         */
        @JvmStatic
        @DynamicPropertySource
        fun configureProperties(registry: DynamicPropertyRegistry) {
            wireMockServer.start()
            val baseUrl = wireMockServer.baseUrl()

            registry.add("keyset-hub.refresh-interval") { "PT1H" }
            registry.add("keyset-hub.oidc-providers[0].name") { "test-provider-1" }
            registry.add("keyset-hub.oidc-providers[0].well-known-url") { "$baseUrl/provider1/.well-known/openid-configuration" }
            registry.add("keyset-hub.oidc-providers[1].name") { "test-provider-2" }
            registry.add("keyset-hub.oidc-providers[1].well-known-url") { "$baseUrl/provider2/.well-known/openid-configuration" }

            val jwkSet1 = TestJwkData.generateJwkSet(2, "provider1")
            val jwkSet2 = TestJwkData.generateJwkSet(3, "provider2")

            // Provider 1 stubs
            wireMockServer.stubFor(
                get(urlEqualTo("/provider1/.well-known/openid-configuration"))
                    .willReturn(
                        aResponse()
                            .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                            .withBody(TestJwkData.createOpenIdConfigResponse("$baseUrl/provider1/jwks"))
                    )
            )
            // Stubs JWKS endpoint for provider one
            wireMockServer.stubFor(
                get(urlEqualTo("/provider1/jwks"))
                    .willReturn(
                        aResponse()
                            .withHeader("Content-Type", "application/jwk-set+json")
                            .withBody(jwkSet1.toString())
                    )
            )

            // Provider 2 stubs
            wireMockServer.stubFor(
                get(urlEqualTo("/provider2/.well-known/openid-configuration"))
                    .willReturn(
                        aResponse()
                            .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                            .withBody(TestJwkData.createOpenIdConfigResponse("$baseUrl/provider2/jwks"))
                    )
            )
            // Mocks JWKS endpoint for provider two
            wireMockServer.stubFor(
                get(urlEqualTo("/provider2/jwks"))
                    .willReturn(
                        aResponse()
                            .withHeader("Content-Type", "application/jwk-set+json")
                            .withBody(jwkSet2.toString())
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

        // Verifies merged JWK set endpoint with content assertions
        test("GET /oauth2/jwks should return merged JWK set with correct content type") {
            webTestClient.get()
                .uri("/oauth2/jwks")
                .exchange()
                .expectStatus().isOk
                .expectHeader().contentTypeCompatibleWith("application/jwk-set+json")
                .expectBody<String>()
                .consumeWith { result ->
                    val body = result.responseBody!!
                    body shouldContain "\"keys\""
                    body shouldContain "provider1"
                    body shouldContain "provider2"
                }
        }

        // Validates provider list endpoint with expected names
        test("GET /oauth2/providers should return list of provider names") {
            webTestClient.get()
                .uri("/oauth2/providers")
                .exchange()
                .expectStatus().isOk
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody<List<String>>()
                .consumeWith { result ->
                    result.responseBody!! shouldContainExactlyInAnyOrder listOf("test-provider-1", "test-provider-2")
                }
        }

        // Retrieves and validates JWK set for specific provider
        test("GET /oauth2/jwks/{providerName} should return JWK set for specific provider") {
            webTestClient.get()
                .uri("/oauth2/jwks/test-provider-1")
                .exchange()
                .expectStatus().isOk
                .expectHeader().contentTypeCompatibleWith("application/jwk-set+json")
                .expectBody<String>()
                .consumeWith { result ->
                    val body = result.responseBody!!
                    body shouldContain "\"keys\""
                    body shouldContain "provider1"
                }
        }

        // Verifies JWK set retrieval for unknown provider returns 404
        test("GET /oauth2/jwks/{providerName} should return 404 for unknown provider") {
            webTestClient.get()
                .uri("/oauth2/jwks/unknown-provider")
                .exchange()
                .expectStatus().isNotFound
        }

        // Verifies health endpoint returns expected status and metrics
        test("GET /health should return UP status when providers are loaded") {
            webTestClient.get()
                .uri("/health")
                .exchange()
                .expectStatus().isOk
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody<Map<String, Any>>()
                .consumeWith { result ->
                    val body = result.responseBody!!
                    body["status"] shouldBe "UP"
                    (body["providers"] as Int) shouldBe 2
                    (body["totalKeys"] as Int) shouldBe 5
                }
        }

        // Verifies cache statistics endpoint returns expected values
        test("GET /admin/stats should return cache statistics") {
            webTestClient.get()
                .uri("/admin/stats")
                .exchange()
                .expectStatus().isOk
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody<Map<String, Any>>()
                .consumeWith { result ->
                    val body = result.responseBody!!
                    body["providerCount"] shouldBe 2
                    body["totalKeys"] shouldBe 5
                }
        }

        // Verifies fetch attempt history is returned successfully
        test("GET /admin/fetch-attempts should return fetch attempt history") {
            webTestClient.get()
                .uri("/admin/fetch-attempts")
                .exchange()
                .expectStatus().isOk
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody<Map<String, List<Map<String, Any>>>>()
                .consumeWith { result ->
                    val body = result.responseBody!!
                    body.keys shouldContainExactlyInAnyOrder listOf("test-provider-1", "test-provider-2")
                    body["test-provider-1"]!!.first()["success"] shouldBe true
                    body["test-provider-2"]!!.first()["success"] shouldBe true
                }
        }
    }
}

