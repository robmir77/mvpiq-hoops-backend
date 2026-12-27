package com.mvpiq.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "ai_training_scheduled_sessions")
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
public class AiTrainingScheduledSession {
    @Id
    @GeneratedValue
    @EqualsAndHashCode.Include
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "training_program_id", nullable = false)
    private TrainingProgram trainingProgram;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "athlete_user_id", nullable = false)
    private User athlete;

    @Column(name = "week_number", nullable = false)
    private Integer weekNumber;

    @Column(name = "session_number", nullable = false)
    private Integer sessionNumber;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "exercises", columnDefinition = "jsonb", nullable = false)
    private JsonNode exercises;

    @Column(name = "planned_duration_minutes")
    private Integer plannedDurationMinutes;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "completed_exercise_ids", columnDefinition = "jsonb", nullable = false)
    @Builder.Default private JsonNode completedExerciseIds = JsonNodeFactory.instance.arrayNode();

    @Column(name = "scheduled_at", nullable = false)
    private OffsetDateTime scheduledAt;

    @Column(name = "original_scheduled_at", nullable = false)
    private OffsetDateTime originalScheduledAt;

    @Column(name = "time_zone_id", nullable = false, length = 80)
    private String timeZoneId;

    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default private String status = "PLANNED";

    @Column(name = "reschedule_count", nullable = false)
    @Builder.Default private Integer rescheduleCount = 0;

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

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (status == null) status = "PLANNED";
        if (rescheduleCount == null) rescheduleCount = 0;
    }

    @PreUpdate
    void onUpdate() { updatedAt = OffsetDateTime.now(); }
}
