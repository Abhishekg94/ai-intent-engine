package com.example.nlapi.execution;

import com.example.nlapi.persistence.IdempotencyRecordEntity;
import com.example.nlapi.persistence.IdempotencyRecordId;
import com.example.nlapi.persistence.IdempotencyRecordRepository;
import com.example.nlapi.policy.NlApiException;
import com.example.nlapi.policy.NlErrorCode;
import com.example.nlapi.security.CryptoHashUtils;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * Two-layer Idempotency Service (TPRD-001 §8.2):
 *  Layer 1: Fast atomic in-flight lock (Caffeine/ConcurrentHashMap locally; Redis SET NX PX in prod)
 *  Layer 2: Durable idempotency_records table with payload SHA-256 conflict detection
 */
@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository repository;
    private final ConcurrentHashMap<String, String> inFlightLocks = new ConcurrentHashMap<>();
    private final Cache<String, String> lockExpiryTracker;

    public IdempotencyService(IdempotencyRecordRepository repository) {
        this.repository = repository;
        this.lockExpiryTracker = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(30))
                .removalListener((String key, String value, com.github.benmanes.caffeine.cache.RemovalCause cause) -> {
                    if (key != null && value != null) {
                        inFlightLocks.remove(key, value);
                    }
                })
                .build();
    }

    public CheckResult checkAndAcquire(String tenantId, String rawIdempotencyKey, String requestPayloadHash) {
        if (rawIdempotencyKey == null || rawIdempotencyKey.isBlank()) {
            return CheckResult.proceed(null);
        }
        String keyHash = CryptoHashUtils.sha256(rawIdempotencyKey);
        String lockKey = tenantId + ":" + keyHash;

        // Check durable record first
        Optional<IdempotencyRecordEntity> existing = repository.findById(new IdempotencyRecordId(tenantId, keyHash));
        if (existing.isPresent()) {
            IdempotencyRecordEntity rec = existing.get();
            if (!rec.getRequestPayloadHash().equals(requestPayloadHash)) {
                throw new NlApiException(
                        NlErrorCode.NL_008, null,
                        "Idempotency-Key was previously used with a different request payload.",
                        rec.getRequestId(), false, null, List.of()
                );
            }
            return CheckResult.replay(rec.getRequestId());
        }

        // Acquire atomic in-flight lock
        String prior = inFlightLocks.putIfAbsent(lockKey, requestPayloadHash);
        if (prior != null) {
            if (!prior.equals(requestPayloadHash)) {
                throw new NlApiException(
                        NlErrorCode.NL_008, null,
                        "Idempotency-Key is currently in progress with a different request payload.",
                        null, false, null, List.of()
                );
            }
            throw new NlApiException(
                    NlErrorCode.NL_008, null,
                    "A request with this Idempotency-Key is currently in progress. Retry shortly.",
                    null, true, 2, List.of()
            );
        }
        lockExpiryTracker.put(lockKey, requestPayloadHash);

        // Double-check DB after lock acquisition to close race window
        Optional<IdempotencyRecordEntity> afterLock = repository.findById(new IdempotencyRecordId(tenantId, keyHash));
        if (afterLock.isPresent()) {
            releaseLock(tenantId, rawIdempotencyKey);
            IdempotencyRecordEntity rec = afterLock.get();
            if (!rec.getRequestPayloadHash().equals(requestPayloadHash)) {
                throw new NlApiException(
                        NlErrorCode.NL_008, null,
                        "Idempotency-Key was previously used with a different request payload.",
                        rec.getRequestId(), false, null, List.of()
                );
            }
            return CheckResult.replay(rec.getRequestId());
        }

        return CheckResult.proceed(keyHash);
    }

    public void persistDurableRecord(String tenantId, String keyHash, String requestPayloadHash, String requestId) {
        if (keyHash == null) return;
        IdempotencyRecordEntity entity = new IdempotencyRecordEntity();
        entity.setId(new IdempotencyRecordId(tenantId, keyHash));
        entity.setRequestPayloadHash(requestPayloadHash);
        entity.setRequestId(requestId);
        OffsetDateTime now = OffsetDateTime.now();
        entity.setCreatedAt(now);
        entity.setExpiresAt(now.plusHours(24));
        repository.save(entity);
    }

    public void releaseLock(String tenantId, String rawIdempotencyKey) {
        if (rawIdempotencyKey == null || rawIdempotencyKey.isBlank()) return;
        String lockKey = tenantId + ":" + CryptoHashUtils.sha256(rawIdempotencyKey);
        inFlightLocks.remove(lockKey);
        lockExpiryTracker.invalidate(lockKey);
    }

    public record CheckResult(boolean isReplay, String existingRequestId, String keyHash) {
        public static CheckResult replay(String requestId) {
            return new CheckResult(true, requestId, null);
        }

        public static CheckResult proceed(String keyHash) {
            return new CheckResult(false, null, keyHash);
        }
    }
}
