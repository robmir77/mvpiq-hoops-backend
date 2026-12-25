package com.mvpiq.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@ToString
@Entity
@Table(name = "consent_records")
public class ConsentRecord {

    @Id
    @GeneratedValue
    @EqualsAndHashCode.Include
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "subject_user_id", nullable = false)
    @JsonIgnore
    @ToString.Exclude
    private User subject;

    @Column(name = "consent_type", nullable = false, length = 80)
    private String consentType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "trainer_user_id")
    @JsonIgnore
    @ToString.Exclude
    private User trainer;

    @Column(name = "policy_version", nullable = false, length = 80)
    private String policyVersion;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_by", nullable = false)
    @JsonIgnore
    @ToString.Exclude
    private User eventBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "guardian_relationship_id")
    @JsonIgnore
    @ToString.Exclude
    private GuardianRelationship guardianRelationship;

    @Column(name = "source", nullable = false, length = 40)
    private String source;

    @Column(name = "evidence_reference", columnDefinition = "TEXT")
    private String evidenceReference;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private OffsetDateTime occurredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (occurredAt == null) occurredAt = now;
        if (createdAt == null) createdAt = now;
    }
}
