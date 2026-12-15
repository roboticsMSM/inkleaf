package com.inkleaf.notes;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The drawer on the right: page thumbnails, bookmarks and the outline. */
final class PagesPanel extends LinearLayout {
    private static final String[] TABS = {"Pages", "Marked", "Outline"};
    private final Activity activity;
    private final InkView ink;
    private final PdfPages sheets;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final LinearLayout tabs;
    private final ListView list;
    private final List<Integer> shown = new ArrayList<>();
    private int tab;
    /** The page whose menu is open, or -1; it is ringed in white. */
    private int menuPage = -1;
    /** Asked to put a picture on a page of its own at this place; the editor does the choosing. */
    java.util.function.IntConsumer pictureAt;
    /** Bumped when pages or ink change, so that old thumbnails are not reused. */
    private int version;

    private final android.util.LruCache<String, Bitmap> thumbs = new android.util.LruCache<>(30);

    PagesPanel(Activity activity, InkView ink, File folder) {
        super(activity);
        this.activity = activity;
        this.ink = ink;
        sheets = new PdfPages(folder, 400, () -> { });
        setOrientation(VERTICAL);
        setBackgroundColor(0xFF222326);
        setElevation(dp(10));
        setClickable(true);
        setVisibility(GONE);
        tabs = new LinearLayout(activity);
        addView(tabs, new LayoutParams(-1, dp(40)));
        list = new ListView(activity);
        list.setDivider(null);
        list.setAdapter(adapter);
        addView(list, new LayoutParams(-1, 0, 1));
        LinearLayout add = new LinearLayout(activity);
        add.setOrientation(VERTICAL);
        add.setGravity(Gravity.CENTER);
        TextView plus = Ui.text(activity, "+  Add page", 14, Ui.BLUE, true);
        plus.setGravity(Gravity.CENTER);
        add.addView(plus);
        TextView hint = Ui.text(activity, "hold for a picture", 10, Ui.DIM, false);
        hint.setGravity(Gravity.CENTER);
        add.addView(hint);
        add.setOnClickListener(v -> ink.addPage(ink.currentPage() + 1));
        add.setOnLongClickListener(v -> {
            kindOfPage(v, ink.currentPage() + 1);
            return true;
        });
        Ui.pressable(add);
        addView(add, new LayoutParams(-1, dp(52)));
    }

    /** Blank or picture: the choice behind the Add page button's long press. */
    private void kindOfPage(View anchor, int at) {
        Popover popover = Popover.showBeside(activity, this, anchor, 230);
        row(popover, popover.panel, "Blank page", Ui.TEXT, () -> ink.addPage(at));
        row(popover, popover.panel, "Page from a picture", Ui.TEXT, () -> {
            if (pictureAt != null) pictureAt.accept(at);
        });
    }

    /** Called when the page in hand changes: the thumbnail ringed in blue moves with it. */
    void lookAt() {
        if (showing()) adapter.notifyDataSetChanged();
    }

    private int dp(float v) {
        return Ui.dp(activity, v);
    }

    boolean showing() {
        return getVisibility() == VISIBLE;
    }

    void toggle() {
        if (showing()) {
            animate().translationX(dp(190)).setDuration(180).setInterpolator(null)
                    .withEndAction(() -> setVisibility(GONE)).start();
            return;
        }
        setVisibility(VISIBLE);
        setTranslationX(dp(190));
        animate().translationX(0).setDuration(460).setInterpolator(Ui.SPRING).withEndAction(null).start();
        refresh();
        list.setSelection(Math.max(0, shown.indexOf(ink.currentPage())));
    }

