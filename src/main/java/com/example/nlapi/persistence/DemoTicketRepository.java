package com.example.nlapi.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DemoTicketRepository extends JpaRepository<DemoTicketEntity, String> {
    Optional<DemoTicketEntity> findByDownstreamIdempotencyKey(String downstreamIdempotencyKey);
}
