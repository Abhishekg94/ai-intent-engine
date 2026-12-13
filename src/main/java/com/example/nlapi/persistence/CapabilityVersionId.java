package com.example.nlapi.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class CapabilityVersionId implements Serializable {

    @Column(name = "capability_id", length = 120, nullable = false)
    private String capabilityId;

    @Column(name = "version", length = 20, nullable = false)
    private String version;

    public CapabilityVersionId() {}

    public CapabilityVersionId(String capabilityId, String version) {
        this.capabilityId = capabilityId;
        this.version = version;
    }

    public String getCapabilityId() { return capabilityId; }
    public String getVersion() { return version; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CapabilityVersionId that)) return false;
        return Objects.equals(capabilityId, that.capabilityId) && Objects.equals(version, that.version);
    }

    @Override
    public int hashCode() {
        return Objects.hash(capabilityId, version);
    }
}
