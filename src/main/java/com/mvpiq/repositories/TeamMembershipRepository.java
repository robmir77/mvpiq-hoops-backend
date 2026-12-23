package com.mvpiq.repositories;
import com.mvpiq.model.TeamMembership;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.UUID;
@ApplicationScoped
public class TeamMembershipRepository implements PanacheRepositoryBase<TeamMembership, UUID> {
 public List<TeamMembership> findActiveByUserId(UUID userId) { return list("user.id = ?1 and status = 'ACTIVE'", userId); }
}