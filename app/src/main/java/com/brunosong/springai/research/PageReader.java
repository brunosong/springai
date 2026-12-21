package com.brunosong.springai.research;

import org.springframework.stereotype.Component;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.io.IOException;
import java.net.URI;

/** URL 하나를 받아 본문 글자만 뽑는다 */
@Component
public class PageReader {

    private static final int MAX_BODY_BYTES = 2 * 1024 * 1024;   // 2MB 넘는 페이지는 자른다
    private static final int MAX_REDIRECTS = 3;

    public record Page(String url, String title, String text) {}

    public Page read(String url) throws IOException {
        String current = url;
        // 리다이렉트를 직접 따라간다. 자동으로 따라가면 "외부 주소 → 내부 주소" 로 넘어가는 걸 검사할 수 없다.
        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            UrlGuard.check(current);

            Connection.Response res = Jsoup.connect(current)
                    .userAgent("Mozilla/5.0 (compatible; study-research-bot)")
                    .timeout(10_000)
                    .maxBodySize(MAX_BODY_BYTES)
                    .followRedirects(false)
                    .ignoreHttpErrors(true)
                    .execute();               // HTML 이 아니면(PDF 등) UnsupportedMimeTypeException

            int status = res.statusCode();
            if (status >= 300 && status < 400 && res.hasHeader("Location")) {
                current = URI.create(current).resolve(res.header("Location")).toString();
                continue;
            }
            if (status >= 400) {
                throw new IOException("HTTP " + status);
            }

            Document doc = res.parse();
            // 본문과 상관없는 부분을 지운다 (메뉴, 머리말, 꼬리말, 스크립트 ...)
            doc.select("script, style, noscript, nav, header, footer, aside, form").remove();
            return new Page(current, doc.title(), doc.body().text());
        }
        throw new IOException("리다이렉트가 너무 많다: " + url);
    }
}
