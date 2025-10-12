package searchengine.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import searchengine.config.SitesList;
import searchengine.dto.statistics.StatisticsResponse;
import searchengine.services.IndexingService;
import searchengine.services.StatisticsService;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ApiController {

    private final StatisticsService statisticsService;
    private final IndexingService indexingService;
    private final SitesList sitesList;

    @GetMapping("/startIndexing")
    public ResponseEntity<Map<String, Object>> startIndexing() {
        boolean ok = indexingService.startIndexing();
        if (!ok) {
            throw new IllegalStateException("Индексация уже запущена");
        }
        return ResponseEntity.ok(Map.of("result", true));
    }

    @GetMapping("/stopIndexing")
    public ResponseEntity<Map<String, Object>> stopIndexing() {
        boolean ok = indexingService.stopIndexing();
        if (!ok) {
            throw new IllegalStateException("Индексация не запущена");
        }
        return ResponseEntity.ok(Map.of("result", true));
    }

    @PostMapping("/indexPage")
    public ResponseEntity<Map<String, Object>> indexPage(@RequestParam("url") String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("Параметр url обязателен");
        }

        boolean inConfig = sitesList.getSites().stream()
                .anyMatch(s -> Objects.nonNull(s.getUrl()) && url.startsWith(s.getUrl()));
        if (!inConfig) {
            throw new IllegalArgumentException(
                    "Данная страница находится за пределами сайтов, указанных в конфигурационном файле");
        }

        boolean ok = indexingService.indexPage(url);
        if (!ok) {
            throw new RuntimeException("Ошибка при индексации страницы");
        }
        return ResponseEntity.ok(Map.of("result", true));
    }

    @GetMapping("/statistics")
    public ResponseEntity<StatisticsResponse> statistics() {
        return ResponseEntity.ok(statisticsService.getStatistics());
    }

}





