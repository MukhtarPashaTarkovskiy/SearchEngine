package searchengine.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import searchengine.model.IndexEntity;
import searchengine.model.LemmaEntity;
import searchengine.model.PageEntity;
import searchengine.model.SiteEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface IndexRepository extends JpaRepository<IndexEntity, Integer> {


    List<IndexEntity> findByLemma(LemmaEntity lemma);

    List<IndexEntity> findByPage(PageEntity page);

    Optional<IndexEntity> findByPageAndLemma(PageEntity page, LemmaEntity lemma);

    @Transactional
    @Modifying
    @Query("delete from IndexEntity i where i.page = :page")
    void deleteAllByPage(@Param("page") PageEntity page);

    @Transactional
    @Modifying
    @Query("delete from IndexEntity i where i.page.site = :site")
    void deleteAllBySite(@Param("site") SiteEntity site);


    @Query("select i.page from IndexEntity i " +
            "where i.lemma in :lemmas " +
            "group by i.page " +
            "having count(distinct i.lemma) = :lemmasCount")
    Set<PageEntity> findPagesHavingAllLemmas(@Param("lemmas") Collection<LemmaEntity> lemmas,
                                             @Param("lemmasCount") long lemmasCount);


    @Query("select i.page.id, sum(i.rank) " +
            "from IndexEntity i " +
            "where i.page in :pages and i.lemma in :lemmas " +
            "group by i.page.id")
    List<Object[]> sumRanksByPage(@Param("pages") Collection<PageEntity> pages,
                                  @Param("lemmas") Collection<LemmaEntity> lemmas);
}
