package searchengine.services;

import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;

@Service
public class Parser {

    public String extractText(String html) {
        try {
            return Jsoup.parse(html).text();
        } catch (Exception e) {
            return html == null ? "" : html;
        }
    }
}
