package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Saved doctor / clinic contact for fast reuse when creating appointments.
 * Does NOT imply live booking availability.
 */
@Entity
@Table(
        name = "saved_doctors",
        indexes = {
                @Index(name = "idx_saved_doctors_user", columnList = "user_id, doctor_name")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SavedDoctor extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "doctor_name", nullable = false, length = 150)
    private String doctorName;

    @Column(name = "specialty", length = 120)
    private String specialty;

    @Column(name = "facility_name", length = 180)
    private String facilityName;

    @Column(name = "address", length = 300)
    private String address;

    @Column(name = "phone", length = 40)
    private String phone;

    @Column(name = "email", length = 180)
    private String email;

    @Column(name = "notes", length = 500)
    private String notes;
}
