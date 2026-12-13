package com.inkleaf.notes;

/**
 * A tappable link to a page, of this notebook or another: a stroke of tool {@code LINK} whose two
 * points are its box and whose payload is "notebook folder's name \t page \t words".
 */
final class Link {
    final String book;
    final int page;
    final String label;

    private Link(String book, int page, String label) {
        this.book = book;
        this.page = page;
        this.label = label;
    }

    static Link of(String payload) {
        String[] v = payload.split("\t", 3);
        if (v.length < 3) return new Link("", 0, payload);
        int page;
        try {
            page = Math.max(0, Integer.parseInt(v[1]));
        } catch (NumberFormatException damaged) {
            page = 0;
        }
        return new Link(v[0], page, v[2]);
    }

    static Stroke stroke(String book, int page, String label, float x, float y) {
        String words = label.replace('\t', ' ').replace('\n', ' ').trim();
        if (words.length() > 60) words = words.substring(0, 59) + "…";
        Stroke s = new Stroke();
        s.tool = Stroke.LINK;
        s.color = 0xFF2F6BD8;
        s.payload = book + "\t" + page + "\t" + words;
        float width = Math.min(Book.PAGE_W - 40, 90 + words.length() * 17);
        float left = Math.max(0, Math.min(x, Book.PAGE_W - width));
        s.add(left, y, 0);
        s.add(left + width, y + 56, 0);
        return s;
    }
}
