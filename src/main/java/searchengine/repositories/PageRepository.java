package searchengine.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import searchengine.model.PageEntity;
import searchengine.model.SiteEntity;
import java.util.List;
import java.util.Optional;

public interface PageRepository extends JpaRepository<PageEntity, Integer> {

    List<PageEntity> findBySite(SiteEntity site);

    long countBySite(SiteEntity site);


    Optional<PageEntity> findBySiteAndPath(SiteEntity site, String path);

    boolean existsBySiteAndPath(SiteEntity site, String path);

    void deleteAllBySite(SiteEntity site);
}
