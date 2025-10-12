package searchengine.services;

import lombok.RequiredArgsConstructor;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import searchengine.config.Site;
import searchengine.config.SitesList;
import searchengine.model.PageEntity;
import searchengine.model.SiteEntity;
import searchengine.model.SiteStatus;
import searchengine.repositories.IndexRepository;
import searchengine.repositories.PageRepository;
import searchengine.repositories.SiteRepository;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.RecursiveAction;
import java.util.function.BooleanSupplier;

@Service
@RequiredArgsConstructor
public class Crawler {

    private static final Logger logger = LoggerFactory.getLogger(Crawler.class);
    private static final int MAX_DEPTH = 2;
    private final SitesList sitesList;
    private final SiteRepository siteRepository;
    private final PageRepository pageRepository;
    private final IndexRepository indexRepository;
    private final Indexer indexer;

    public void crawlSite(Site confSite, BooleanSupplier isIndexing) {
        SiteEntity site = prepareSite(confSite);

        String siteBase = normalizeUrl(confSite.getUrl());
        String root = extractRootUrl(siteBase);

        Set<String> visited = ConcurrentHashMap.newKeySet();
        ForkJoinPool fjp = new ForkJoinPool(Math.max(1, Runtime.getRuntime().availableProcessors() / 2));
        try {
            fjp.invoke(new CrawlTask(siteBase, site, root, siteBase, visited, 0, isIndexing));
            site.setStatus(isIndexing.getAsBoolean() ? SiteStatus.INDEXED : site.getStatus());
        } catch (Exception e) {
            site.setStatus(SiteStatus.FAILED);
            site.setLastError(e.getMessage());
        } finally {
            site.setStatusTime(LocalDateTime.now());
            siteRepository.save(site);
            fjp.shutdown();
        }
    }

    public boolean indexPage(String url) {
        String normUrl = normalizeUrl(url);

        Optional<Site> confOpt = sitesList.getSites().stream()
                .filter(s -> normUrl.startsWith(normalizeUrl(s.getUrl())))
                .findFirst();
        if (confOpt.isEmpty()) return false;

        Site confSite = confOpt.get();
        String siteBase = normalizeUrl(confSite.getUrl());
        String root = extractRootUrl(siteBase);

        SiteEntity site = siteRepository.findByUrl(confSite.getUrl()).orElseGet(() -> {
            SiteEntity se = new SiteEntity();
            se.setUrl(confSite.getUrl());
            se.setName(confSite.getName());
            se.setStatus(SiteStatus.INDEXED);
            se.setStatusTime(LocalDateTime.now());
            return siteRepository.save(se);
        });

        try {
            Connection.Response res = fetchResponse(normUrl);
            int status = res.statusCode();
            String body = res.body() == null ? "" : res.body();
            String path = toPath(root, siteBase, normUrl);
            pageRepository.findBySiteAndPath(site, path).ifPresent(existing -> {
                indexRepository.deleteAllByPage(existing);
                pageRepository.delete(existing);
            });

            PageEntity page = savePage(site, root, siteBase, normUrl, status, body);

            if (status < 400) {
                indexer.index(site, page, body);
            }
            return true;

        } catch (Exception e) {
            site.setStatus(SiteStatus.FAILED);
            site.setLastError(e.getMessage());
            site.setStatusTime(LocalDateTime.now());
            siteRepository.save(site);
            return false;
        }
    }

    private String normalizedHost(String host) {
        if (host == null) return null;
        host = host.toLowerCase(Locale.ROOT);
        if (host.startsWith("www.")) host = host.substring(4);
        return host;
    }

