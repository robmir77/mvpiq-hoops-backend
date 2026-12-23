package com.mvpiq.security;

import com.mvpiq.model.ConsentRecord;
import com.mvpiq.model.GuardianRelationship;
import com.mvpiq.repositories.ConsentRecordRepository;
import com.mvpiq.repositories.TrainerAthleteAssignmentRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.UUID;

/**
 * Central policy for trainer access to private athlete data.
 *
 * A social follow or organization/team membership is never sufficient.
 * Access requires an active, time-valid trainer assignment and the latest
 * TRAINER_DATA_ACCESS consent event to be GRANTED by the athlete or by a
 * verified guardian relationship belonging to that athlete.
 */
@ApplicationScoped
public class AthleteDataAccessPolicy {

    public static final String TRAINER_DATA_ACCESS = "TRAINER_DATA_ACCESS";

    @Inject
    TrainerAthleteAssignmentRepository assignments;

    @Inject
    ConsentRecordRepository consents;

    public boolean canTrainerAccess(UUID trainerId, UUID athleteId) {
        if (trainerId == null || athleteId == null || trainerId.equals(athleteId)) {
            return false;
        }

        if (!assignments.existsActiveAssignment(trainerId, athleteId)) {
            return false;
        }

        ConsentRecord latest = consents.findLatest(athleteId, TRAINER_DATA_ACCESS);
        if (latest == null || !"GRANTED".equals(latest.getStatus()) || latest.getEventBy() == null) {
            return false;
        }

        UUID actorId = latest.getEventBy().getId();
        if (athleteId.equals(actorId)) {
            return true;
        }

        GuardianRelationship guardian = latest.getGuardianRelationship();
        return guardian != null
                && "VERIFIED".equals(guardian.getStatus())
                && guardian.getAthlete() != null
                && athleteId.equals(guardian.getAthlete().getUserId())
                && guardian.getGuardian() != null
                && actorId.equals(guardian.getGuardian().getId())
                && guardian.getVerifiedAt() != null
                && guardian.getVerifiedBy() != null;
    }
}
