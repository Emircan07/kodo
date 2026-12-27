package com.tradeBot.trader.service;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/** Normalizes free-text symbol searches: lower case, accents dropped, punctuation treated as spaces. */
final class SearchText {

    private SearchText() { }

    static List<String> words(String text) {
        if (text == null) return List.of();
        String plain = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
        return plain.isEmpty() ? List.of() : List.of(plain.split(" "));
    }

    /** True when every query word is the start of at least one candidate word. */
    static boolean everyWordStartsOneOf(List<String> queryWords, List<String> candidateWords) {
        return queryWords.stream().allMatch(word -> candidateWords.stream().anyMatch(candidate -> candidate.startsWith(word)));
    }
}