    String normalizeUrl(String url) {
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme() == null ? "https" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = normalizedHost(uri.getHost());
            int port = uri.getPort();
            String path = Optional.ofNullable(uri.getPath()).orElse("/");
            if (path.isEmpty()) path = "/";

            String base = scheme + "://" + host + (port == -1 ? "" : ":" + port);
            String result = base + path;
            return result.replaceAll("/+$", "");
        } catch (Exception e) {
            return url;
        }
    }

    String extractRootUrl(String url) {
        try {
            URI u = URI.create(url);
            String scheme = u.getScheme();
            String host = normalizedHost(u.getHost());
            int port = u.getPort();
            if (scheme == null || host == null) {
                return url.replaceFirst("^(https?://[^/]+).*", "$1");
            }
            return scheme.toLowerCase(Locale.ROOT) + "://" + host + (port == -1 ? "" : ":" + port);
        } catch (Exception e) {
            return url.replaceFirst("^(https?://[^/]+).*", "$1");
        }
    }

    Connection.Response fetchResponse(String url) throws IOException {
        String ua = sitesList != null && sitesList.getUserAgent() != null
                ? sitesList.getUserAgent()
                : "Mozilla/5.0 (compatible; MySearchBot/1.0)";
        String ref = sitesList != null && sitesList.getReferer() != null
                ? sitesList.getReferer()
                : "https://www.google.com";

        return Jsoup.connect(url)
                .userAgent(ua)
                .referrer(ref)
                .timeout(20_000)
                .ignoreHttpErrors(true)
                .followRedirects(true)
                .execute();
    }


    String toPath(String root, String siteBase, String fullUrl) {
        String nFull = normalizeUrl(fullUrl);
        String nBase = normalizeUrl(siteBase);
        String nRoot = normalizeUrl(root);

        String rel;
        if (nFull.startsWith(nBase)) {
            rel = nFull.substring(nBase.length());
        } else if (nFull.startsWith(nRoot)) {
            rel = nFull.substring(nRoot.length());
        } else {
            return "/";
        }
        if (rel.isEmpty()) return "/";
        rel = rel.replaceAll("/+$", "").trim();
        return rel.isEmpty() ? "/" : rel;
    }

    PageEntity savePage(SiteEntity site, String root, String siteBase, String link, int code, String htmlContent) {
        String path = toPath(root, siteBase, link);

        PageEntity page = pageRepository.findBySiteAndPath(site, path).orElse(new PageEntity());
        page.setSite(site);
        page.setPath(path);
        page.setCode(code);
        page.setContent(htmlContent == null ? "" : htmlContent);
        return pageRepository.save(page);
    }

    SiteEntity prepareSite(Site confSite) {
        siteRepository.findByUrl(confSite.getUrl()).ifPresent(old -> {
            logger.warn("Удаляем сайт и все связанные сущности: {}", old.getUrl());
            siteRepository.delete(old);
        });
        SiteEntity site = new SiteEntity();
        site.setUrl(confSite.getUrl());
        site.setName(confSite.getName());
        site.setStatus(SiteStatus.INDEXING);
        site.setStatusTime(LocalDateTime.now());
        site.setLastError(null);
        return siteRepository.save(site);
    }

    private class CrawlTask extends RecursiveAction {
        private final String url;
        private final SiteEntity site;
        private final String root;
        private final String siteBase;
        private final Set<String> visited;
        private final int depth;
        private final BooleanSupplier isIndexing;

        CrawlTask(String url, SiteEntity site, String root, String siteBase,
                  Set<String> visited, int depth, BooleanSupplier isIndexing) {
            this.url = url;
            this.site = site;
            this.root = root;
            this.siteBase = siteBase;
            this.visited = visited;
            this.depth = depth;
            this.isIndexing = isIndexing;
        }

        @Override
        protected void compute() {
            if (Thread.currentThread().isInterrupted()) return;
            if (!isIndexing.getAsBoolean()) return;
            if (depth >= MAX_DEPTH) return;

            String normUrl = normalizeUrl(url);
            if (!visited.add(normUrl)) return;

            try {
                Connection.Response res = fetchResponse(normUrl);
                int status = res.statusCode();
                String body = res.body() == null ? "" : res.body();
                PageEntity page = savePage(site, root, siteBase, normUrl, status, body);
                site.setStatusTime(LocalDateTime.now());
                siteRepository.save(site);

                if (status < 400) {
                    indexer.index(site, page, body);
                } else {
                    return;
                }

                if (status == 200 && body != null && !body.isBlank()) {
                    Document doc = res.parse();

                    var links = doc.select("a[href]");
                    logger.info("Parsed {} links on {}", links.size(), normUrl);

                    List<CrawlTask> subtasks = new ArrayList<>();
                    int added = 0;

                    for (Element a : links) {
                        if (!isIndexing.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                            return;
                        }

                        String rawHref = a.absUrl("href");
                        if (rawHref == null || rawHref.isEmpty()) {
                            continue;
                        }

                        String lower = rawHref.toLowerCase(Locale.ROOT);
                        if (lower.startsWith("mailto:")
                                || lower.startsWith("tel:")
                                || lower.startsWith("javascript:")) {
                            continue;
                        }

                        rawHref = rawHref.replaceAll("#.*$", "");
                        String childNorm = normalizeUrl(rawHref);
                        if (childNorm == null || childNorm.isEmpty()) {
                            continue;
                        }

                        try {
                            URI uri = URI.create(childNorm);
                            URI rootUri = URI.create(root);
                            if (!Objects.equals(normalizedHost(uri.getHost()), normalizedHost(rootUri.getHost()))) {
                                logger.debug("Skip external link: {}", childNorm);
                                continue;
                            }
                        } catch (Exception ignored) {
                            continue;
                        }

                        logger.debug("Candidate link: {}", childNorm);
                        subtasks.add(new CrawlTask(childNorm, site, root, siteBase, visited, depth + 1, isIndexing));
                        added++;
                    }

                    logger.info("Spawn {} subtasks from {}", added, normUrl);

                    Integer delay = sitesList.getDelayMs();
                    if (delay != null && delay > 0) {
                        try {
                            Thread.sleep(delay);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }

                    if (!subtasks.isEmpty()) {
                        invokeAll(subtasks);
                    }
                }

            } catch (IOException e) {
                logger.debug("Ошибка доступа {}: {}", normUrl, e.toString());
            } catch (Exception e) {
                logger.error("Неожиданная ошибка {}: {}", normUrl, e.toString());
            }
        }
    }
}
