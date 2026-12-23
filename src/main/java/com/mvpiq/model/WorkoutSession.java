package com.mvpiq.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
@Entity
@Table(name = "workout_sessions")
public class WorkoutSession {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id", nullable = false)
    private Player player;

    @Enumerated(EnumType.STRING)
    @Column(name = "session_type", nullable = false)
    @Builder.Default
    private SessionType sessionType = SessionType.CAMERA;

    @Enumerated(EnumType.STRING)
    @Column(name = "camera_mode")
    private CameraMode cameraMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "court_type")
    private CourtType courtType;

    @Column(name = "start_time", nullable = false)
    private OffsetDateTime startTime;

    @Column(name = "end_time")
    private OffsetDateTime endTime;

    @Column(name = "total_shots")
    @Builder.Default
    private Integer totalShots = 0;

    @Column(name = "made_shots")
    @Builder.Default
    private Integer madeShots = 0;

    @Column(name = "session_status", nullable = false)
    @Builder.Default
    private String sessionStatus = "ACTIVE"; // ACTIVE, COMPLETED, PAUSED

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "calibration_data")
    private String calibrationData;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "average_shot_distance")
    private Double averageShotDistance;

    @Column(name = "workout_score", precision = 5, scale = 2)
    private java.math.BigDecimal workoutScore;

    @OneToMany(mappedBy = "workoutSession", cascade = CascadeType.ALL, orphanRemoval = true)
    @JsonIgnoreProperties({"workoutSession"})
    private List<ShotEvent> shots;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    @Column(name = "fps")
    private Integer fps;

    @Column(name = "camera_resolution_width")
    private Integer cameraResolutionWidth;

    @Column(name = "camera_resolution_height")
    private Integer cameraResolutionHeight;

    @Column(name = "camera_position", length = 10)
    private String cameraPosition;

    @Column(name = "camera_device_id", length = 255)
    private String cameraDeviceId;

    @Column(name = "pose_resolution")
    private String poseResolution;

    @Column(name = "yolo_model_id")
    private String yoloModelId;

    @Column(name = "move_net_model_id")
    private String moveNetModelId;

    @Column(name = "yolo_delegate")
    private String yoloDelegate;

    @Column(name = "pose_delegate")
    private String poseDelegate;

    @PreUpdate
    public void preUpdate() {
        updatedAt = OffsetDateTime.now();
    }

    public enum SessionType { CAMERA, MANUAL }

    public enum CameraMode {
        LATERAL,
        FRONTAL,
        ANGLE_45
    }

    public enum CourtType {
        HALF_COURT,
        FULL_COURT
    }
}
