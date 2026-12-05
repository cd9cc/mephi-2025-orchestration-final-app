package ru.mephi.sentiment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FallbackLexiconTest {

    private final FallbackLexicon lexicon = new FallbackLexicon();

    @Test
    void detectsPositiveRussianText() {
        FallbackLexicon.Result result = lexicon.analyze("Отличный сервис, всё быстро и очень удобно!");
        assertThat(result.sentiment()).isEqualTo("positive");
        assertThat(result.confidence()).isBetween(0.5, 0.95);
        assertThat(result.score()).isPositive();
    }

    @Test
    void detectsNegativeRussianText() {
        FallbackLexicon.Result result = lexicon.analyze("Ужасное качество: товар сломался, деньги потрачены зря.");
        assertThat(result.sentiment()).isEqualTo("negative");
        assertThat(result.score()).isNegative();
    }

    @Test
    void detectsNeutralRussianText() {
        FallbackLexicon.Result result = lexicon.analyze("Посылка пришла во вторник, курьер оставил её у двери.");
        assertThat(result.sentiment()).isEqualTo("neutral");
        assertThat(result.score()).isZero();
    }

    @Test
    void handlesRussianNegation() {
        assertThat(lexicon.analyze("Сервис не хороший, всё сломалось.").sentiment())
                .isEqualTo("negative");
        assertThat(lexicon.analyze("Не плохо, даже хорошо.").sentiment())
                .isEqualTo("positive");
    }

    @Test
    void detectsPositiveEnglishText() {
        assertThat(lexicon.analyze("The support team was amazing and solved my problem in five minutes.")
                .sentiment()).isEqualTo("positive");
    }

    @Test
    void detectsNegativeEnglishText() {
        assertThat(lexicon.analyze("The app keeps crashing and the interface is slow and buggy.")
                .sentiment()).isEqualTo("negative");
    }

    @Test
    void detectsNeutralEnglishText() {
        assertThat(lexicon.analyze("The package arrived on Tuesday.").sentiment())
                .isEqualTo("neutral");
    }

    @Test
    void handlesEnglishNegation() {
        assertThat(lexicon.analyze("It was not good at all.").sentiment()).isEqualTo("negative");
    }

    @Test
    void emptyTextIsNeutral() {
        assertThat(lexicon.analyze("").sentiment()).isEqualTo("neutral");
    }
}
