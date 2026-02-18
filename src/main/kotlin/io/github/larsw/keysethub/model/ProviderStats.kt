package io.github.larsw.keysethub.model

import java.time.Instant

data class ProviderStats(
    val name: String,
    val keyCount: Int,
    val lastFetchedAt: Instant,
    val lastAttempt: FetchAttempt?
)