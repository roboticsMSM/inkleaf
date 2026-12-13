package com.inkleaf.notes;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The study tools' screens: the tape quiz, flashcards and the list of highlights. */
final class Revise {
    private Revise() {
    }

    private static void say(Activity a, String words) {
        Toast.makeText(a, words, Toast.LENGTH_LONG).show();
    }

    private static TextView button(Activity a, String label, int color, Runnable tapped) {
        TextView t = Ui.text(a, label, 15, color, true);
        t.setPadding(Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12));
        Ui.pressable(t);
        t.setOnClickListener(v -> tapped.run());
        return t;
    }

    // ---- Tape quiz ----

    /** Covers every strip, then asks them one at a time from a bar at the bottom of {@code pane}. */
    static void quiz(Activity a, FrameLayout pane, InkView ink) {
        List<Stroke> tapes = Study.inOrder(ink.history.strokes, Stroke.TAPE);
        List<List<Stroke>> questions = Study.questions(ink.history.strokes);
        if (tapes.isEmpty()) {
            say(a, "Cover some answers with tape first");
            return;
        }
        View old = pane.findViewWithTag("quiz");
        if (old != null) pane.removeView(old);
        Study.Round<List<Stroke>> round = new Study.Round<>(questions);
        // How each strip was, to put back at the end.
        Map<Stroke, Integer> before = new HashMap<>();
        for (Stroke s : tapes) {
            before.put(s, s.color);
            ink.peek(s, false);
        }
        LinearLayout bar = new LinearLayout(a);
        bar.setTag("quiz");
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable glass = Ui.round(0xF7222326, Ui.dp(a, 26));
        glass.setStroke(Ui.dp(a, 1), 0x26FFFFFF);
        bar.setBackground(glass);
        bar.setElevation(Ui.dp(a, 12));
        bar.setPadding(Ui.dp(a, 18), 0, Ui.dp(a, 8), 0);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, Ui.dp(a, 52),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.bottomMargin = Ui.dp(a, 18);
        pane.addView(bar, p);
        Runnable stop = () -> {
            for (Stroke s : tapes) ink.recolor(s, before.get(s));
            ink.spot(null);
            pane.removeView(bar);
        };
        Runnable[] ask = new Runnable[1];
        ask[0] = () -> {
            bar.removeAllViews();
            List<Stroke> now = round.current();
            TextView where = Ui.text(a, "", 15, Ui.TEXT, false);
            where.setPadding(0, 0, Ui.dp(a, 8), 0);
            bar.addView(where);
            if (now == null) {
                ink.spot(null);
                int missed = round.missed();
                where.setText(missed == 0 ? "All " + round.size() + " known"
                        : missed + " of " + round.size() + " missed");
                if (missed > 0) {
                    bar.addView(button(a, "Ask the missed again", Ui.BLUE, () -> {
                        round.again();
                        for (Stroke s : tapes) ink.peek(s, false);
                        ask[0].run();
                    }));
                }
                bar.addView(button(a, "Done", Ui.DIM, stop));
                return;
            }
            where.setText(round.number() + " of " + round.size());
            ink.spot(now);
            bar.addView(button(a, "Show", Ui.BLUE, () -> {
                for (Stroke s : now) ink.peek(s, true);
            }));
            bar.addView(button(a, "Knew it", 0xFF4CC38A, () -> {
                round.mark(true);
                ask[0].run();
            }));
            bar.addView(button(a, "Missed", Ui.DANGER, () -> {
                for (Stroke s : now) ink.peek(s, false);
                round.mark(false);
                ask[0].run();
            }));
            bar.addView(button(a, "Stop", Ui.DIM, stop));
        };
        ask[0].run();
    }

    // ---- Flashcards ----

    static void cards(Activity a, File folder) {
        List<Card> cards;
        try {
            cards = Card.read(folder);
        } catch (IOException ex) {
            say(a, "The cards could not be read");
            return;
        }
        Popover p = Popover.show(a, null, 440);
        p.panel.setPadding(Ui.dp(a, 22), Ui.dp(a, 18), Ui.dp(a, 22), Ui.dp(a, 14));
        p.panel.addView(Ui.text(a, "Flashcards", 19, Ui.TEXT, true));
        TextView count = Ui.text(a, cards.size() + (cards.size() == 1 ? " card" : " cards"), 14, Ui.DIM, false);
        count.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 8));
        p.panel.addView(count);
        if (!cards.isEmpty()) {
            p.panel.addView(button(a, "Review", Ui.BLUE, () -> review(a, folder, new Study.Round<>(cards), false)));
        }
        p.panel.addView(button(a, "Add a card", Ui.BLUE, () -> Dialogs.ask(a, "Front (the question)", "", "Next",
                front -> Dialogs.ask(a, "Back (the answer)", "", "Add card", back -> {
                    cards.add(new Card(front, back));
                    keep(a, folder, cards);
                    cards(a, folder);
                }))));
    }

    private static void keep(Activity a, File folder, List<Card> cards) {
        try {
            Card.write(folder, cards);
        } catch (IOException ex) {
            say(a, "The cards could not be saved");
        }
    }

    private static void review(Activity a, File folder, Study.Round<Card> round, boolean turned) {
        Popover p = Popover.show(a, null, 560);
        p.panel.setPadding(Ui.dp(a, 24), Ui.dp(a, 18), Ui.dp(a, 24), Ui.dp(a, 14));
        Card card = round.current();
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.END);
        if (card == null) {
            p.panel.addView(Ui.text(a, round.missed() == 0 ? "All " + round.size() + " known"
                    : round.missed() + " of " + round.size() + " missed", 19, Ui.TEXT, true));
            if (round.missed() > 0) {
                row.addView(button(a, "Review the missed", Ui.BLUE, () -> {
                    round.again();
                    review(a, folder, round, false);
                }));
            }
            row.addView(button(a, "Done", Ui.DIM, p::close));
            p.panel.addView(row);
            return;
        }
        p.panel.addView(Ui.text(a, round.number() + " of " + round.size(), 13, Ui.DIM, false));
        ScrollView scroll = new ScrollView(a);
        TextView face = Ui.text(a, turned ? card.back : card.front, 24, turned ? 0xFF9FE0C0 : Ui.TEXT, false);
        face.setGravity(Gravity.CENTER);
        face.setPadding(0, Ui.dp(a, 24), 0, Ui.dp(a, 24));
        scroll.addView(face);
        p.panel.addView(scroll, new LinearLayout.LayoutParams(-1, Ui.dp(a, 180)));
        row.addView(button(a, "Delete card", Ui.DIM, () -> {
            try {
                List<Card> all = Card.read(folder);
                for (int i = 0; i < all.size(); i++) {
                    if (all.get(i).front.equals(card.front) && all.get(i).back.equals(card.back)) {
                        all.remove(i);
                        break;
                    }
                }
                keep(a, folder, all);
                p.close();
                cards(a, folder);
            } catch (IOException ex) {
                say(a, "The cards could not be read");
            }
        }));
        row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        if (!turned) {
            row.addView(button(a, "Show answer", Ui.BLUE, () -> review(a, folder, round, true)));
        } else {
            row.addView(button(a, "Missed", Ui.DANGER, () -> {
                round.mark(false);
                review(a, folder, round, false);
            }));
            row.addView(button(a, "Knew it", 0xFF4CC38A, () -> {
                round.mark(true);
                review(a, folder, round, false);
            }));
        }
        p.panel.addView(row);
    }

    // ---- Everything highlighted ----

    static void highlights(Activity a, File folder, InkView ink) {
        List<float[]> marks = Study.highlights(ink.history.strokes);
        if (marks.isEmpty()) {
            say(a, "Nothing is highlighted in this notebook");
            return;
        }
        Popover p = Popover.show(a, null, 560);
        p.panel.setPadding(Ui.dp(a, 18), Ui.dp(a, 14), Ui.dp(a, 18), Ui.dp(a, 10));
        p.panel.addView(Ui.text(a, "Highlights (" + marks.size() + ")", 19, Ui.TEXT, true));
        ScrollView scroll = new ScrollView(a);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        p.panel.addView(scroll, new LinearLayout.LayoutParams(-1,
                Math.min(Ui.dp(a, 360), a.getResources().getDisplayMetrics().heightPixels * 2 / 3)));
        List<ImageView> pictures = new ArrayList<>();
        for (float[] box : marks) {
            int page = (int) (Math.max(0, box[1]) / Book.PAGE_H);
            TextView where = Ui.text(a, "Page " + (page + 1), 12, Ui.DIM, false);
            where.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 3));
            list.addView(where);
            ImageView picture = new ImageView(a);
            picture.setBackgroundColor(0xFFFFFFFF);
            picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
            picture.setAdjustViewBounds(true);
            picture.setMaxHeight(Ui.dp(a, 90));
            picture.setMinimumHeight(Ui.dp(a, 30));
            Ui.pressable(picture);
            picture.setOnClickListener(v -> {
                p.close();
                ink.showPlace(box[1]);
            });
            list.addView(picture, new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT));
            pictures.add(picture);
        }
        // The crops are drawn off the screen's thread, from the notebook as it is saved.
        Handler main = new Handler(Looper.getMainLooper());
        ink.afterSaved(() -> {
            try {
                Book book = Book.read(folder);
                List<Stroke> strokes = Library.readInk(new File(folder, "ink.txt"));
                PageArt art = new PageArt();
                PdfPages sheets = new PdfPages(folder, 1200, () -> { });
                try {
                    for (int i = 0; i < marks.size() && i < 150; i++) {
                        float[] box = marks.get(i);
                        int page = Math.min(book.pages.size() - 1, (int) (Math.max(0, box[1]) / Book.PAGE_H));
                        // The whole width of the line, so the highlight is read with its sentence.
                        float left = 40, top = box[1] - page * Book.PAGE_H - 14, wide = Book.PAGE_W - 80;
                        float high = box[3] - box[1] + 28;
                        Bitmap crop = Bitmap.createBitmap((int) wide, (int) Math.max(1, high), Bitmap.Config.RGB_565);
                        Canvas c = new Canvas(crop);
                        c.translate(-left, -top);
                        Book.Page pg = book.pages.get(page);
                        Bitmap under = pg.pdf.isEmpty() ? null : sheets.make(pg.pdf, pg.pdfPage, 1200);
                        art.draw(c, book, page, strokes, under);
                        ImageView into = pictures.get(i);
                        main.post(() -> into.setImageBitmap(crop));
                    }
                } finally {
                    sheets.close();
                }
            } catch (IOException | RuntimeException | OutOfMemoryError ex) {
                android.util.Log.e("Inkleaf", "highlights failed", ex);
            }
        });
    }
}
