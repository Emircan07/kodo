package com.tradeBot.trader.security;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A new Turkish text without an English entry in i18n.js would show up in Turkish on the English screen. */
class TranslationCoverageTest {

    private static final Path MAIN = Path.of("src/main");
    private static final Path STATIC = MAIN.resolve("resources/static");
    private static final Pattern TURKISH = Pattern.compile("[çğıöşüÇĞİÖŞÜ]");
    private static final Pattern ENTRY = Pattern.compile("'((?:[^'\\\\]|\\\\.)*)': '((?:[^'\\\\]|\\\\.)*)'");

    @Test
    void everyTextOnThePagesHasAnEnglishEntry() throws Exception {
        Set<String> known = keys(false);
        List<String> missing = new ArrayList<>();
        for (String page : List.of("index.html", "settings.html", "error/404.html")) {
            String html = Files.readString(STATIC.resolve(page)).replaceAll("(?s)<style>.*?</style>", "");
            Matcher texts = Pattern.compile(">([^<]+)<|(?:aria-label|title|placeholder)=\"([^\"]+)\"").matcher(html);
            while (texts.find()) check(texts.group(1) != null ? texts.group(1) : texts.group(2), known, missing);
        }
        for (String script : List.of("dashboard.js", "settings.js")) {
            String js = Files.readString(STATIC.resolve("js").resolve(script)).replaceAll("(?m)//.*$", "");
            Matcher literals = Pattern.compile("(\\bt\\()?'((?:[^'\\\\\\n]|\\\\.)*)'").matcher(js);
            while (literals.find()) {
                if (literals.group(1) != null) check(literals.group(2).replace("\\n", "\n"), known, missing);
                else if (TURKISH.matcher(literals.group(2)).find()) missing.add("not wrapped in t(): " + literals.group(2));
            }
            for (int at = js.indexOf('`'); at >= 0; at = js.indexOf('`', at + 1)) {
                boolean tagged = at > 1 && js.charAt(at - 1) == 't' && !Character.isLetterOrDigit(js.charAt(at - 2));
                if (tagged) {
                    String key = templateKey(js, at + 1);
                    if (!known.contains(key)) missing.add(key);
                }
            }
        }
        assertEquals(List.of(), missing);
    }

    @Test
    void everyServerMessageHasAnEnglishEntry() throws Exception {
        Set<String> known = keys(true);
        List<String> missing = new ArrayList<>();
        try (var files = Files.walk(MAIN.resolve("java"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String java = Files.readString(file).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)(^|\\s)//.*$", "");
                Matcher literals = Pattern.compile("\"((?:[^\"\\\\\\n]|\\\\.)*)\"").matcher(java);
                while (literals.find()) {
                    String text = literals.group(1).replace("\\\"", "\"");
                    // Coin search words, not a message.
                    if (!TURKISH.matcher(text).find() || text.equals("Turkish Lira Türk Lirası")) continue;
                    // Messages are often joined from pieces, so a piece only has to be part of an entry.
                    if (known.stream().noneMatch(key -> key.contains(text) || text.contains(key) && key.length() > 20)) missing.add(text);
                }
            }
        }
        assertEquals(List.of(), missing);
    }

    @Test
    void translationsKeepEveryValue() throws Exception {
        Matcher entries = ENTRY.matcher(Files.readString(STATIC.resolve("js/i18n.js")));
        int count = 0;
        while (entries.find()) {
            assertEquals(placeholders(entries.group(1)), placeholders(entries.group(2)), entries.group(1));
            count++;
        }
        assertTrue(count > 300, "entries found: " + count);
    }

    private static Set<String> placeholders(String text) {
        return Pattern.compile("\\{\\d}").matcher(text).results().map(match -> match.group()).collect(Collectors.toSet());
    }

    private static Set<String> keys(boolean server) throws Exception {
        String js = Files.readString(STATIC.resolve("js/i18n.js"));
        int split = js.indexOf("const EN_SERVER");
        return ENTRY.matcher(server ? js.substring(split) : js.substring(0, split)).results()
                .map(entry -> entry.group(1).replace("\\n", "\n").replace("\\'", "'")).collect(Collectors.toSet());
    }

    private static void check(String text, Set<String> known, List<String> missing) {
        if (TURKISH.matcher(text).find() && !known.contains(text) && !known.contains(text.trim())) missing.add(text.trim());
    }

    /** The text of a template literal with its values replaced by {0}, {1}, as t`...` looks it up. */
    private static String templateKey(String js, int at) {
        StringBuilder key = new StringBuilder();
        for (int value = 0; js.charAt(at) != '`'; at++) {
            if (js.startsWith("${", at)) {
                at = endOfValue(js, at + 2);
                key.append('{').append(value++).append('}');
            } else if (js.startsWith("\\n", at)) {
                key.append('\n');
                at++;
            } else {
                key.append(js.charAt(at));
            }
        }
        return key.toString();
    }

    private static int endOfValue(String js, int at) {
        for (int depth = 1; ; at++) {
            char c = js.charAt(at);
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return at;
            else if (c == '`') {
                for (at++; js.charAt(at) != '`'; at++) if (js.startsWith("${", at)) at = endOfValue(js, at + 2);
            }
        }
    }
}
