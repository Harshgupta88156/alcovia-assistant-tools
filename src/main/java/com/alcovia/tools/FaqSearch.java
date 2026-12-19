package com.alcovia.tools;

import com.alcovia.tools.Model.Faq;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Keyword search over the FAQs, built to return nothing rather than a loose match.
 *
 * <p>A query is cut down to its meaningful words. Each word counts for more the rarer it is in the
 * FAQs. An FAQ is returned only if it covers at least 40% of that weight and shares a word with the
 * question itself, not just a passing mention in the answer. Words that appear in no FAQ keep full
 * weight, so "how much does the programme cost" finds nothing instead of anything that mentions
 * the programme.
 */
final class FaqSearch {

    private static final double ANSWER_WEIGHT = 0.6; // a word found only in the answer counts for less
    private static final double MIN_COVERAGE = 0.4;

    private static final Map<String, String> PHRASES = Map.of( // applied before splitting into words
            "money back", "refund",
            "new year", "winter",
            "take a break", "pause",
            "what is alcovia", "programme");
    private static final Map<String, String> SYNONYMS = Map.ofEntries(
            Map.entry("move", "reschedule"),
            Map.entry("shift", "reschedule"),
            Map.entry("postpone", "reschedule"),
            Map.entry("prepone", "reschedule"),
            Map.entry("switch", "change"),
            Map.entry("swap", "change"),
            Map.entry("replace", "change"),
            Map.entry("different", "change"),
            Map.entry("another", "change"),
            Map.entry("new", "change"),
            Map.entry("freeze", "pause"),
            Map.entry("skip", "miss"),
            Map.entry("absent", "miss"),
            Map.entry("christmas", "winter"),
            Map.entry("holiday", "winter"),
            Map.entry("vacation", "winter"),
            Map.entry("december", "winter"),
            Map.entry("january", "winter"),
            Map.entry("pay", "payment"),
            Map.entry("paid", "payment"),
            Map.entry("card", "payment"),
            Map.entry("upi", "payment"),
            Map.entry("emi", "payment"),
            Map.entry("instalment", "payment"),
            Map.entry("installment", "payment"),
            Map.entry("college", "university"),
            Map.entry("program", "programme"),
            Map.entry("brother", "sibling"),
            Map.entry("sister", "sibling"),
            Map.entry("message", "contact"),
            Map.entry("reach", "contact"),
            Map.entry("talk", "contact"),
            Map.entry("call", "contact"),
            Map.entry("privacy", "protect"),
            Map.entry("private", "protect"),
            Map.entry("safe", "protect"),
            Map.entry("secure", "protect"),
            Map.entry("info", "data"),
            Map.entry("information", "data"),
            Map.entry("duration", "long"),
            Map.entry("length", "long"),
            Map.entry("aged", "age"));
    private static final Set<String> STOPWORDS = Set.of("""
            a about after alcovia am an and any are as at be been before between by can child could
            credit daughter day days did do does during each end explain fast few for from get gets
            getting give go going good had happen happens has have he held hello her hi his how i if
            in include is it its just kid last leave let many me much my need next no not of on one
            option options or other our period please policy possible quick quickly rule rules
            schedule see she should so some son soon student students take tell than that the their
            them there they this time times timing timings to us want was we were what when where
            which who will with work works would you your
            """.strip().split("\\s+"));
    private static final List<String> SUFFIXES = List.of(
            "ations", "ation", "ments", "ment", "ings", "ing", "able", "ate", "ed", "es", "s", "e");

    private record Indexed(Faq faq, Set<String> question, Set<String> answer) {}

    private record Scored(Faq faq, double coverage) {}

    private FaqSearch() {}

    /** The matching FAQs, best first. An empty list means the FAQs do not cover the query. */
    static List<Faq> search(List<Faq> faqs, String query) {
        List<Indexed> index = latest(faqs).stream()
                .map(f -> new Indexed(f, words(f.question()), words(f.answer())))
                .toList();
        Map<String, Double> weights = new LinkedHashMap<>();
        for (String word : words(query)) {
            long foundIn = index.stream()
                    .filter(i -> i.question().contains(word) || i.answer().contains(word)).count();
            weights.put(word, Math.log((index.size() + 1.0) / (foundIn + 1)) + 0.1);
        }
        double total = weights.values().stream().mapToDouble(w -> w).sum();

        List<Scored> scored = new ArrayList<>();
        for (Indexed entry : index) {
            double inQuestion = 0;
            double inAnswer = 0;
            for (var weight : weights.entrySet()) {
                if (entry.question().contains(weight.getKey())) {
                    inQuestion += weight.getValue();
                } else if (entry.answer().contains(weight.getKey())) {
                    inAnswer += weight.getValue();
                }
            }
            double coverage = (inQuestion + ANSWER_WEIGHT * inAnswer) / total;
            if (inQuestion > 0 && coverage >= MIN_COVERAGE) {
                scored.add(new Scored(entry.faq(), coverage));
            }
        }
        return scored.stream()
                .sorted(Comparator.comparingDouble(Scored::coverage).reversed())
                .map(Scored::faq)
                .toList();
    }

    /** Where the same question was answered twice (refunds, rescheduling), keep the newest answer. */
    private static List<Faq> latest(List<Faq> faqs) {
        Map<String, Faq> newest = new LinkedHashMap<>();
        faqs.stream()
                .sorted(Comparator.comparing(Faq::updatedAt))
                .forEach(f -> newest.put(f.question().strip().toLowerCase(Locale.ROOT), f));
        return List.copyOf(newest.values());
    }

    /** The meaningful words of a text, reduced so that different forms of a word compare equal. */
    private static Set<String> words(String text) {
        String plain = text.toLowerCase(Locale.ROOT).replace("'s", "").replaceAll("[^a-z]+", " ").strip();
        for (var phrase : PHRASES.entrySet()) {
            plain = plain.replace(phrase.getKey(), phrase.getValue());
        }
        Set<String> words = new LinkedHashSet<>();
        for (String word : plain.split(" ")) {
            if (word.endsWith("s") && SYNONYMS.containsKey(word.substring(0, word.length() - 1))) {
                word = word.substring(0, word.length() - 1);
            }
            if (word.length() > 1 && !STOPWORDS.contains(word)) {
                words.add(stem(SYNONYMS.getOrDefault(word, word)));
            }
        }
        return words;
    }

    /** Cut common endings so 'rescheduled', 'rescheduling' and 'reschedule' meet. */
    private static String stem(String word) {
        for (String suffix : SUFFIXES) {
            if (word.endsWith(suffix) && word.length() - suffix.length() >= 4 && !word.endsWith("ss")) {
                return word.substring(0, word.length() - suffix.length());
            }
        }
        return word;
    }
}
