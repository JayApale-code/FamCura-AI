package com.famcura.service.vault;

import com.famcura.entity.MedicalVaultAuditEvent;
import com.famcura.entity.VaultAuditAction;
import com.famcura.repository.MedicalVaultAuditEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Records safe security audit events for Medical Vault actions without ever
 * logging document contents, notes, diagnoses, or sensitive filenames.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MedicalVaultAuditService {

    private final MedicalVaultAuditEventRepository auditEventRepository;

    public void record(Long userId, Long documentId, VaultAuditAction action, String outcome, String details) {
        String safeDetails = details == null ? null : (details.length() > 290 ? details.substring(0, 290) : details);
        try {
            auditEventRepository.save(MedicalVaultAuditEvent.builder()
                    .userId(userId)
                    .documentId(documentId)
                    .action(action)
                    .outcome(outcome)
                    .details(safeDetails)
                    .build());
        } catch (Exception ex) {
            log.warn("Failed to persist audit event action={} userId={} docId={}", action, userId, documentId);
        }
        log.info("VAULT_AUDIT userId={} docId={} action={} outcome={}", userId, documentId, action, outcome);
    }
}
