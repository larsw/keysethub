# Keyset Hub

Keyset Hub fetches the JSON Web Key Sets (JWKS) of several OpenID Connect (OIDC) providers, merges them and serves the result from a single endpoint. A service that accepts tokens from more than one provider can then use one JWKS URL.

Keys are held in memory and refreshed on a schedule (hourly by default). If a provider can't be reached, Keyset Hub keeps serving the last keys it fetched from that provider. The cache is not persisted, so it starts empty after a restart.

It is written in Kotlin on Spring Boot 4 (WebFlux), with Arrow for error handling and Resilience4j for retries and circuit breakers.

## Running

You need Java 21. The Maven wrapper downloads Maven.

```bash
git clone https://github.com/larsw/keysethub.git
cd keysethub
./mvnw spring-boot:run
```

The server listens on `http://localhost:8080`:

```bash
curl http://localhost:8080/oauth2/jwks
```

## Endpoints

| Path | Returns |
|------|---------|
| `GET /oauth2/jwks` | Merged key set from all providers |
| `GET /oauth2/jwks/{providerName}` | Key set for one provider, or 404 if no keys are cached for it |
| `GET /oauth2/providers` | Names of the providers with cached keys |
| `GET /health` | Status, provider and key counts, circuit breaker states |
| `GET /admin/stats` | Key count, last fetch time and last attempt per provider |
| `GET /admin/fetch-attempts` | The last 100 fetch attempts per provider, with errors |
| `GET /admin/circuit-breakers` | Circuit breaker states, failure rates and call counts |

The two JWKS endpoints respond with `application/jwk-set+json`, the others with `application/json`.

`/health` reports `DEGRADED` when no keys are cached, but still responds with HTTP 200. Spring Boot Actuator also exposes `health`, `info`, `circuitbreakers` and `retries` under `/actuator`.

The application does not configure any authentication, so restrict access to `/admin` and `/actuator` if the service is reachable from outside.

## Configuration

Set the providers and the refresh interval in `src/main/resources/application.yaml`. Google, Microsoft and GitHub Actions are configured by default.

```yaml
keyset-hub:
  refresh-interval: PT1H  # ISO-8601 duration
  oidc-providers:
    - name: google
      well-known-url: https://accounts.google.com/.well-known/openid-configuration
    - name: microsoft
      well-known-url: https://login.microsoftonline.com/common/v2.0/.well-known/openid-configuration
```

`name` is a label of your choice. It is used in `/oauth2/jwks/{providerName}` and in the logs.

The same file holds the retry and circuit breaker settings:

```yaml
resilience4j:
  circuitbreaker:
    configs:
      default:
        failure-rate-threshold: 50          # percent
        wait-duration-in-open-state: PT30S
        sliding-window-size: 10             # calls
  retry:
    configs:
      default:
        max-attempts: 3                     # including the first call
        wait-duration: PT1S
```

There are two circuit breakers: `oidcDiscovery` for fetching provider metadata and `jwksFetch` for fetching keys. All providers share them, so repeated failures from one provider can briefly block refreshes for the others.

## Fetching keys from Kotlin

```kotlin
@Service
class TokenValidator(webClientBuilder: WebClient.Builder) {
    
    private val webClient = webClientBuilder.build()
    
    suspend fun getJwkSet(): JWKSet {
        val json = webClient.get()
            .uri("http://localhost:8080/oauth2/jwks")
            .header("Accept", "application/jwk-set+json")
            .retrieve()
            .awaitBody<String>()
        
        return JWKSet.parse(json)
    }
}
```

## How it works

`JwksAggregatorService` refreshes all providers in parallel, at startup and then at every refresh interval. For each provider, `OidcDiscoveryService` reads the OIDC discovery document, follows its `jwks_uri` and parses the keys. `JwksCache` stores the results, and `JwksController` serves requests from that cache, so client requests never trigger a call to a provider.

## Docker

Build the jar with `./mvnw package`, then use:

```dockerfile
FROM openjdk:21-slim
COPY target/keyset-hub-0.0.1-SNAPSHOT.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
```

## Troubleshooting

If a provider's keys are missing or out of date:

1. Look up the provider's most recent errors in `/admin/fetch-attempts`.
2. Check that its `well-known-url` is reachable from the host running Keyset Hub.
3. Check `/admin/circuit-breakers`. An open breaker blocks calls for 30 seconds by default, then lets a few trial calls through.

A failed refresh is not attempted again until the next refresh interval, once its retries are used up.

If a token still fails validation, check that the `kid` in its header appears in `/oauth2/jwks`.

## Tests

```bash
./mvnw test
```

The tests use Kotest, with WireMock standing in for the OIDC providers.

## Roadmap

- [Distributed caching](https://github.com/larsw/keysethub/issues/1)
- [Prometheus metrics export](https://github.com/larsw/keysethub/issues/2)
- [Key rotation detection](https://github.com/larsw/keysethub/issues/3)
- [Persistent fetch history](https://github.com/larsw/keysethub/issues/4)

## Contributing

Before opening a pull request, run the tests, add tests for new features and update this README if behaviour changes. Code follows the Kotlin style guide.

## License

[MIT](LICENSE)
