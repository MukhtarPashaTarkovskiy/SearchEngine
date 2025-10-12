package searchengine.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import searchengine.config.Site;
import searchengine.config.SitesList;
import searchengine.model.SiteStatus;
import searchengine.repositories.SiteRepository;
import javax.annotation.PreDestroy;
import javax.transaction.Transactional;
import java.time.LocalDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
@RequiredArgsConstructor
public class IndexingServiceImpl implements IndexingService {

    private final SitesList sitesList;
    private final SiteRepository siteRepository;
    private final Crawler crawler;

    private final AtomicBoolean indexing = new AtomicBoolean(false);


    private volatile ExecutorService pool;

    @Override
    public boolean isIndexing() {
        return indexing.get();
    }

    @Override
    public boolean startIndexing() {
        if (!indexing.compareAndSet(false, true)) {
            return false;
        }

        try {
            ExecutorService newPool = Executors.newFixedThreadPool(Math.max(1, sitesList.getSites().size()));
            pool = newPool;

            for (Site s : sitesList.getSites()) {
                newPool.submit(() -> crawler.crawlSite(s, this::isIndexing));
            }
            return true;

        } catch (RuntimeException ex) {
            indexing.set(false);
            ExecutorService p = pool;
            pool = null;
            if (p != null) {
                p.shutdownNow();
            }
            throw ex;
        }
    }

    @Override
    public boolean stopIndexing() {
        if (!indexing.compareAndSet(true, false)) {
            return false;
        }

        ExecutorService p = pool;
        pool = null;
        if (p != null) {
            p.shutdownNow();
        }

        siteRepository.findAll().forEach(se -> {
            if (se.getStatus() == SiteStatus.INDEXING) {
                se.setStatus(SiteStatus.FAILED);
                se.setLastError("Индексация остановлена пользователем");
                se.setStatusTime(LocalDateTime.now());
                siteRepository.save(se);
            }
        });

        return true;
    }

    @Transactional
    @Override
    public boolean indexPage(String url) {
        return crawler.indexPage(url);
    }

    @PreDestroy
    void onDestroy() {
        ExecutorService p = pool;
        pool = null;
        if (p != null) {
            p.shutdownNow();
        }
        indexing.set(false);
    }
}





