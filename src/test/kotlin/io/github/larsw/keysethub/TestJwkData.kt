package io.github.larsw.keysethub

import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator

object TestJwkData {

    fun generateJwkSet(keyCount: Int = 2, keyIdPrefix: String = "key"): JWKSet {
        val keys = (1..keyCount).map { index ->
            RSAKeyGenerator(2048)
                .keyID("$keyIdPrefix-$index")
                .generate()
                .toPublicJWK()
        }
        return JWKSet(keys)
    }

    fun createOpenIdConfigResponse(jwksUri: String): String {
        return """
        {
            "issuer": "https://example.com",
            "authorization_endpoint": "https://example.com/authorize",
            "token_endpoint": "https://example.com/token",
            "jwks_uri": "$jwksUri"
        }
        """.trimIndent()
    }

    val sampleJwkSet: JWKSet by lazy {
        generateJwkSet(2, "sample")
    }
}

