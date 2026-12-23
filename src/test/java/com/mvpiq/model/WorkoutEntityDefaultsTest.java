package com.mvpiq.model;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for workout entity defaults.
 *
 * These tests use plain JUnit and do not start Quarkus or connect to a database.
 */
class WorkoutEntityDefaultsTest {

    @Test
    void workoutSessionBuilderPreservesFieldDefaults() {
        WorkoutSession session = WorkoutSession.builder().build();

        assertEquals(0, session.getTotalShots());
        assertEquals(0, session.getMadeShots());
        assertEquals("ACTIVE", session.getSessionStatus());
        assertNotNull(session.getCreatedAt());
        assertNotNull(session.getUpdatedAt());
    }

    @Test
    void workoutFrameDataBuilderPreservesFieldDefaults() {
        WorkoutFrameData frame = WorkoutFrameData.builder().build();

        assertEquals(Boolean.FALSE, frame.getShotDetected());
        assertNotNull(frame.getCreatedAt());
    }

    @Test
    void shotEventBuilderPreservesCreationTimestampDefault() {
        ShotEvent shot = ShotEvent.builder().build();

        assertNotNull(shot.getCreatedAt());
    }

    @Test
    void workoutSessionPreUpdateRefreshesUpdatedAt() {
        WorkoutSession session = WorkoutSession.builder()
                .updatedAt(OffsetDateTime.now().minusDays(1))
                .build();
        OffsetDateTime previous = session.getUpdatedAt();

        session.preUpdate();

        assertTrue(session.getUpdatedAt().isAfter(previous));
    }
}
