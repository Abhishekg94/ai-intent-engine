package com.example.nlapi.privacy;

public class SecretDetectedException extends RuntimeException {
    private final String secretType;

    public SecretDetectedException(String secretType, String message) {
        super(message);
        this.secretType = secretType;
    }

    public String getSecretType() {
        return secretType;
    }
}
