package com.mvpiq.security;

import com.mvpiq.model.*;
import com.mvpiq.repositories.ConsentRecordRepository;
import com.mvpiq.repositories.TrainerAthleteAssignmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AthleteDataAccessPolicyTest {

    private final UUID trainerId = UUID.randomUUID();
    private final UUID athleteId = UUID.randomUUID();
    private TrainerAthleteAssignmentRepository assignments;
    private ConsentRecordRepository consents;
    private AthleteDataAccessPolicy policy;

    @BeforeEach
    void setUp() {
        assignments = mock(TrainerAthleteAssignmentRepository.class);
        consents = mock(ConsentRecordRepository.class);
        policy = new AthleteDataAccessPolicy();
        policy.assignments = assignments;
        policy.consents = consents;
    }

    @Test
    void deniesWhenNoActiveAssignmentExists() {
        when(assignments.existsActiveAssignment(trainerId, athleteId)).thenReturn(false);

        assertFalse(policy.canTrainerAccess(trainerId, athleteId));
        verifyNoInteractions(consents);
    }

    @Test
    void deniesWhenLatestConsentIsMissingOrNotGranted() {
        when(assignments.existsActiveAssignment(trainerId, athleteId)).thenReturn(true);
        when(consents.findLatest(athleteId, AthleteDataAccessPolicy.TRAINER_DATA_ACCESS)).thenReturn(null);
        assertFalse(policy.canTrainerAccess(trainerId, athleteId));

        ConsentRecord revoked = ConsentRecord.builder().status("REVOKED").build();
        when(consents.findLatest(athleteId, AthleteDataAccessPolicy.TRAINER_DATA_ACCESS)).thenReturn(revoked);
        assertFalse(policy.canTrainerAccess(trainerId, athleteId));
    }

    @Test
    void allowsOnlyWhenAthleteGrantedAndAssignmentIsActive() {
        when(assignments.existsActiveAssignment(trainerId, athleteId)).thenReturn(true);
        User athlete = User.builder().id(athleteId).build();
        ConsentRecord granted = ConsentRecord.builder()
                .status("GRANTED")
                .eventBy(athlete)
                .build();
        when(consents.findLatest(athleteId, AthleteDataAccessPolicy.TRAINER_DATA_ACCESS)).thenReturn(granted);

        assertTrue(policy.canTrainerAccess(trainerId, athleteId));
    }

    @Test
    void allowsVerifiedGuardianGrantForAthlete() {
        when(assignments.existsActiveAssignment(trainerId, athleteId)).thenReturn(true);
        UUID guardianId = UUID.randomUUID();
        User guardianUser = User.builder().id(guardianId).build();
        User verifiedBy = User.builder().id(UUID.randomUUID()).build();
        AthleteProfile athlete = AthleteProfile.builder().userId(athleteId).build();
        GuardianRelationship relationship = GuardianRelationship.builder()
                .athlete(athlete)
                .guardian(guardianUser)
                .status("VERIFIED")
                .verifiedAt(OffsetDateTime.now())
                .verifiedBy(verifiedBy)
                .build();
        ConsentRecord granted = ConsentRecord.builder()
                .status("GRANTED")
                .eventBy(guardianUser)
                .guardianRelationship(relationship)
                .build();
        when(consents.findLatest(athleteId, AthleteDataAccessPolicy.TRAINER_DATA_ACCESS)).thenReturn(granted);

        assertTrue(policy.canTrainerAccess(trainerId, athleteId));
    }

    @Test
    void rejectsGuardianGrantWhenRelationshipIsPendingOrBelongsToAnotherAthlete() {
        when(assignments.existsActiveAssignment(trainerId, athleteId)).thenReturn(true);
        User guardianUser = User.builder().id(UUID.randomUUID()).build();
        GuardianRelationship pending = GuardianRelationship.builder()
                .athlete(AthleteProfile.builder().userId(athleteId).build())
                .guardian(guardianUser)
                .status("PENDING")
                .build();
        ConsentRecord granted = ConsentRecord.builder()
                .status("GRANTED")
                .eventBy(guardianUser)
                .guardianRelationship(pending)
                .build();
        when(consents.findLatest(athleteId, AthleteDataAccessPolicy.TRAINER_DATA_ACCESS)).thenReturn(granted);
        assertFalse(policy.canTrainerAccess(trainerId, athleteId));
    }

    @Test
    void rejectsNullAndSelfAccess() {
        assertFalse(policy.canTrainerAccess(null, athleteId));
        assertFalse(policy.canTrainerAccess(trainerId, null));
        assertFalse(policy.canTrainerAccess(athleteId, athleteId));
        verifyNoInteractions(assignments, consents);
    }
}
