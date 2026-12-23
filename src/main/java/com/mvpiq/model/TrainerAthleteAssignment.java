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
@Table(name = "trainer_athlete_assignments")
public class TrainerAthleteAssignment {


    @Id @GeneratedValue @EqualsAndHashCode.Include
    @Column(name="id", updatable=false, nullable=false) private UUID id;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="trainer_user_id", nullable=false)
    @JsonIgnore @ToString.Exclude private User trainer;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="athlete_user_id", nullable=false)
    @JsonIgnore @ToString.Exclude private AthleteProfile athlete;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="athlete_sport_profile_id")
    @JsonIgnore @ToString.Exclude private AthleteSportProfile athleteSportProfile;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="organization_id")
    @JsonIgnore @ToString.Exclude private Organization organization;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="team_id")
    @JsonIgnore @ToString.Exclude private Team team;
    @Column(name="status", nullable=false, length=20) @Builder.Default private String status="ACTIVE";
    @Column(name="starts_at", nullable=false) @Builder.Default private OffsetDateTime startsAt=OffsetDateTime.now();
    @Column(name="ends_at") private OffsetDateTime endsAt;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="assigned_by")
    @JsonIgnore @ToString.Exclude private User assignedBy;
    @Column(name="notes", columnDefinition="TEXT") private String notes;
    @Column(name="created_at", updatable=false) private OffsetDateTime createdAt;
    @Column(name="updated_at") private OffsetDateTime updatedAt;
    @PrePersist protected void onCreate() {
        OffsetDateTime now=OffsetDateTime.now();
        if(startsAt==null) startsAt=now;
        if(createdAt==null) createdAt=now;
        updatedAt=now;
    }
    @PreUpdate protected void onUpdate() { updatedAt=OffsetDateTime.now(); }

}
