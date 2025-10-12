package searchengine.services;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import searchengine.model.PageEntity;
import searchengine.model.SiteEntity;
import searchengine.utils.LemmaFinder;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class Indexer {

    private static final Logger log = LoggerFactory.getLogger(Indexer.class);
    private final Parser parser;
    private final LemmaService lemmaService;


    public void index(SiteEntity site, PageEntity page, String html) {
        try {
            String text = parser.extractText(html);
            Map<String, Integer> lemmas = LemmaFinder.getInstance().collectLemmas(text);
            lemmaService.applyLemmas(site, page, lemmas);
            log.info("Индексация завершена: {} ({} лемм)", page.getPath(), lemmas.size());
        } catch (Exception e) {
            log.error("Ошибка индексации страницы {}: {}", page.getPath(), e.toString());
        }
    }
}
