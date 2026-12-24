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
@Table(name = "teams")
public class Team {


    @Id @GeneratedValue @EqualsAndHashCode.Include
    @Column(name="id", updatable=false, nullable=false)
    private UUID id;
    @ManyToOne(fetch=FetchType.LAZY)
    @JoinColumn(name="organization_id")
    @JsonIgnore @ToString.Exclude private Organization organization;
    @ManyToOne(fetch=FetchType.LAZY, optional=false)
    @JoinColumn(name="sport_id", nullable=false)
    @ToString.Exclude private Sport sport;
    @Column(name="name", nullable=false, length=120) private String name;
    @Column(name="primary_color", nullable=false, length=7) @Builder.Default private String primaryColor="#FF8C00";
    @Column(name="secondary_color", nullable=false, length=7) @Builder.Default private String secondaryColor="#0B0F1A";
    @Column(name="logo_url", length=2048) private String logoUrl;
    @Column(name="age_group", length=40) private String ageGroup;
    @Column(name="gender_category", length=30) private String genderCategory;
    @Column(name="publicly_discoverable", nullable=false) @Builder.Default private boolean publiclyDiscoverable=false;
    @Column(name="status", nullable=false, length=20)
    @Builder.Default private String status="ACTIVE";
    @Column(name="created_at", updatable=false) private OffsetDateTime createdAt;
    @Column(name="updated_at") private OffsetDateTime updatedAt;
    @PrePersist protected void onCreate() {
        OffsetDateTime now=OffsetDateTime.now();
        if(createdAt==null) createdAt=now;
        updatedAt=now;
    }
    @PreUpdate protected void onUpdate() { updatedAt=OffsetDateTime.now(); }

}
