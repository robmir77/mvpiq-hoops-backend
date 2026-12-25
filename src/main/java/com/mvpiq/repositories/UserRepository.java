package com.mvpiq.repositories;

import com.mvpiq.model.User;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class UserRepository implements PanacheRepositoryBase<User, UUID> {

    public Optional<User> findByEmail(String email) {
        return find("lower(email) = ?1", email == null ? null : email.trim().toLowerCase(java.util.Locale.ROOT)).firstResultOptional();
    }

    public Optional<User> findByUsername(String username) {
        return find("lower(username) = ?1", username == null ? null : username.trim().toLowerCase(java.util.Locale.ROOT)).firstResultOptional();
    }

    public List<User> findByRole(String role) {
        return find("role", role).list();
    }
}
