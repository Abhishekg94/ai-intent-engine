package com.example.nlapi.security;

import com.example.nlapi.config.NlApiProperties;
import com.example.nlapi.policy.NlApiException;
import com.example.nlapi.policy.NlErrorCode;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Service;

@Service
public class RateAndTokenBudgetLimiter {

    private final NlApiProperties properties;
    private final Cache<String, AtomicInteger> callerMinuteCounts;
    private final Cache<String, AtomicLong> tenantDailyTokens;

    public RateAndTokenBudgetLimiter(NlApiProperties properties) {
        this.properties = properties;
        this.callerMinuteCounts = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMinutes(1))
                .maximumSize(100_000)
                .build();
        this.tenantDailyTokens = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofHours(48))
                .maximumSize(10_000)
                .build();
    }

    public void checkRequestAllowed(CallerContext caller) {
        String rpmKey = caller.tenantId() + ":" + caller.principalId();
        AtomicInteger count = callerMinuteCounts.get(rpmKey, k -> new AtomicInteger(0));
        if (count.incrementAndGet() > properties.quotas().defaultCallerRpm()) {
            throw new NlApiException(
                    NlErrorCode.NL_014, null,
                    "Caller request rate limit exceeded. Please retry later.",
                    null, true, 60, List.of()
            );
        }

        String tokenKey = caller.tenantId() + ":" + LocalDate.now();
        AtomicLong used = tenantDailyTokens.getIfPresent(tokenKey);
        if (used != null && used.get() >= properties.quotas().defaultTenantDailyTokens()) {
            throw new NlApiException(
                    NlErrorCode.NL_014, null,
                    "Tenant daily LLM token budget exceeded.",
                    null, true, 3600, List.of()
            );
        }
    }

    public void recordTokenUsage(String tenantId, int totalTokens) {
        if (totalTokens <= 0) return;
        String tokenKey = tenantId + ":" + LocalDate.now();
        AtomicLong used = tenantDailyTokens.get(tokenKey, k -> new AtomicLong(0));
        used.addAndGet(totalTokens);
    }

    public void resetForTests() {
        callerMinuteCounts.invalidateAll();
        tenantDailyTokens.invalidateAll();
    }
}
