package com.mvpiq.model;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.OffsetDateTime;
import java.util.UUID;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Entity @Table(name = "training_assignment_sessions")
public class TrainingAssignmentSession {
    @Id @GeneratedValue @EqualsAndHashCode.Include
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assignment_id", nullable = false)
    private TrainingProgramAssignment assignment;

    @Column(name = "week_number", nullable = false)
    private Integer weekNumber;

    @Column(name = "session_number", nullable = false)
    private Integer sessionNumber;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "scheduled_at", nullable = false)
    private OffsetDateTime scheduledAt;

    @Column(name = "planned_duration_minutes")
    private Integer plannedDurationMinutes;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "exercises", columnDefinition = "jsonb", nullable = false)
    private Object exercises;

    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default private String status = "PLANNED";

    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "actual_duration_minutes")
    private Integer actualDurationMinutes;

    @Column(name = "perceived_effort")
    private Short perceivedEffort;

    @Column(name = "athlete_notes", columnDefinition = "TEXT")
    private String athleteNotes;

    @Column(name = "trainer_notes", columnDefinition = "TEXT")
    private String trainerNotes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (status == null) status = "PLANNED";
    }
    @PreUpdate void onUpdate() { updatedAt = OffsetDateTime.now(); }
}