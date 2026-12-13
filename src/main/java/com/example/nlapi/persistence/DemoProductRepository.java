package com.example.nlapi.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DemoProductRepository extends JpaRepository<DemoProductEntity, String> {
}
