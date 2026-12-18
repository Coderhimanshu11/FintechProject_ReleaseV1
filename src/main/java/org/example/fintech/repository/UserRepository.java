package org.example.fintech.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import org.example.fintech.model.User;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);
}
