package com.mvpiq.repositories;
import com.mvpiq.model.Organization;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Optional;
import java.util.UUID;
@ApplicationScoped
public class OrganizationRepository implements PanacheRepositoryBase<Organization, UUID> {
 public Optional<Organization> findBySlug(String slug) { return find("slug", slug).firstResultOptional(); }
}