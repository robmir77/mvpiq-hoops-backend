package com.mvpiq.repositories;

import com.mvpiq.model.MediaAsset;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class MediaAssetRepository implements PanacheRepositoryBase<MediaAsset, UUID> {

    public List<MediaAsset> findByOwner(UUID ownerId) {
        return find("ownerId = ?1 order by createdAt desc", ownerId).list();
    }

    public List<MediaAsset> findPublicByOwner(UUID ownerId) {
        return find("ownerId = ?1 and visibility = 'PUBLIC' order by createdAt desc", ownerId).list();
    }

    public List<MediaAsset> findPublic() {
        return find("visibility = 'PUBLIC' order by createdAt desc").page(0, 100).list();
    }
}
