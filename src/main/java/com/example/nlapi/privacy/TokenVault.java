package com.example.nlapi.privacy;

import java.util.Map;

public interface TokenVault {
    void put(String requestId, String placeholder, String sensitiveValue);
    Map<String, String> getAll(String requestId);
    void purge(String requestId);
}
