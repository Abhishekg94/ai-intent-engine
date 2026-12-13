package com.example.nlapi.policy;

import java.util.Map;

public record PreconditionSnapshot(
        String hash,
        Map<String, Object> metadata
) {}
