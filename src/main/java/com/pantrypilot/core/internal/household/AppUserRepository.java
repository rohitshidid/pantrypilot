package com.pantrypilot.core.internal.household;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    boolean existsByEmail(String email);

    java.util.Optional<AppUser> findByEmail(String email);
}
