package com.mvpiq.security;

import com.mvpiq.model.ConsentRecord;
import com.mvpiq.model.Player;
import com.mvpiq.model.User;
import com.mvpiq.model.GuardianRelationship;
import com.mvpiq.repositories.ConsentRecordRepository;
import com.mvpiq.repositories.TrainerAthleteAssignmentRepository;
import com.mvpiq.repositories.UserRepository;
import java.time.LocalDate;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.UUID;

/**
 * Central policy for trainer access to private athlete data.
 * Access requires an active, time-valid trainer assignment and the latest
 * TRAINER_DATA_ACCESS consent event scoped to that exact trainer.
 */
@ApplicationScoped
public class AthleteDataAccessPolicy {

    public static final String TRAINER_DATA_ACCESS = "TRAINER_DATA_ACCESS";

    @Inject
    TrainerAthleteAssignmentRepository assignments;

    @Inject
    ConsentRecordRepository consents;

    @Inject
    UserRepository users;

    public boolean canTrainerAccess(UUID trainerId, UUID athleteId) {
        if (trainerId == null || athleteId == null || trainerId.equals(athleteId)) {
            return false;
        }

        if (!assignments.existsActiveAssignment(trainerId, athleteId)) {
            return false;
        }

        ConsentRecord latest = consents.findLatestForTrainer(athleteId, TRAINER_DATA_ACCESS, trainerId);
        if (latest == null || !"GRANTED".equals(latest.getStatus()) || latest.getEventBy() == null) {
            return false;
        }

        User athlete = users.findById(athleteId);
        if (!(athlete instanceof Player player) || player.getBirthDate() == null) {
            return false;
        }
        boolean minor = player.getBirthDate().isAfter(LocalDate.now().minusYears(18));
        UUID actorId = latest.getEventBy().getId();

        if (!minor) {
            // Guardian authority expires when the athlete reaches 18.
            // The athlete must explicitly grant a new consent as an adult.
            return athleteId.equals(actorId) && latest.getGuardianRelationship() == null;
        }

        GuardianRelationship guardian = latest.getGuardianRelationship();
        return !athleteId.equals(actorId)
                && guardian != null
                && "VERIFIED".equals(guardian.getStatus())
                && guardian.getAthlete() != null
                && athleteId.equals(guardian.getAthlete().getUserId())
                && guardian.getGuardian() != null
                && actorId.equals(guardian.getGuardian().getId())
                && guardian.getVerifiedAt() != null
                && guardian.getVerifiedBy() != null
                && guardian.getAcceptedAt() != null
                && guardian.getAcceptedBy() != null;
    }
}
