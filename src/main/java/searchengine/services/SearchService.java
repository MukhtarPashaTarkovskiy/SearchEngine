package searchengine.services;

import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import searchengine.dto.search.SearchResultDto;
import searchengine.model.*;
import searchengine.repositories.IndexRepository;
import searchengine.repositories.LemmaRepository;
import searchengine.repositories.PageRepository;
import searchengine.repositories.SiteRepository;
import searchengine.utils.LemmaFinder;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SearchService {

    private final LemmaRepository lemmaRepository;
    private final IndexRepository indexRepository;
    private final SiteRepository siteRepository;
    private final PageRepository pageRepository; // <— ДОБАВИЛИ

    @Value("${search.too-frequent-percent:0.8}")
    private double TOO_FREQUENT_PERCENT;

    @Transactional(readOnly = true)
    public List<SearchResultDto> search(String query, String siteUrl, int offset, int limit) throws Exception {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("Задан пустой поисковый запрос");
        }


        Map<String, Integer> queryLemmas = LemmaFinder.getInstance().collectLemmas(query);
        if (queryLemmas.isEmpty()) return Collections.emptyList();


        List<SiteEntity> sites = siteUrl == null
                ? siteRepository.findAll()
                : siteRepository.findByUrl(siteUrl).map(List::of)
                .orElseThrow(() -> new IllegalArgumentException("Указанный сайт не найден: " + siteUrl));

        List<SearchResultDto> allResults = new ArrayList<>();

        for (SiteEntity site : sites) {

            long pagesCount = pageRepository.countBySite(site);
            long lemmasCount = lemmaRepository.countBySite(site);
            if (pagesCount == 0 || lemmasCount == 0) {
                continue;
            }

            Integer threshold = null;
            if (pagesCount >= 50) {
                threshold = Math.max(1, (int) Math.ceil(pagesCount * TOO_FREQUENT_PERCENT));
            }


            List<LemmaEntity> lemmas = lemmaRepository.findForSearch(
                    site,
                    queryLemmas.keySet(),
                    threshold
            );

            if (lemmas.isEmpty()) {
                continue;
            }

            lemmas.sort(Comparator.comparingInt(LemmaEntity::getFrequency));

            Set<PageEntity> pages = indexRepository.findPagesHavingAllLemmas(lemmas, lemmas.size());
            if (pages.isEmpty()) continue;

            Map<Integer, Double> pageToRank = new HashMap<>();
            for (Object[] row : indexRepository.sumRanksByPage(pages, lemmas)) {
                Integer pageId = (Integer) row[0];
                Double sumRank = ((Number) row[1]).doubleValue();
                pageToRank.put(pageId, sumRank);
            }
            if (pageToRank.isEmpty()) continue;

            double maxAbs = pageToRank.values().stream().max(Double::compare).orElse(1.0);

            for (PageEntity page : pages) {
                Double abs = pageToRank.get(page.getId());
                if (abs == null) continue;

                double relevance = abs / maxAbs;
                Document doc = Jsoup.parse(page.getContent());
                String title = doc.title();
                String snippet = makeSnippet(doc.text(), queryLemmas.keySet());

                allResults.add(new SearchResultDto(
                        site.getUrl(),
                        site.getName(),
                        page.getPath(),
                        title,
                        snippet,
                        relevance
                ));
            }
        }

        return allResults.stream()
                .sorted(Comparator.comparingDouble(SearchResultDto::getRelevance).reversed())
                .skip(offset)
                .limit(limit)
                .collect(Collectors.toList());
    }

    private String makeSnippet(String text, Set<String> lemmas) {
        String lowerText = text.toLowerCase();
        int firstIdx = -1;
        String foundLemma = "";

        for (String lemma : lemmas) {
            int idx = lowerText.indexOf(lemma.toLowerCase());
            if (idx >= 0 && (firstIdx == -1 || idx < firstIdx)) {
                firstIdx = idx;
                foundLemma = lemma;
            }
        }

        if (firstIdx == -1) {
            return text.substring(0, Math.min(200, text.length()));
        }

        int start = Math.max(0, firstIdx - 100);
        int end = Math.min(text.length(), firstIdx + 100);
        String fragment = text.substring(start, end);

        for (String lemma : lemmas) {
            fragment = fragment.replaceAll("(?i)" + lemma, "<b>" + lemma + "</b>");
        }
        return fragment;
    }
}

