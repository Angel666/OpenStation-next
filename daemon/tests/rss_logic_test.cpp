#include "../src/plugins/rss_logic.hpp"

#include <cassert>
#include <cstdio>
#include <string>
#include <vector>

namespace {
openstation::json::Value parse(const char* raw) {
    openstation::json::Value v;
    const bool ok = openstation::json::Parser::parse(raw, v);
    assert(ok);
    return v;
}
} // namespace

int main() {
    using namespace openstation;
    using namespace openstation::rss;

    // 1. URL validation & sanitization
    assert(is_valid_feed_url("https://lenta.ru/rss/news"));
    assert(is_valid_feed_url("http://example.com/feed.xml"));
    assert(!is_valid_feed_url("ftp://example.com/feed.xml"));
    assert(!is_valid_feed_url("https://localhost/feed"));
    assert(!is_valid_feed_url("https://bad host/rss"));
    assert(!is_valid_feed_url("not-a-url"));
    assert(host_from_url("https://www.kommersant.ru/RSS/news.xml") == "kommersant.ru");
    assert(sanitize_source_id("My Feed #1!") == "myfeed1");

    // 2. Settings defaults, clamping & round-trip
    Settings defs = default_settings();
    assert(defs.sources.size() == 6);
    assert(defs.sources[0].enabled);
    assert(!defs.sources[3].enabled);

    json::Value raw_settings = parse(R"JSON({
      "refreshMin": 1,
      "maxItemsPerSource": 99,
      "maxTotalItems": 2,
      "showSource": false,
      "tickerSpeed": "FAST",
      "sources": [
        {"id": "custom1", "name": "Тестовый", "url": "https://example.org/rss.xml", "enabled": true},
        {"id": "bad", "name": "Bad", "url": "javascript:alert(1)", "enabled": true}
      ]
    })JSON");
    Settings s = settings_from_json(raw_settings, defs);
    assert(s.refresh_min == 5);
    assert(s.max_items_per_source == 25);
    assert(s.max_total_items == 5);
    assert(!s.show_source);
    assert(s.ticker_speed == "fast");
    assert(s.sources.size() == 1);
    assert(s.sources[0].id == "custom1");
    assert(s.sources[0].name == "Тестовый");

    json::Value rt = settings_to_json(s);
    assert(rt.get("tickerSpeed")->as_str() == "fast");
    assert(rt.get("sources")->arr_val.size() == 1);

    // 3. RSS 2.0 XML parsing with CDATA, HTML & double-encoded entities, RFC 2822 dates
    const std::string rss_xml = R"XML(<?xml version="1.0" encoding="UTF-8"?>
    <rss version="2.0"><channel><title>Лента</title>
      <item>
        <title><![CDATA[Первая &laquo;главная&raquo; новость]]></title>
        <description>&lt;p&gt;Подробности &amp;mdash; текст&lt;/p&gt;</description>
        <link>https://lenta.ru/news/1</link>
        <pubDate>Sun, 20 Dec 2026 12:30:00 +0300</pubDate>
      </item>
      <item>
        <title>Вторая новость</title>
        <description>Обычное описание</description>
        <link>javascript:evil()</link>
        <pubDate>Sun, 20 Dec 2026 10:00:00 MSK</pubDate>
      </item>
    </channel></rss>)XML";

    Source lenta{"lenta", "Lenta.ru", "https://lenta.ru/rss/news", true, true};
    auto rss_items = parse_feed_xml(rss_xml, lenta, 8);
    assert(rss_items.size() == 2);
    assert(rss_items[0].title == "Первая «главная» новость");
    assert(rss_items[0].summary == "Подробности — текст");
    assert(rss_items[0].link == "https://lenta.ru/news/1");
    assert(rss_items[0].pub_ts == utc_seconds_from_civil(2026, 12, 20, 9, 30, 0));
    assert(rss_items[1].link.empty()); // non-http link stripped
    assert(rss_items[1].pub_ts == utc_seconds_from_civil(2026, 12, 20, 7, 0, 0));

    // 4. Atom feed parsing with <link rel="alternate" href="..."/> and ISO 8601
    const std::string atom_xml = R"XML(<?xml version="1.0" encoding="utf-8"?>
    <feed xmlns="http://www.w3.org/2005/Atom">
      <entry>
        <title>Релиз ядра</title>
        <link rel="self" href="https://habr.com/self"/>
        <link rel="alternate" href="https://habr.com/ru/news/123"/>
        <summary><![CDATA[<b>Важное</b> обновление]]></summary>
        <published>2026-12-20T13:15:00+03:00</published>
      </entry>
    </feed>)XML";
    Source habr{"habr", "Хабр", "https://habr.com/ru/rss/news/?fl=ru", true, true};
    auto atom_items = parse_feed_xml(atom_xml, habr, 8);
    assert(atom_items.size() == 1);
    assert(atom_items[0].title == "Релиз ядра");
    assert(atom_items[0].link == "https://habr.com/ru/news/123");
    assert(atom_items[0].summary == "Важное обновление");
    assert(atom_items[0].pub_ts == utc_seconds_from_civil(2026, 12, 20, 10, 15, 0));

    // 5. CP1251 feed conversion to valid UTF-8 ("Привет" in windows-1251: CF F0 E8 E2 E5 F2)
    const std::string cp1251_title = "\xCF\xF0\xE8\xE2\xE5\xF2";
    const std::string cp1251_xml =
        "<?xml version=\"1.0\" encoding=\"windows-1251\"?><rss><channel><item><title>" +
        cp1251_title +
        "</title></item></channel></rss>";
    auto cp_items = parse_feed_xml(cp1251_xml, lenta, 5, "application/rss+xml; charset=windows-1251");
    assert(cp_items.size() == 1);
    assert(utf8_is_valid(cp_items[0].title));
    assert(cp_items[0].title == "Привет");

    // 6. Merge, newest-first sort, Cyrillic case-insensitive deduplication & cap
    std::vector<Item> mixed;
    mixed.push_back(rss_items[1]); // 10:00 MSK
    Item dup = atom_items[0];
    dup.title = "релиз ядра"; // duplicate with different case
    dup.pub_ts = rss_items[1].pub_ts - 10;
    mixed.push_back(dup);
    mixed.push_back(atom_items[0]); // 13:15 MSK (newest)
    mixed.push_back(rss_items[0]);  // 12:30 MSK
    auto merged = merge_and_sort_items(std::move(mixed), 2);
    assert(merged.size() == 2);
    assert(merged[0].title == "Релиз ядра");
    assert(merged[1].title == "Первая «главная» новость");

    // 7. Long >320B RSS summary with paragraphs & <yandex:full-text> priority
    std::string long_p1 = "Первый длинный абзац статьи о технологиях и искусственном интеллекте в современных устройствах.";
    std::string long_p2 = "Второй длинный абзац с подробным разбором производительности, памяти и скорости отклика системы.";
    std::string long_p3 = "Третий абзац с выводами разработчиков и планами дальнейших обновлений прошивки устройства.";
    const std::string full_rss_xml =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?><rss version=\"2.0\" xmlns:yandex=\"http://news.yandex.ru\"><channel>"
        "<item><title>Большая статья</title>"
        "<description>Короткий анонс.</description>"
        "<yandex:full-text>&lt;p&gt;" + long_p1 + "&lt;/p&gt;&lt;p&gt;" + long_p2 + "&lt;/p&gt;&lt;p&gt;" + long_p3 + "&lt;/p&gt;</yandex:full-text>"
        "<link>https://habr.com/ru/news/999/</link>"
        "</item></channel></rss>";
    auto full_items = parse_feed_xml(full_rss_xml, habr, 5);
    assert(full_items.size() == 1);
    assert(full_items[0].summary.size() > 320);
    assert(full_items[0].summary.find("\n\n") != std::string::npos);
    assert(full_items[0].summary.find(long_p3) != std::string::npos);

    // 8. HTML article extraction: <article> + <nav> noise filtering
    const std::string habr_html = R"HTML(
      <html><head><meta property="og:description" content="Короткое описание из мета-тега."></head>
      <body>
        <nav><p>Главное Россия Мир Наука Спорт</p></nav>
        <p>Меню без знаков препинания</p>
        <article>
          <script>var secret = "ignore me please";</script>
          <p>Первый полноценный абзац новости внутри тега article с нормальной пунктуацией.</p>
          <p>Второй полноценный абзац новости, который должен сохраниться отдельным блоком.</p>
        </article>
      </body></html>
    )HTML";
    const std::string habr_extracted = extract_html_article_text(habr_html);
    assert(habr_extracted.find("Меню без знаков") == std::string::npos);
    assert(habr_extracted.find("ignore me") == std::string::npos);
    assert(habr_extracted.find("Первый полноценный абзац") != std::string::npos);
    assert(habr_extracted.find("\n\nВторой полноценный абзац") != std::string::npos);

    // 9. HTML article extraction: RIA-style <div class="article__text">
    const std::string ria_html = R"HTML(
      <html><body>
        <div class="article__header">Заголовок</div>
        <div class="article__text">РИА Новости передают важную информацию о новых изменениях в отрасли.</div>
        <div class="article__text">Эксперты отметили значительный рост интереса к локальным ассистентам.</div>
      </body></html>
    )HTML";
    const std::string ria_extracted = extract_html_article_text(ria_html);
    assert(ria_extracted.find("РИА Новости передают") != std::string::npos);
    assert(ria_extracted.find("\n\nЭксперты отметили") != std::string::npos);

    // 10. HTML article extraction: og:description fallback when no <p>/article body exists
    const std::string meta_only_html = R"HTML(
      <html><head>
        <meta property="og:description" content="Полное описание из OpenGraph, когда тело страницы загружается динамически.">
      </head><body><div id="app">Загрузка...</div></body></html>
    )HTML";
    const std::string meta_extracted = extract_html_article_text(meta_only_html);
    assert(meta_extracted.find("Полное описание из OpenGraph") != std::string::npos);

    std::printf("rss_logic_test: all checks passed\n");
    return 0;
}
