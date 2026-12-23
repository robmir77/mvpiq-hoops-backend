package com.mvpiq.repositories;
import com.mvpiq.model.Team;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.UUID;
@ApplicationScoped
public class TeamRepository implements PanacheRepositoryBase<Team, UUID> {
 public List<Team> findActiveBySportCode(String code) { return list("sport.code = ?1 and status = 'ACTIVE' order by name", code); }
}