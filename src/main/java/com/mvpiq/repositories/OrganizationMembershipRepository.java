package com.mvpiq.repositories;
import com.mvpiq.model.OrganizationMembership;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.UUID;
@ApplicationScoped
public class OrganizationMembershipRepository implements PanacheRepositoryBase<OrganizationMembership, UUID> {
 public List<OrganizationMembership> findActiveByUserId(UUID userId) { return list("user.id = ?1 and status = 'ACTIVE'", userId); }
}