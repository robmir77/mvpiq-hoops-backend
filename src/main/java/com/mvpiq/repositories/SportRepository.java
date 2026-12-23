package com.mvpiq.repositories;

import com.mvpiq.model.Sport;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class SportRepository implements PanacheRepositoryBase<Sport, UUID> {

    public Optional<Sport> findByCode(String code) {
        return find("code", code).firstResultOptional();
    }
}
