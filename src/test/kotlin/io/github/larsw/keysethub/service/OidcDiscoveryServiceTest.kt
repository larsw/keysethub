package io.github.larsw.keysethub.service

import arrow.core.Either
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.*
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import io.github.larsw.keysethub.TestJwkData
import io.github.larsw.keysethub.config.OidcProvider
import io.github.larsw.keysethub.model.JwksFetchError
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.github.resilience4j.retry.RetryRegistry
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.WebClient

class OidcDiscoveryServiceTest : FunSpec({

    lateinit var wireMockServer: WireMockServer
    lateinit var service: OidcDiscoveryService

    beforeTest {
        wireMockServer = WireMockServer(wireMockConfig().dynamicPort())
        wireMockServer.start()
        service = OidcDiscoveryService(
            WebClient.builder(),
            CircuitBreakerRegistry.ofDefaults(),
            RetryRegistry.ofDefaults()
        )
    }

    afterTest {
        wireMockServer.stop()
    }

    test("fetchJwks should successfully fetch and parse JWKS from provider") {
        val jwkSet = TestJwkData.generateJwkSet(3, "test")
        val baseUrl = wireMockServer.baseUrl()

        // Stubs OpenID configuration endpoint with JWKS endpoint
        wireMockServer.stubFor(
            get(urlEqualTo("/.well-known/openid-configuration"))
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody(TestJwkData.createOpenIdConfigResponse("$baseUrl/jwks"))
                )
        )
        // Stubs JWKS endpoint with generated JWK set
        wireMockServer.stubFor(
            get(urlEqualTo("/jwks"))
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", "application/jwk-set+json")
                        .withBody(jwkSet.toString())
                )
        )

        val provider = OidcProvider(
            name = "test-provider",
            wellKnownUrl = "$baseUrl/.well-known/openid-configuration"
        )

        val result = service.fetchJwks(provider)

        result.shouldBeInstanceOf<Either.Right<*>>()
        val providerJwks = (result as Either.Right).value
        providerJwks.providerName shouldBe "test-provider"
        providerJwks.jwkSet.keys.size shouldBe 3
    }

    // Returns error when well‑known endpoint fetch fails
    test("fetchJwks should return OpenIdConfigFetchError when well-known endpoint fails") {
        val baseUrl = wireMockServer.baseUrl()

        wireMockServer.stubFor(
            get(urlEqualTo("/.well-known/openid-configuration"))
                .willReturn(
                    aResponse()
                        .withStatus(500)
                        .withBody("Internal Server Error")
                )
        )

        val provider = OidcProvider(
            name = "failing-provider",
            wellKnownUrl = "$baseUrl/.well-known/openid-configuration"
        )

        val result = service.fetchJwks(provider)

        result.shouldBeInstanceOf<Either.Left<*>>()
        val error = (result as Either.Left).value
        error.shouldBeInstanceOf<JwksFetchError.OpenIdConfigFetchError>()
        error.providerName shouldBe "failing-provider"
        error.message shouldContain "Failed to fetch OpenID configuration"
    }

    // Returns ParseError when jwks\_uri is missing from config
    test("fetchJwks should return ParseError when jwks_uri is missing from config") {
        val baseUrl = wireMockServer.baseUrl()

        wireMockServer.stubFor(
            get(urlEqualTo("/.well-known/openid-configuration"))
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""{"issuer": "https://example.com"}""")
                )
        )

        val provider = OidcProvider(
            name = "invalid-config-provider",
            wellKnownUrl = "$baseUrl/.well-known/openid-configuration"
        )

        val result = service.fetchJwks(provider)

        result.shouldBeInstanceOf<Either.Left<*>>()
        val error = (result as Either.Left).value
        error.shouldBeInstanceOf<JwksFetchError.ParseError>()
        error.message shouldContain "does not contain jwks_uri"
    }

    // Returns error when JWKS endpoint returns error
    test("fetchJwks should return JwksEndpointFetchError when JWKS endpoint fails") {
        val baseUrl = wireMockServer.baseUrl()

        wireMockServer.stubFor(
            get(urlEqualTo("/.well-known/openid-configuration"))
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody(TestJwkData.createOpenIdConfigResponse("$baseUrl/jwks"))
                )
        )
        wireMockServer.stubFor(
            get(urlEqualTo("/jwks"))
                .willReturn(
                    aResponse()
                        .withStatus(503)
                        .withBody("Service Unavailable")
                )
        )

        val provider = OidcProvider(
            name = "jwks-failing-provider",
            wellKnownUrl = "$baseUrl/.well-known/openid-configuration"
        )

        val result = service.fetchJwks(provider)

        result.shouldBeInstanceOf<Either.Left<*>>()
        val error = (result as Either.Left).value
        error.shouldBeInstanceOf<JwksFetchError.JwksEndpointFetchError>()
        error.providerName shouldBe "jwks-failing-provider"
        error.message shouldContain "Failed to fetch JWKS"
    }

    // Returns parse error when JWKS response is invalid JSON
    test("fetchJwks should return ParseError when JWKS response is invalid JSON") {
        val baseUrl = wireMockServer.baseUrl()

        wireMockServer.stubFor(
            get(urlEqualTo("/.well-known/openid-configuration"))
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody(TestJwkData.createOpenIdConfigResponse("$baseUrl/jwks"))
                )
        )
        wireMockServer.stubFor(
            get(urlEqualTo("/jwks"))
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", "application/jwk-set+json")
                        .withBody("not valid json {{{")
                )
        )

        val provider = OidcProvider(
            name = "invalid-jwks-provider",
            wellKnownUrl = "$baseUrl/.well-known/openid-configuration"
        )

        val result = service.fetchJwks(provider)

        result.shouldBeInstanceOf<Either.Left<*>>()
        val error = (result as Either.Left).value
        error.shouldBeInstanceOf<JwksFetchError.ParseError>()
        error.providerName shouldBe "invalid-jwks-provider"
        error.message shouldContain "Failed to parse JWKS"
    }
})

