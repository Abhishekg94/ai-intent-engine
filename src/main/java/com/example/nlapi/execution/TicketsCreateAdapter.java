package com.example.nlapi.execution;

import com.example.nlapi.persistence.DemoTicketEntity;
import com.example.nlapi.persistence.DemoTicketRepository;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class TicketsCreateAdapter implements CapabilityAdapter {

    private final DemoTicketRepository ticketRepository;

    public TicketsCreateAdapter(DemoTicketRepository ticketRepository) {
        this.ticketRepository = ticketRepository;
    }

    @Override
    public String adapterKey() {
        return "ticketsCreateAdapter";
    }

    @Override
    @Transactional(noRollbackFor = DownstreamTimeoutException.class)
    public AdapterExecutionResult execute(ExecutionContext ctx, Map<String, Object> arguments) {
        Optional<DemoTicketEntity> existing = ticketRepository.findByDownstreamIdempotencyKey(ctx.downstreamIdempotencyKey());
        if (existing.isPresent()) {
            return new AdapterExecutionResult(existing.get().getTicketId(), toPayload(existing.get()));
        }

        DemoTicketEntity ticket = new DemoTicketEntity();
        ticket.setTicketId("TKT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        ticket.setTenantId(ctx.tenantId());
        ticket.setPrincipalId(ctx.principalId());
        ticket.setSubject(String.valueOf(arguments.get("subject")));
        ticket.setCategory(String.valueOf(arguments.get("category")));
        ticket.setPriority(String.valueOf(arguments.get("priority")));
        ticket.setDescription(String.valueOf(arguments.get("description")));
        if (arguments.get("contactEmail") != null) {
            ticket.setContactEmail(String.valueOf(arguments.get("contactEmail")));
        }
        ticket.setTicketStatus("OPEN");
        ticket.setDownstreamIdempotencyKey(ctx.downstreamIdempotencyKey());
        ticket.setCreatedAt(OffsetDateTime.now());
        ticketRepository.save(ticket);

        // Optional chaos hook for testing RECONCILING state (after downstream committed!)
        if (ticket.getDescription().contains("[SIMULATE_DOWNSTREAM_TIMEOUT]")) {
            throw new DownstreamTimeoutException("Simulated downstream timeout after ticket persistence");
        }

        return new AdapterExecutionResult(ticket.getTicketId(), toPayload(ticket));
    }

    @Override
    public ReconciliationResult reconcile(ExecutionContext ctx) {
        return ticketRepository.findByDownstreamIdempotencyKey(ctx.downstreamIdempotencyKey())
                .map(t -> ReconciliationResult.succeeded(t.getTicketId(), toPayload(t)))
                .orElseGet(ReconciliationResult::notApplied);
    }

    private static Map<String, Object> toPayload(DemoTicketEntity t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ticketId", t.getTicketId());
        m.put("ticketStatus", t.getTicketStatus());
        m.put("subject", t.getSubject());
        m.put("category", t.getCategory());
        m.put("priority", t.getPriority());
        if (t.getContactEmail() != null) {
            m.put("contactEmail", t.getContactEmail());
        }
        return m;
    }
}
