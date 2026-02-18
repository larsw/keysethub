package io.github.larsw.keysethub

import io.github.larsw.keysethub.config.KeysetHubProperties
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableScheduling

@EnableScheduling
@EnableConfigurationProperties(KeysetHubProperties::class)
@SpringBootApplication
class EntryPoint

fun main(args: Array<String>) {
	runApplication<EntryPoint>(*args)
}
