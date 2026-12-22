package com.famcura.repository;

import com.famcura.entity.MedicalVaultAuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MedicalVaultAuditEventRepository extends JpaRepository<MedicalVaultAuditEvent, Long> {

    List<MedicalVaultAuditEvent> findTop25ByUserIdOrderByCreatedAtDesc(Long userId);
}
