package com.example.nlapi.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "demo_addresses")
public class DemoAddressEntity {

    @Id
    @Column(name = "address_id", length = 64, nullable = false)
    private String addressId;

    @Column(name = "tenant_id", length = 64, nullable = false)
    private String tenantId;

    @Column(name = "principal_id", length = 128, nullable = false)
    private String principalId;

    @Column(name = "label", length = 32, nullable = false)
    private String label;

    @Column(name = "city", length = 64, nullable = false)
    private String city;

    @Column(name = "postal_code", length = 16, nullable = false)
    private String postalCode;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    public String getAddressId() { return addressId; }
    public void setAddressId(String addressId) { this.addressId = addressId; }
    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }
    public String getPrincipalId() { return principalId; }
    public void setPrincipalId(String principalId) { this.principalId = principalId; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getPostalCode() { return postalCode; }
    public void setPostalCode(String postalCode) { this.postalCode = postalCode; }
    public boolean isDefault() { return isDefault; }
    public void setDefault(boolean aDefault) { isDefault = aDefault; }
}
