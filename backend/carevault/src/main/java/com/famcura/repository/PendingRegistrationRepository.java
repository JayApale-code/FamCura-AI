package com.famcura.repository;

import com.famcura.entity.PendingRegistration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface PendingRegistrationRepository extends JpaRepository<PendingRegistration, Long> {

    Optional<PendingRegistration> findByEmail(String email);

    void deleteByEmail(String email);

    @Modifying
    @Query("DELETE FROM PendingRegistration p WHERE p.expiresAt < :cutoff")
    int deleteExpired(@Param("cutoff") Instant cutoff);
}
