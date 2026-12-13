package com.example.nlapi.security;

import com.example.nlapi.persistence.ConfirmationRecordEntity;
import com.example.nlapi.persistence.ConfirmationRecordRepository;
import com.example.nlapi.policy.PreconditionSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ConfirmationTokenService {

    private final ConfirmationRecordRepository repository;
    private final ObjectMapper objectMapper;

    public ConfirmationTokenService(ConfirmationRecordRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public IssuedConfirmation issue(String requestId,
                                    CallerContext caller,
                                    String capabilityId,
                                    String capabilityVersion,
                                    Map<String, Object> normalizedArguments,
                                    PreconditionSnapshot preconditionSnapshot,
                                    int ttlSeconds) {
        String rawToken = CryptoHashUtils.generateOpaqueToken("cfm_v1_");
        String tokenHash = CryptoHashUtils.sha256(rawToken);
        String planHash = computePlanHash(caller, requestId, capabilityId, capabilityVersion, normalizedArguments);
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime expiresAt = now.plusSeconds(ttlSeconds);

        ConfirmationRecordEntity entity = new ConfirmationRecordEntity();
        entity.setConfirmationId(UUID.randomUUID().toString());
        entity.setRequestId(requestId);
        entity.setTenantId(caller.tenantId());
        entity.setPrincipalId(caller.principalId());
        entity.setTokenHash(tokenHash);
        entity.setPlanHash(planHash);
        if (preconditionSnapshot != null) {
            entity.setPreconditionHash(preconditionSnapshot.hash());
            entity.setPreconditionMeta(serialize(preconditionSnapshot.metadata()));
        }
        entity.setExpiresAt(expiresAt);
        entity.setCreatedAt(now);
        repository.save(entity);

        return new IssuedConfirmation(rawToken, expiresAt, planHash);
    }

    public ConsumeOutcome consumeAtomically(String requestId, CallerContext caller, String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return ConsumeOutcome.invalid();
        }
        String tokenHash = CryptoHashUtils.sha256(rawToken);
        OffsetDateTime now = OffsetDateTime.now();
        int updated = repository.consumeAtomically(requestId, tokenHash, caller.tenantId(), caller.principalId(), now);
        Optional<ConfirmationRecordEntity> recordOpt = repository
                .findByRequestIdAndTokenHashAndTenantIdAndPrincipalId(requestId, tokenHash, caller.tenantId(), caller.principalId());

        if (updated == 1 && recordOpt.isPresent()) {
            return ConsumeOutcome.consumed(recordOpt.get());
        }
        if (recordOpt.isEmpty()) {
            return ConsumeOutcome.invalid();
        }
        ConfirmationRecordEntity rec = recordOpt.get();
        if (rec.getConsumedAt() != null) {
            return ConsumeOutcome.alreadyConsumed(rec);
        }
        if (!rec.getExpiresAt().isAfter(now)) {
            return ConsumeOutcome.expired();
        }
        return ConsumeOutcome.invalid();
    }

    public String computePlanHash(CallerContext caller,
                                  String requestId,
                                  String capabilityId,
                                  String capabilityVersion,
                                  Map<String, Object> normalizedArguments) {
        Map<String, Object> canonical = Map.of(
                "tenantId", caller.tenantId(),
                "principalId", caller.principalId(),
                "requestId", requestId,
                "capabilityId", capabilityId,
                "capabilityVersion", capabilityVersion,
                "arguments", normalizedArguments != null ? normalizedArguments : Map.of()
        );
        return CryptoHashUtils.sha256(CryptoHashUtils.canonicalJson(canonical));
    }

    private String serialize(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    public record IssuedConfirmation(String rawToken, OffsetDateTime expiresAt, String planHash) {}

    public record ConsumeOutcome(Status status, ConfirmationRecordEntity record) {
        public enum Status { CONSUMED, ALREADY_CONSUMED, EXPIRED, INVALID }

        public static ConsumeOutcome consumed(ConfirmationRecordEntity rec) { return new ConsumeOutcome(Status.CONSUMED, rec); }
        public static ConsumeOutcome alreadyConsumed(ConfirmationRecordEntity rec) { return new ConsumeOutcome(Status.ALREADY_CONSUMED, rec); }
        public static ConsumeOutcome expired() { return new ConsumeOutcome(Status.EXPIRED, null); }
        public static ConsumeOutcome invalid() { return new ConsumeOutcome(Status.INVALID, null); }
    }
}