    void refresh() {
        if (!showing()) return;
        version++;
        tabs.removeAllViews();
        for (int i = 0; i < TABS.length; i++) {
            final int at = i;
            TextView t = Ui.text(activity, TABS[i], 13, i == tab ? Ui.TEXT : Ui.DIM, i == tab);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> {
                tab = at;
                refresh();
            });
            tabs.addView(t, new LayoutParams(0, -1, 1));
        }
        shown.clear();
        for (int i = 0; i < ink.book.pages.size(); i++) {
            Book.Page p = ink.book.pages.get(i);
            if (tab == 0 || tab == 1 && p.mark || tab == 2 && !p.outline.isEmpty()) shown.add(i);
        }
        adapter.notifyDataSetChanged();
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int position, View old, ViewGroup parent) {
            final int page = shown.get(position);
            Book.Page p = ink.book.pages.get(page);
            final boolean here = page == ink.currentPage();
            LinearLayout cell = new LinearLayout(activity);
            cell.setOrientation(VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(0, dp(8), 0, 0);
            if (tab != 2) {
                FrameLayout frame = new FrameLayout(activity);
                ImageView picture = new ImageView(activity);
                picture.setBackgroundColor(ink.book.paper);
                frame.addView(picture, new FrameLayout.LayoutParams(-1, -1));
                if (p.mark) frame.addView(new Ribbon(activity), new FrameLayout.LayoutParams(dp(16), dp(26),
                        Gravity.TOP | Gravity.END));
                if (here || page == menuPage) {
                    frame.addView(new Ring(activity, here, page == menuPage), new FrameLayout.LayoutParams(-1, -1));
                }
                cell.addView(frame, new LayoutParams(dp(118), dp(175)));
                load(picture, page);
                TextView count = Ui.text(activity, String.valueOf(page + 1), here ? 13 : 12, here ? Ui.BLUE : Ui.DIM,
                        here);
                count.setGravity(Gravity.CENTER);
                cell.addView(count, new LayoutParams(-1, -2));
            } else {
                TextView name = Ui.text(activity, p.outline, 14, here ? Ui.BLUE : Ui.TEXT, here);
                name.setPadding(dp(14), dp(6), dp(14), 0);
                cell.addView(name, new LayoutParams(-1, -2));
                TextView number = Ui.text(activity, "Page " + (page + 1), 11, Ui.DIM, false);
                number.setPadding(dp(14), 0, dp(14), dp(6));
                cell.addView(number, new LayoutParams(-1, -2));
            }
            cell.setOnClickListener(v -> ink.showPage(page));
            cell.setOnLongClickListener(v -> {
                menu(v, page);
                return true;
            });
            return cell;
        }
    };

    private void load(ImageView into, final int page) {
        final String key = page + "/" + version;
        Bitmap ready = thumbs.get(key);
        if (ready != null) {
            into.setImageBitmap(ready);
            return;
        }
        final Book book = new Book();
        book.paper = ink.book.paper;
        book.template = ink.book.template;
        book.folder = ink.book.folder;
        for (Book.Page p : ink.book.pages) book.pages.add(p.copy());
        final List<Stroke> strokes = new ArrayList<>(ink.history.strokes);
        worker.execute(() -> {
            int w = dp(118), h = dp(175);
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(b);
            c.scale(w / Book.PAGE_W, h / Book.PAGE_H);
            Book.Page p = book.pages.get(page);
            Bitmap pdf = p.pdf.isEmpty() ? null : sheets.make(p.pdf, p.pdfPage, 400);
            new PageArt().draw(c, book, page, strokes, pdf);
            into.post(() -> {
                thumbs.put(key, b);
                into.setImageBitmap(b);
            });
        });
    }

    /** The page menu: to the left of the drawer, in a list that scrolls when the screen is short. */
    private void menu(View anchor, int page) {
        Popover popover = Popover.showBeside(activity, this, anchor, 230);
        Book.Page p = ink.book.pages.get(page);
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(VERTICAL);
        row(popover, rows, "Add page before", Ui.TEXT, () -> ink.addPage(page));
        row(popover, rows, "Add page after", Ui.TEXT, () -> ink.addPage(page + 1));
        row(popover, rows, "Add picture page after", Ui.TEXT, () -> {
            if (pictureAt != null) pictureAt.accept(page + 1);
        });
        row(popover, rows, "Duplicate", Ui.TEXT, () -> ink.duplicatePage(page));
        if (page > 0) row(popover, rows, "Move up", Ui.TEXT, () -> ink.swapPages(page, page - 1));
        if (page < ink.book.pages.size() - 1) row(popover, rows, "Move down", Ui.TEXT, () -> ink.swapPages(page, page + 1));
        row(popover, rows, p.mark ? "Remove bookmark" : "Bookmark", Ui.TEXT, () -> {
            p.mark = !p.mark;
            ink.pagesChanged();
        });
        row(popover, rows, p.outline.isEmpty() ? "Add to outline" : "Edit outline title", Ui.TEXT,
                () -> Dialogs.ask(activity, "Outline title", p.outline.isEmpty() ? "Page " + (page + 1) : p.outline,
                        "Save", title -> {
                            p.outline = title;
                            ink.pagesChanged();
                        }));
        if (!p.outline.isEmpty()) row(popover, rows, "Remove from outline", Ui.TEXT, () -> {
            p.outline = "";
            ink.pagesChanged();
        });
        row(popover, rows, "Delete page", Ui.DANGER, () -> {
            ink.removePage(page);
            android.widget.Toast.makeText(activity, "Page deleted. Undo brings it back.",
                    android.widget.Toast.LENGTH_SHORT).show();
        });
        // As tall as the rows, but never more than the screen leaves: the rest scrolls.
        int room = activity.findViewById(android.R.id.content).getHeight() - dp(24 + 20);
        android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.addView(rows);
        popover.panel.addView(scroll, new LayoutParams(-1, Math.min(rows.getChildCount() * dp(40), room)));
        menuPage = page;
        popover.onClose = () -> {
            menuPage = -1;
            postDelayed(adapter::notifyDataSetChanged, 160);
        };
        postDelayed(adapter::notifyDataSetChanged, 160);
    }

    private void row(Popover popover, ViewGroup into, String label, int color, Runnable action) {
        TextView t = Ui.text(activity, label, 15, color, false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(10), 0, dp(10), 0);
        t.setOnClickListener(v -> {
            popover.close();
            action.run();
        });
        Ui.pressable(t);
        into.addView(t, new LayoutParams(-1, dp(40)));
    }

    /** Drops the page thumbnails; they are made again when the panel is next looked at. */
    void forget() {
        thumbs.evictAll();
    }

    void release() {
        worker.shutdown();
        sheets.close();
    }

    /** The outline round a thumbnail: blue for the page in hand, white while its menu is open. */
    private static final class Ring extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean here, menu;

        Ring(Context c, boolean here, boolean menu) {
            super(c);
            this.here = here;
            this.menu = menu;
            paint.setStyle(Paint.Style.STROKE);
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            if (here) {
                paint.setColor(Ui.BLUE);
                paint.setStrokeWidth(3 * d);
                c.drawRect(1.5f * d, 1.5f * d, getWidth() - 1.5f * d, getHeight() - 1.5f * d, paint);
            }
            if (menu) {
                paint.setColor(0xFFFFFFFF);
                paint.setStrokeWidth(2 * d);
                float in = here ? 4.5f * d : 1 * d;
                c.drawRect(in, in, getWidth() - in, getHeight() - in, paint);
            }
        }
    }

    /** The bookmark's ribbon on a thumbnail. */
    private static final class Ribbon extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Ribbon(Context c) {
            super(c);
            paint.setColor(0xFFE5484D);
        }

        @Override
        protected void onDraw(Canvas c) {
            android.graphics.Path p = new android.graphics.Path();
            p.moveTo(0, 0);
            p.lineTo(getWidth() * 0.8f, 0);
            p.lineTo(getWidth() * 0.8f, getHeight());
            p.lineTo(getWidth() * 0.4f, getHeight() * 0.72f);
            p.lineTo(0, getHeight());
            p.close();
            c.drawPath(p, paint);
        }
    }
}
