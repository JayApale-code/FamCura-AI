package com.famcura.repository;

import com.famcura.entity.EmailVerificationOtp;
import com.famcura.entity.OtpPurpose;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface EmailVerificationOtpRepository extends JpaRepository<EmailVerificationOtp, Long> {

    Optional<EmailVerificationOtp> findTopByEmailAndPurposeAndUsedFalseOrderByCreatedAtDesc(
            String email, OtpPurpose purpose
    );

    Optional<EmailVerificationOtp> findTopByEmailAndPurposeOrderByCreatedAtDesc(
            String email, OtpPurpose purpose
    );

    long countByEmailAndPurposeAndCreatedAtAfter(String email, OtpPurpose purpose, Instant since);

    long countByRequestIpAndCreatedAtAfter(String requestIp, Instant since);

    @Modifying
    @Query("UPDATE EmailVerificationOtp o SET o.used = true "
            + "WHERE o.email = :email AND o.purpose = :purpose AND o.used = false")
    int invalidateActiveOtps(@Param("email") String email, @Param("purpose") OtpPurpose purpose);

    @Modifying
    @Query("DELETE FROM EmailVerificationOtp o WHERE o.expiresAt < :cutoff OR (o.used = true AND o.createdAt < :cutoff)")
    int deleteExpiredOrOldUsed(@Param("cutoff") Instant cutoff);
}
