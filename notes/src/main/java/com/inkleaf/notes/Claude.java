package com.inkleaf.notes;

import java.util.Locale;

/** What a question to Claude costs, and the choices offered. Plain Java, so it can be tested. */
final class Claude {
    static final class Model {
        final String id, name;
        /** US dollars per million tokens. */
        final double in, out;

        Model(String id, String name, double in, double out) {
            this.id = id;
            this.name = name;
            this.in = in;
            this.out = out;
        }
    }

    /** Prices as published in late 2026; the Console shows what was really billed. */
    static final Model[] MODELS = {
            new Model("claude-sonnet-5-5", "Sonnet 5.5", 2, 10),
            new Model("claude-haiku-5-5", "Haiku 5.5 (cheapest)", 0.10, 0.50),
            new Model("claude-opus-5-5", "Opus 5.5 (strongest)", 4, 20),
    };

    static final String[] TASKS = {"Summarise this page", "Make short notes", "Check for mistakes",
            "Explain it simply", "Quiz me on it", "Type out my handwriting"};

    private static final String[] WORDS = {
            "Summarise this page of notes in a few short bullet points.",
            "Turn this page into short, well ordered revision notes.",
            "Check this page for factual mistakes. List each one with a short reason and the correction. "
                    + "If something cannot be read with certainty, say so instead of guessing.",
            "Explain what is on this page in simple words.",
            "Ask me five questions on this page, then give the answers below them.",
            "Type out the handwriting on this page as plain text, keeping its lines and headings. "
                    + "Mark any word you are unsure of with a question mark."};

    static String prompt(int task) {
        return WORDS[task];
    }

    static final String SYSTEM = "You are helping someone with a page from their handwritten notebook. "
            + "Answer in plain text without Markdown tables or heading marks; use short lines and simple bullets.";

    /** The model with this id, or the one chosen at first. A longer id (with a date) is the same model. */
    static Model model(String id) {
        for (Model m : MODELS) if (id != null && id.startsWith(m.id)) return m;
        return MODELS[0];
    }

    static double dollars(Model m, long in, long out) {
        // Haiku charges five times as much for a very long question.
        double rate = m.id.equals("claude-haiku-5-5") && in > 100_000 ? 5 : 1;
        return rate * (in * m.in + out * m.out) / 1_000_000;
    }

    /** About what a question on one page will cost: a picture of this size and a page or so of answer. */
    static double guess(Model m, int width, int height) {
        return dollars(m, width * (long) height / 750 + 200, 1500);
    }

    static String money(double dollars) {
        if (dollars > 0 && dollars < 0.01) return "under 1 US cent";
        return dollars < 1 ? String.format(Locale.US, "%.1f US cents", dollars * 100)
                : String.format(Locale.US, "$%.2f", dollars);
    }

    /** The running total starts again when the month does. */
    static double spent(String savedMonth, double saved, String month) {
        return month.equals(savedMonth) ? saved : 0;
    }
}
