package org.example.fintech.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import org.example.fintech.model.Card;

public interface CardRepository extends JpaRepository<Card, Long> {

    List<Card> findByUserIdOrderByCreatedAtDesc(Long userId);
}
