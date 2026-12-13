package com.inkleaf.notes;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** A flashcard: a front and a back, kept in the notebook's cards.txt. */
final class Card {
    final String front, back;

    Card(String front, String back) {
        this.front = front;
        this.back = back;
    }

    static List<Card> read(File folder) throws IOException {
        List<Card> out = new ArrayList<>();
        File f = new File(folder, "cards.txt");
        if (!f.exists()) return out;
        for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
            int tab = line.indexOf('\t');
            if (tab >= 0) out.add(new Card(open(line.substring(0, tab)), open(line.substring(tab + 1))));
        }
        return out;
    }

    static void write(File folder, List<Card> cards) throws IOException {
        StringBuilder all = new StringBuilder();
        for (Card c : cards) all.append(shut(c.front)).append('\t').append(shut(c.back)).append('\n');
        File part = new File(folder, "cards.txt.part");
        Files.write(part.toPath(), all.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(part.toPath(), new File(folder, "cards.txt").toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static String shut(String s) {
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\r", "").replace("\n", "\\n");
    }

    private static String open(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                out.append(next == 't' ? '\t' : next == 'n' ? '\n' : next);
            } else out.append(c);
        }
        return out.toString();
    }
}
