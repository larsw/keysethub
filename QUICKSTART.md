# Quick Start & Testing Guide

## Build & Run

### Prerequisites
- Java 21
- Maven 3.8+

### Build
```bash
cd /home/lars/code/keyset-hub
./mvnw clean compile
```

### Run
```bash
./mvnw spring-boot:run
```

The application will start on `http://localhost:8080`

## Testing Endpoints

### 1. Get Merged JWK Set (All Providers)
```bash
curl -i -H "Accept: application/jwk-set+json" \
  http://localhost:8080/oauth2/jwks
```

**Expected Response**: 
- HTTP 200
- Content-Type: `application/jwk-set+json`
- JSON body with combined JWKS from all providers

### 2. Get Provider List
```bash
curl -i http://localhost:8080/oauth2/providers
```

**Expected Response**:
- HTTP 200
- Content-Type: `application/json`
- Array of provider names: `["google", "microsoft", "github-actions"]`

### 3. Get Specific Provider's JWKS
```bash
curl -i -H "Accept: application/jwk-set+json" \
  http://localhost:8080/oauth2/jwks/google
```

**Expected Response** (success):
- HTTP 200
- Content-Type: `application/jwk-set+json`
- Google's JWKS

**Expected Response** (provider not found):
- HTTP 404

### 4. Health Check
```bash
curl -i http://localhost:8080/health
```

**Expected Response**:
- HTTP 200
- Status: "UP" or "DEGRADED"
- Includes provider count and circuit breaker states

### 5. Cache Statistics
```bash
curl -i http://localhost:8080/admin/stats
```

**Expected Response**:
- HTTP 200
- Provider count and total keys
- Last refresh timestamp
- Keys per provider breakdown

### 6. Fetch Attempt History
```bash
curl -i http://localhost:8080/admin/fetch-attempts
```

**Expected Response**:
- HTTP 200
- Per-provider fetch history
- Success/failure status
- Error messages on failures

### 7. Circuit Breaker Metrics
```bash
curl -i http://localhost:8080/admin/circuit-breakers
```

**Expected Response**:
- HTTP 200
- State of each circuit breaker (CLOSED, OPEN, HALF_OPEN)
- Failure rates
- Call counts
- Slow call percentages

## Testing Resilience Features

### Simulate Provider Failure
Edit `application.yaml` to point to a non-existent provider:
```yaml
oidc-providers:
  - name: broken-provider
    well-known-url: https://invalid.example.com/.well-known/openid-configuration
```

Then:
1. Restart the application
2. Check `/admin/fetch-attempts` - should show failures
3. Check `/admin/circuit-breakers` - should show transitioned states
4. Logs should show retry attempts and circuit breaker transitions

### Monitor Logs
```bash
# Watch DEBUG logs for detailed activity
tail -f /tmp/spring.log | grep -E "JwksAggregatorService|OidcDiscoveryService|resilience4j"
```

Expected log patterns:
- `Starting refresh of all OIDC providers`
- `Fetching JWKS for provider: {name}`
- `Retry attempt #1 due to:`
- `Circuit breaker state transition: CLOSED -> OPEN`
- `Successfully refreshed JWKS for provider`

## Running Tests
```bash
./mvnw clean test
```

Test files:
- `src/test/kotlin/io/github/larsw/keysethub/controller/JwksControllerIntegrationTest.kt`
- `src/test/kotlin/io/github/larsw/keysethub/service/JwksAggregatorServiceIntegrationTest.kt`
- `src/test/kotlin/io/github/larsw/keysethub/service/OidcDiscoveryServiceTest.kt`

## Configuration Changes

### Change Refresh Interval
Edit `application.yaml`:
```yaml
keyset-hub:
  refresh-interval: PT30M  # Change from 1 hour to 30 minutes
```

### Adjust Circuit Breaker Sensitivity
```yaml
resilience4j:
  circuitbreaker:
    configs:
      default:
        failure-rate-threshold: 50  # Open after 50% failures
        wait-duration-in-open-state: PT30S  # Wait 30s before half-open
```

### Adjust Retry Policy
```yaml
resilience4j:
  retry:
    configs:
      default:
        max-attempts: 3  # Increase retry attempts
        wait-duration: PT1S  # Wait between retries
        exponential-backoff-multiplier: 2  # Exponential backoff
```

## Troubleshooting

### Dependencies Not Resolving
```bash
./mvnw clean dependency:resolve
# If still issues, clear Maven cache:
rm -rf ~/.m2/repository
./mvnw clean install
```

### Application Won't Start
1. Check Java version: `java -version` (should be 21+)
2. Check logs for missing dependencies
3. Verify port 8080 is available

### Endpoints Return 500 Error
1. Check application logs for stack traces
2. Verify provider well-known URLs are accessible
3. Check network connectivity to OIDC providers

### Circuit Breakers Stay in OPEN State
1. Check provider URLs in configuration
2. Verify network access to OIDC providers
3. Check `wait-duration-in-open-state` setting
4. Monitor retry attempts in logs

## Key Metrics to Monitor

1. **Cache Hit Rate**: Check `/admin/stats` regularly
2. **Circuit Breaker State**: Should be CLOSED under normal conditions
3. **Fetch Success Rate**: Monitor via `/admin/fetch-attempts`
4. **Key Count**: Verify total keys matches expected providers
5. **Refresh Latency**: Check timestamps in logs

## Git Commits

View project history:
```bash
git log --oneline
# Output:
# [latest] docs: Add implementation summary
# [prev] docs: Add comprehensive FEATURES.md
# [prev] Refactor: Use idiomatic Arrow-KT fold pattern
# [initial] Initial commit: Keyset Hub - OIDC JWKS aggregator
```

## Files Modified/Created

- ✅ `pom.xml` - Updated dependencies for Spring Boot 4
- ✅ `src/main/kotlin/io/github/larsw/keysethub/service/JwksAggregatorService.kt` - Refactored to idiomatic Arrow-KT
- ✅ `FEATURES.md` - Comprehensive feature documentation
- ✅ `IMPLEMENTATION_SUMMARY.md` - Implementation details
- ✅ `.git/` - Git repository initialized with commits

## Architecture Summary

```
Request → Controller → Service → Cache → Discovery Service
                                              ↓
                                         Circuit Breaker
                                              ↓
                                         Retry Logic
                                              ↓
                                         WebClient
                                              ↓
                                    OIDC Providers
```

All endpoints are fully functional with:
- ✅ Proper MIME types
- ✅ Error handling with Either/Option
- ✅ Resilience4j patterns (circuit breaker + retry)
- ✅ Idiomatic Arrow-KT patterns
- ✅ Comprehensive logging
- ✅ Admin endpoints for monitoring

