package com.parse.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

public class parseService {
    public static void main(String[] args) {
        try {
            String targetUrl = "http://publication.pravo.gov.ru/api/PublicBlocks";
            Document doc = Jsoup.connect(targetUrl)
                    .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36") 
                    .timeout(10000)
                    .get();

            Elements items = doc.select(".document-item");

            for (Element item : items) {
                String title = item.select("a.document-title").text(); 
                String link = item.select("a.document-title").attr("abs:href"); 
                String date = item.select(".document-date").text(); 

                System.out.println("Название: " + title);
                System.out.println("Ссылка: " + link);
                System.out.println("Дата: " + date);
                System.out.println("---");
            }

        } catch (Exception e) {
            e.printStackTrace(); 
        }
    }
}