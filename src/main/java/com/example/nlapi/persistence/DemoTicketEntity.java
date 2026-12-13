package com.example.nlapi.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "demo_tickets")
public class DemoTicketEntity {

    @Id
    @Column(name = "ticket_id", length = 36, nullable = false)
    private String ticketId;

    @Column(name = "tenant_id", length = 64, nullable = false)
    private String tenantId;

    @Column(name = "principal_id", length = 128, nullable = false)
    private String principalId;

    @Column(name = "subject", length = 200, nullable = false)
    private String subject;

    @Column(name = "category", length = 32, nullable = false)
    private String category;

    @Column(name = "priority", length = 16, nullable = false)
    private String priority;

    @Column(name = "description", columnDefinition = "TEXT", nullable = false)
    private String description;

    @Column(name = "contact_email", length = 255)
    private String contactEmail;

    @Column(name = "ticket_status", length = 32, nullable = false)
    private String ticketStatus;

    @Column(name = "downstream_idempotency_key", length = 64, unique = true)
    private String downstreamIdempotencyKey;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    public String getTicketId() { return ticketId; }
    public void setTicketId(String ticketId) { this.ticketId = ticketId; }
    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }
    public String getPrincipalId() { return principalId; }
    public void setPrincipalId(String principalId) { this.principalId = principalId; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getContactEmail() { return contactEmail; }
    public void setContactEmail(String contactEmail) { this.contactEmail = contactEmail; }
    public String getTicketStatus() { return ticketStatus; }
    public void setTicketStatus(String ticketStatus) { this.ticketStatus = ticketStatus; }
    public String getDownstreamIdempotencyKey() { return downstreamIdempotencyKey; }
    public void setDownstreamIdempotencyKey(String downstreamIdempotencyKey) { this.downstreamIdempotencyKey = downstreamIdempotencyKey; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
