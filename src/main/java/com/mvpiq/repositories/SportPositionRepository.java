package com.mvpiq.repositories;

import com.mvpiq.model.SportPosition;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class SportPositionRepository implements PanacheRepositoryBase<SportPosition, UUID> {

    public List<SportPosition> findBySportCode(String sportCode) {
        return list("sport.code = ?1 and active = true order by sortOrder, code", sportCode);
    }
}
