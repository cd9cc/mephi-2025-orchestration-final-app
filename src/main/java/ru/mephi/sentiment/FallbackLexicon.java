package ru.mephi.sentiment;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Dictionary-based sentiment heuristic. It is intentionally simple and
 * CPU-bound: it is used as an LLM fallback and as the {@code engine=local} path
 * that lets us generate CPU load for the HPA demonstration.
 *
 * <p>Markers are prefixes, so Russian inflections are matched
 * ({@code хорош} matches {@code хороший}, {@code хорошая}, {@code хорошо}).
 * A negation word ({@code не}, {@code ни}, {@code not}, ...) within two tokens
 * before a marker flips its polarity.</p>
 */
@Component
public class FallbackLexicon {

    private static final Pattern NON_LETTERS = Pattern.compile("[^\\p{L}]+");

    private static final Set<String> NEGATIONS = Set.of(
            "не", "ни", "нельзя", "без",
            "not", "no", "never", "dont", "don't", "didnt", "didn't", "isnt", "isn't", "wasnt", "wasn't");

    /** Russian and English positive prefixes. */
    private static final String[] POSITIVE = {
            "хорош", "отличн", "прекрасн", "супер", "класс", "любл", "любим", "нравит", "рад",
            "счастлив", "довол", "рекоменд", "великолепн", "замечательн", "лучш", "приятн",
            "восторг", "полезн", "удобн", "быстр", "качествен", "надежн", "неплох", "шикарн",
            "great", "good", "excellent", "amazing", "awesome", "love", "like", "happy",
            "best", "wonderful", "fantastic", "nice", "recommend", "perfect", "enjoy",
            "helpful", "fast", "reliable", "brilliant", "delight"
    };

    /** Russian and English negative prefixes. */
    private static final String[] NEGATIVE = {
            "плох", "ужасн", "отврат", "ненави", "скучн", "разочаров", "груст", "зл",
            "проблем", "баг", "сломан", "кошмар", "мерзк", "противн", "устал", "нехорош",
            "дорог", "медленн", "неудобн", "бесполезн", "обман", "ошибк", "провал", "шумн",
            "bad", "terrible", "awful", "hate", "worst", "boring", "sad", "angry",
            "broken", "bug", "poor", "disappoint", "disgusting", "sucks", "useless",
            "slow", "expensive", "noisy", "fail", "crash", "scam", "waste"
    };

    /**
     * Analyses {@code text} and returns a sentiment label with a confidence.
     */
    public Result analyze(String text) {
        String normalized = text == null ? "" : text.toLowerCase(Locale.ROOT);
        String[] tokens = NON_LETTERS.split(normalized);

        int score = 0;
        int matches = 0;
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            if (token.isEmpty()) {
                continue;
            }
            int polarity = markerPolarity(token);
            if (polarity == 0) {
                continue;
            }
            boolean negated = isNegated(tokens, i);
            score += negated ? -polarity : polarity;
            matches++;
        }

        String sentiment;
        if (score > 0) {
            sentiment = "positive";
        } else if (score < 0) {
            sentiment = "negative";
        } else {
            sentiment = "neutral";
        }

        double confidence;
        if (score == 0) {
            confidence = matches == 0 ? 0.4 : 0.5;
        } else {
            confidence = Math.min(0.95, 0.55 + 0.1 * Math.abs(score));
        }
        return new Result(sentiment, confidence, score, matches);
    }

    private static int markerPolarity(String token) {
        if (matches(token, POSITIVE)) {
            return 1;
        }
        if (matches(token, NEGATIVE)) {
            return -1;
        }
        return 0;
    }

    private static boolean matches(String token, String[] markers) {
        for (String marker : markers) {
            if (token.startsWith(marker)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNegated(String[] tokens, int index) {
        int from = Math.max(0, index - 2);
        for (int i = from; i < index; i++) {
            if (NEGATIONS.contains(tokens[i])) {
                return true;
            }
        }
        return false;
    }

    /**
     * Result of the lexicon analysis.
     *
     * @param sentiment  {@code positive}, {@code negative} or {@code neutral}
     * @param confidence heuristic confidence in the range 0..1
     * @param score      sum of polarity weights (negations already applied)
     * @param matches    number of matched markers
     */
    public record Result(String sentiment, double confidence, int score, int matches) {
    }
}
