package io.github.larsw.keysethub.model

data class CacheStats(
    val providerCount: Int,
    val totalKeys: Int,
    val providers: List<ProviderStats>
)