package org.example.fintech.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import org.example.fintech.model.Document;

public interface DocumentRepository extends JpaRepository<Document, Long> {

    long countByUserId(Long userId);

    List<Document> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<Document> findByIdAndUserId(Long id, Long userId);
}
