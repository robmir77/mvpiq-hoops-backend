package com.mvpiq.service.ai;

import com.mvpiq.model.Exercise;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

public enum AiSkillFocus {
    DRIBBLING(Set.of("dribbling", "palleggio", "ball handling", "ball-handling")),
    SHOOTING(Set.of("shooting", "tiro")),
    PASSING(Set.of("passing", "passaggio")),
    FINISHING(Set.of("finishing", "conclusioni", "layup")),
    DEFENSE(Set.of("defense", "defence", "difesa")),
    POSITIONING(Set.of("positioning", "posizionamento")),
    GAME_IQ(Set.of("game iq", "game-iq", "letture", "visione", "decision making")),
    ATHLETICISM(Set.of("athleticism", "atletismo", "conditioning", "condizionamento")),
    FOOTWORK(Set.of("footwork", "lavoro di piedi"));

    private final Set<String> categoryAliases;

    AiSkillFocus(Set<String> categoryAliases) {
        this.categoryAliases = categoryAliases;
    }

    public static boolean matches(String focus, Exercise exercise) {
        if (focus == null || exercise == null || exercise.getCategory() == null) return false;
        final AiSkillFocus selected;
        try {
            selected = AiSkillFocus.valueOf(focus);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        String category = normalize(exercise.getCategory());
        return selected.categoryAliases.stream()
                .map(AiSkillFocus::normalize)
                .anyMatch(alias -> category.equals(alias) || category.contains(alias));
    }

    private static String normalize(String value) {
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return decomposed.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
