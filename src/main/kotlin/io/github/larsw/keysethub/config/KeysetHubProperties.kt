package io.github.larsw.keysethub.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "keyset-hub")
data class KeysetHubProperties(
    val refreshInterval: Duration = Duration.ofMinutes(60),
    val oidcProviders: List<OidcProvider> = emptyList()
)

data class OidcProvider(
    val name: String,
    val wellKnownUrl: String
)

