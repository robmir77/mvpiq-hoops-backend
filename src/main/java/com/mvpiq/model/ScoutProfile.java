package com.mvpiq.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "scout_profiles")
public class ScoutProfile {
    @Id
    @GeneratedValue
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @JsonIgnore
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "headline", length = 120)
    private String headline;

    @Column(name = "bio", columnDefinition = "TEXT")
    private String bio;

    @Column(name = "experience_years")
    private Integer experienceYears;

    @Column(name = "organization_name", length = 160)
    private String organizationName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "specializations", columnDefinition = "jsonb", nullable = false)
    private List<String> specializations = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "competition_levels", columnDefinition = "jsonb", nullable = false)
    private List<String> competitionLevels = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "geographic_areas", columnDefinition = "jsonb", nullable = false)
    private List<String> geographicAreas = new ArrayList<>();

    @Column(name = "visibility", length = 16, nullable = false)
    private String visibility = "PRIVATE";

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
        if (specializations == null) specializations = new ArrayList<>();
        if (competitionLevels == null) competitionLevels = new ArrayList<>();
        if (geographicAreas == null) geographicAreas = new ArrayList<>();
        if (visibility == null) visibility = "PRIVATE";
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
