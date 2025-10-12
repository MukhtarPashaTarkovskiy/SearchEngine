package searchengine.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import searchengine.model.LemmaEntity;
import searchengine.model.SiteEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LemmaRepository extends JpaRepository<LemmaEntity, Integer> {

    Optional<LemmaEntity> findFirstBySiteAndLemma(SiteEntity site, String lemma);

    List<LemmaEntity> findBySite(SiteEntity site);

    void deleteAllBySite(SiteEntity site);

    long countBySite(SiteEntity site);

    @Query("select l from LemmaEntity l " +
            "where l.site = :site " +
            "  and l.lemma in :lemmas " +
            "  and (:threshold is null or l.frequency <= :threshold)")
    List<LemmaEntity> findForSearch(@Param("site") SiteEntity site,
                                    @Param("lemmas") Collection<String> lemmas,
                                    @Param("threshold") Integer threshold);
}
