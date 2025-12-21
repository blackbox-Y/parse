package com.parse.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.FileWriter;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class KoapParser {

    // Настройки
    private static final String DOC_ID = "470988"; // ID АПК РФ
    private static final int TARGET_ARTICLES = 200;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    // HTTP-клиент с настройками User-Agent
    private static final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(REQUEST_TIMEOUT)
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final HttpRequest.Builder defaultRequestBuilder = HttpRequest.newBuilder()
            .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36")
            .header("Referer", "http://actual.pravo.gov.ru/")
            .timeout(REQUEST_TIMEOUT);

    private static final ObjectMapper objectMapper = new ObjectMapper();

    // Функция для выполнения HTTP-запроса с повторными попытками
    private static String fetchWithRetry(String urlString, int maxRetries) throws IOException, InterruptedException {
        URI uri = URI.create(urlString);
        HttpRequest request = defaultRequestBuilder.uri(uri).GET().build();

        int attempt = 0;
        IOException lastException = null;

        while (attempt < maxRetries) {
            try {
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    return response.body();
                } else {
                    throw new IOException("HTTP " + response.statusCode() + " for URL: " + urlString);
                }
            } catch (IOException e) {
                lastException = e;
                attempt++;
                if (attempt < maxRetries) {
                    Thread.sleep(2000 * attempt); // Экспоненциальная задержка
                }
            }
        }
        throw lastException;
    }

    // 1. Загрузка структуры документа
    private static JsonNode getStructure(String docId) throws IOException, InterruptedException {
        System.out.println("1. Скачиваю структуру...");
        String url = "http://actual.pravo.gov.ru:8000/api/ebpi/getcontent/?bpa=ebpi&rdk=" + docId;
        String jsonResponse = fetchWithRetry(url, 3);
        return objectMapper.readTree(jsonResponse);
    }

    // 2. Загрузка полного текста документа в HTML
    private static String getFullTextHtml(String docId) throws IOException, InterruptedException {
        System.out.println("2. Скачиваю текст...");
        String url = "http://actual.pravo.gov.ru:8000/api/ebpi/redtext?bpa=ebpi&t=" + docId + "&ttl=1";
        String jsonResponse = fetchWithRetry(url, 3);
        JsonNode rootNode = objectMapper.readTree(jsonResponse);
        return rootNode.get("redtext").asText();
    }

    // 3. Парсинг HTML и построение карты параграфов
    private static Map<String, Integer> parseParagraphs(String htmlContent, List<Paragraph> allParagraphs) {
        System.out.println("3. Индексируем текст...");
        Document doc = Jsoup.parse(htmlContent);
        Elements paragraphs = doc.select("p[id]");

        Map<String, Integer> paraMap = new HashMap<>();
        int index = 0;

        for (Element p : paragraphs) {
            String pId = p.id();
            String text = p.text().trim();
            if (!text.isEmpty()) {
                allParagraphs.add(new Paragraph(pId, text));
                paraMap.put(pId, index);
                index++;
            }
        }
        return paraMap;
    }

    // 4. Сбор статей в структурированный список
    private static List<Article> collectArticles(JsonNode structureData, Map<String, Integer> paraMap,
                                                List<Paragraph> allParagraphs, int targetCount) {
        System.out.println("4. Формируем датасет...");
        List<Article> dataset = new ArrayList<>();
        String currentPart = "Вводная часть";

        JsonNode dataArray = structureData.get("data");
        if (dataArray == null || !dataArray.isArray()) {
            return dataset;
        }

        for (JsonNode item : dataArray) {
            // Обновляем текущий раздел/главу
            String unit = item.has("unit") ? item.get("unit").asText() : "";
            if ("раздел".equals(unit) || "глава".equals(unit)) {
                currentPart = item.get("caption").asText();
                continue;
            }

            // Собираем статьи
            if ("статья".equals(unit)) {
                String title = item.get("caption").asText();
                String startId = item.get("np").asText();
                String endId = item.get("npe").asText();

                Integer startIdx = paraMap.get(startId);
                Integer endIdx = paraMap.get(endId);

                if (startIdx != null && endIdx != null) {
                    if (endIdx < startIdx) endIdx = startIdx;

                    List<Paragraph> chunk = allParagraphs.subList(startIdx, endIdx + 1);
                    StringBuilder fullTextBuilder = new StringBuilder();
                    for (Paragraph p : chunk) {
                        fullTextBuilder.append(p.text).append("\n");
                    }
                    String fullText = fullTextBuilder.toString().trim();

                    dataset.add(new Article(title, fullText, currentPart));

                    // Останавливаемся после сбора нужного количества статей
                    if (dataset.size() >= targetCount) {
                        break;
                    }
                }
            }
        }
        return dataset;
    }

    // 5. Сохранение данных в CSV-файлы
    private static void saveToCsv(List<Article> dataset) throws IOException {
        // Файл 1: Чистый датасет
        try (FileWriter cleanWriter = new FileWriter("apk_dataset_CLEAN.csv")) {
            cleanWriter.write("\"title\",\"section\",\"text\"\n");
            for (Article article : dataset) {
                String escapedText = article.text.replace("\"", "\"\"");
                cleanWriter.write(String.format("\"%s\",\"%s\",\"%s\"\n",
                        article.title, article.section, escapedText));
            }
        }

        // Файл 2: Статистика
        try (FileWriter statsWriter = new FileWriter("apk_dataset_STATS.csv")) {
            statsWriter.write("\"title\",\"section\",\"char_count\",\"word_count\"\n");
            for (Article article : dataset) {
                int charCount = article.text.length();
                int wordCount = article.text.isEmpty() ? 0 : article.text.split("\\s+").length;
                statsWriter.write(String.format("\"%s\",\"%s\",%d,%d\n",
                        article.title, article.section, charCount, wordCount));
            }
        }

        // Вывод сводки в консоль
        System.out.println("\n" + "=");
        System.out.println(" ГОТОВО! ");
        System.out.println("=");
        System.out.println("1. Файл для обучения: apk_dataset_CLEAN.csv (содержит тексты)");
        System.out.println("2. Файл статистики:   apk_dataset_STATS.csv (содержит цифры)");
        System.out.println("-");
        System.out.println("Всего статей: " + dataset.size());
        long avgChars = (long) dataset.stream().mapToInt(a -> a.text.length()).average().orElse(0);
        System.out.println("Средняя длина: " + (int) avgChars + " символов");
    }

    // Вспомогательные классы для хранения данных
    static class Paragraph {
        String id;
        String text;

        Paragraph(String id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    static class Article {
        String title;
        String text;
        String section;

        Article(String title, String text, String section) {
            this.title = title;
            this.text = text;
            this.section = section;
        }
    }

    // Главный метод
    public static void main(String[] args) {
        try {
            // 1. Загрузка данных
            JsonNode structureData = getStructure(DOC_ID);
            String htmlContent = getFullTextHtml(DOC_ID);

            // 2. Парсинг
            List<Paragraph> allParagraphs = new ArrayList<>();
            Map<String, Integer> paraMap = parseParagraphs(htmlContent, allParagraphs);

            // 3. Сбор статей (ограничение до TARGET_ARTICLES)
            List<Article> dataset = collectArticles(structureData, paraMap, allParagraphs, TARGET_ARTICLES);

            // 4. Сохранение
            saveToCsv(dataset);
            System.out.print(dataset);

        } catch (Exception e) {
            System.err.println("Ошибка выполнения: " + e.getMessage());
            e.printStackTrace();
        }
    }
}