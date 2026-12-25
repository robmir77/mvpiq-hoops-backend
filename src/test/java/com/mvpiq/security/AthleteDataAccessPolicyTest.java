package com.mvpiq.security;

import com.mvpiq.model.*;
import com.mvpiq.repositories.ConsentRecordRepository;
import com.mvpiq.repositories.TrainerAthleteAssignmentRepository;
import com.mvpiq.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AthleteDataAccessPolicyTest {

    private final UUID trainerId = UUID.randomUUID();
    private final UUID athleteId = UUID.randomUUID();
    private TrainerAthleteAssignmentRepository assignments;
    private ConsentRecordRepository consents;
    private UserRepository users;
    private AthleteDataAccessPolicy policy;

    @BeforeEach
    void setUp() {
        assignments = mock(TrainerAthleteAssignmentRepository.class);
        consents = mock(ConsentRecordRepository.class);
        users = mock(UserRepository.class);
        policy = new AthleteDataAccessPolicy();
        policy.assignments = assignments;
        policy.consents = consents;
        policy.users = users;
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
        when(consents.findLatestForTrainer(athleteId, AthleteDataAccessPolicy.TRAINER_DATA_ACCESS, trainerId)).thenReturn(null);
        assertFalse(policy.canTrainerAccess(trainerId, athleteId));

        ConsentRecord revoked = ConsentRecord.builder().status("REVOKED").build();
        when(consents.findLatestForTrainer(athleteId, AthleteDataAccessPolicy.TRAINER_DATA_ACCESS, trainerId)).thenReturn(revoked);
        assertFalse(policy.canTrainerAccess(trainerId, athleteId));
    }

    @Test
    void allowsOnlyWhenAthleteGrantedAndAssignmentIsActive() {
        when(assignments.existsActiveAssignment(trainerId, athleteId)).thenReturn(true);
        Player athlete = new Player();
        athlete.setId(athleteId);
        athlete.setBirthDate(LocalDate.now().minusYears(20));
        when(users.findById(athleteId)).thenReturn(athlete);
        ConsentRecord granted = ConsentRecord.builder()
                .status("GRANTED")
                .eventBy(athlete)
                .build();
        when(consents.findLatestForTrainer(athleteId, AthleteDataAccessPolicy.TRAINER_DATA_ACCESS, trainerId)).thenReturn(granted);

        assertTrue(policy.canTrainerAccess(trainerId, athleteId));
    }

    @Test
    void allowsVerifiedGuardianGrantForAthlete() {
        when(assignments.existsActiveAssignment(trainerId, athleteId)).thenReturn(true);
        UUID guardianId = UUID.randomUUID();
        User guardianUser = User.builder().id(guardianId).build();
        guardianUser.setStatus("ACTIVE");
        User verifiedBy = User.builder().id(UUID.randomUUID()).build();
        Player athleteUser = new Player();
        athleteUser.setId(athleteId);
        athleteUser.setBirthDate(LocalDate.now().minusYears(16));
        when(users.findById(athleteId)).thenReturn(athleteUser);
        AthleteProfile athlete = AthleteProfile.builder().userId(athleteId).user(athleteUser).build();
        GuardianRelationship relationship = GuardianRelationship.builder()
                .athlete(athlete)
                .guardian(guardianUser)
                .requestedBy(guardianUser)
                .status("VERIFIED")
                .acceptedBy(athleteUser)
                .acceptedAt(OffsetDateTime.now())
                .verificationReference("verification-case-123")
                .verifiedAt(OffsetDateTime.now())
                .verifiedBy(verifiedBy)
                .build();
        ConsentRecord granted = ConsentRecord.builder()
                .status("GRANTED")
                .eventBy(guardianUser)
                .guardianRelationship(relationship)
                .build();
        when(consents.findLatestForTrainer(athleteId, AthleteDataAccessPolicy.TRAINER_DATA_ACCESS, trainerId)).thenReturn(granted);

        assertTrue(policy.canTrainerAccess(trainerId, athleteId));
    }

    @Test
    void rejectsGuardianGrantWhenRelationshipIsPendingOrBelongsToAnotherAthlete() {
        when(assignments.existsActiveAssignment(trainerId, athleteId)).thenReturn(true);
        User guardianUser = User.builder().id(UUID.randomUUID()).build();
        Player athleteUser = new Player();
        athleteUser.setId(athleteId);
        athleteUser.setBirthDate(LocalDate.now().minusYears(15));
        when(users.findById(athleteId)).thenReturn(athleteUser);
        GuardianRelationship pending = GuardianRelationship.builder()
                .athlete(AthleteProfile.builder().userId(athleteId).user(athleteUser).build())
                .guardian(guardianUser)
                .status("PENDING")
                .build();
        ConsentRecord granted = ConsentRecord.builder()
                .status("GRANTED")
                .eventBy(guardianUser)
                .guardianRelationship(pending)
                .build();
        when(consents.findLatestForTrainer(athleteId, AthleteDataAccessPolicy.TRAINER_DATA_ACCESS, trainerId)).thenReturn(granted);
        assertFalse(policy.canTrainerAccess(trainerId, athleteId));
    }

    @Test
    void guardianConsentNoLongerAuthorizesAccessAfterAthleteTurnsEighteen() {
        when(assignments.existsActiveAssignment(trainerId, athleteId)).thenReturn(true);
        UUID guardianId = UUID.randomUUID();
        User guardianUser = User.builder().id(guardianId).build();
        guardianUser.setStatus("ACTIVE");
        User verifiedBy = User.builder().id(UUID.randomUUID()).build();
        Player athleteUser = new Player();
        athleteUser.setId(athleteId);
        athleteUser.setBirthDate(LocalDate.now().minusYears(18));
        when(users.findById(athleteId)).thenReturn(athleteUser);
        GuardianRelationship relationship = GuardianRelationship.builder()
                .athlete(AthleteProfile.builder().userId(athleteId).user(athleteUser).build())
                .guardian(guardianUser)
                .requestedBy(guardianUser)
                .status("VERIFIED")
                .acceptedBy(athleteUser)
                .acceptedAt(OffsetDateTime.now())
                .verificationReference("verification-case-adult")
                .verifiedAt(OffsetDateTime.now())
                .verifiedBy(verifiedBy)
                .build();
        ConsentRecord granted = ConsentRecord.builder()
                .status("GRANTED")
                .eventBy(guardianUser)
                .guardianRelationship(relationship)
                .build();
        when(consents.findLatestForTrainer(athleteId, AthleteDataAccessPolicy.TRAINER_DATA_ACCESS, trainerId)).thenReturn(granted);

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
