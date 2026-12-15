package com.inkleaf.notes;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** A notebook: the writing surface under a slim dark toolbar. */
public final class EditorActivity extends Activity {
    /** The toolbar's tools. The first five draw; each has kinds that keep their own settings. */
    private static final int PEN = 0, PENCIL = 1, HIGHLIGHT = 2, SHAPE = 3, TAPE = 4, ERASE = 5, POINT = 6, LASSO = 7, TEXT = 8;
    private static final int[][] KINDS = {
            {Stroke.BALL, Stroke.FOUNTAIN, Stroke.FELT, Stroke.BRUSH},
            {Stroke.HB, Stroke.TWO_B},
            {Stroke.MARKER, Stroke.HIGHLIGHTER}, {Stroke.SHAPE}, {Stroke.TAPE}};
    private static final String[][] NAMES = {
            {"Ball pen", "Fountain pen", "Felt tip pen", "Brush pen"}, {"HB pencil", "2B pencil"},
            {"Marker", "Highlighter"}, {"Shapes"}, {"Tape"}};
    /** The colours each group's menu starts with; picking from the wheel pushes the oldest out. */
    private static final int[][] FIRST_COLORS = {
            {Stroke.NAVY, 0xFF111111, 0xFF1565C0, 0xFFC62828, 0xFF2E7D32, 0xFF7B1FA2},
            {0xFF3A3A42, 0xFF111111, 0xFF77777F, Stroke.NAVY, 0xFF5D4037, 0xFFC62828},
            {0xFFFFE54A, 0xFF7CE38B, 0xFFFF8AC4, 0xFF7CC8FF, 0xFFFFB357, 0xFFC7A6FF},
            {Stroke.NAVY, 0xFF111111, 0xFF1565C0, 0xFFC62828, 0xFF2E7D32, 0xFF7B1FA2},
            {0xFFF2C94C, 0xFF9AD0F5, 0xFFF5A8C0, 0xFFB7DFA8, 0xFFCBB7F6, 0xFFFFB38A}};
    /** The pen's list keeps the name it had before there were other groups. */
    private static final String[] RECENT = {"recent", "recentPencil", "recentHighlight", "recentShape", "recentTape"};
    /** The length of one bond in the chemistry shapes, in page units. */
    private static final float BOND = 62;
    private static final int[] LASERS = {0xFFFF2D55, 0xFFFFD60A, 0xFF30D158};
    private static final float THINNEST = 0.4f, THICKEST = 2.5f, SMALLEST = 8, LARGEST = 60, FAINTEST = 0.1f;

    /** The page in hand: the focused pane's. {@code panel}, {@code choice} and {@code folder} go with it. */
    private InkView ink;
    private SharedPreferences prefs;
    /** One notebook's page view and what floats over it. Each tab keeps its own, and so its own undo. */
    private final class Pane extends FrameLayout {
        final File folder;
        final InkView ink;
        final PagesPanel panel;
        final LinearLayout choice;

        Pane(File folder, InkView ink, PagesPanel panel, LinearLayout choice) {
            super(EditorActivity.this);
            this.folder = folder;
            this.ink = ink;
            this.panel = panel;
            this.choice = choice;
        }

        @Override
        public boolean onInterceptTouchEvent(android.view.MotionEvent e) {
            // The pane touched takes the toolbar, but not from a hand resting beside the pen.
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN && focused != this
                    && (e.getToolType(0) == android.view.MotionEvent.TOOL_TYPE_STYLUS
                    || e.getTouchMajor() <= 20 && !focused.ink.penBusy())) focus(this);
            return false;
        }
    }

    private final java.util.Map<String, Pane> loaded = new java.util.HashMap<>();
    /** The notebooks open as tabs, in order. */
    private final List<String> tabs = new ArrayList<>();
    /** The left side and, when the screen is split, the right. */
    private final FrameLayout[] slots = new FrameLayout[2];
    private final Pane[] shown = new Pane[2];
    private Pane focused;
    private LinearLayout strip;
    private Library library;
    private Meta meta;
    private Ui.IconButton eraser, laser, lasso, tidy, words, stickers;
    private final Ui.IconButton[] drawing = new Ui.IconButton[5];
    /** What can be done with the lasso's choice; floats beside it. */
    private LinearLayout choice;
    private PagesPanel panel;
    private File folder;
    private Ui.IconButton mark;
    /** The quick choices for whatever tool is in hand. */
    private LinearLayout presets;
    private int mode = PEN;
    /** A colour chosen on the wheel and not yet added to the menu's colours. */
    private Integer picked;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (getSharedPreferences("library", MODE_PRIVATE).getBoolean("awake", true)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        String path = getIntent().getStringExtra("path");
        if (path == null) {
            finish();
            return;
        }
        library = new Library(getFilesDir());
        meta = new Meta(getFilesDir());
        Library.Item item = library.item(new File(path));
        folder = item.file;
        prefs = getSharedPreferences("pen", MODE_PRIVATE);
        restoreTabs(folder.getPath());

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(0xFF000000);
        top.setPadding(dp(6), 0, dp(10), 0);
        button(top, Ui.Icon.BACK).setOnClickListener(v -> finish());
        strip = new LinearLayout(this);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.HorizontalScrollView chips = new android.widget.HorizontalScrollView(this);
        chips.setHorizontalScrollBarEnabled(false);
        chips.setFillViewport(true);
        chips.addView(strip, new FrameLayout.LayoutParams(-2, -1));
        top.addView(chips, new LinearLayout.LayoutParams(0, -1, 1));
        final Ui.IconButton split = button(top, Ui.Icon.SPLIT);
        split.setOnClickListener(v -> {
            if (shown[1] != null) unsplit();
            else chooseNotebook(v, "Open beside", path2 -> splitWith(path2));
        });
        tidy = button(top, Ui.Icon.TIDY);
        mark = button(top, Ui.Icon.BOOKMARK);
        final Ui.IconButton paper = button(top, Ui.Icon.PAPER);
        final Ui.IconButton pages = button(top, Ui.Icon.PAGES);
        mark.setOnClickListener(v -> {
            Book.Page p = ink.book.pages.get(ink.currentPage());
            p.mark = !p.mark;
            android.widget.Toast.makeText(this, p.mark ? "Page bookmarked" : "Bookmark removed",
                    android.widget.Toast.LENGTH_SHORT).show();
            ink.pagesChanged();
            if (p.mark) {
                // It drops in from a little smaller, so the change is seen.
                mark.animate().cancel();
                mark.setScaleX(0.6f);
                mark.setScaleY(0.6f);
                mark.animate().scaleX(1).scaleY(1).setDuration(480).setInterpolator(Ui.SPRING).start();
            }
        });
        paper.setOnClickListener(this::paperMenu);
        pages.setOnClickListener(v -> panel.toggle());
        final Ui.IconButton more = button(top, Ui.Icon.MORE);
        more.setOnClickListener(v -> moreMenu(v, folder, library.item(folder).name));

        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER);
        tools.setBackgroundColor(Ui.TOOLBAR);
        button(tools, Ui.Icon.UNDO).setOnClickListener(v -> ink.undo());
        button(tools, Ui.Icon.REDO).setOnClickListener(v -> ink.redo());
        divider(tools);
        drawing[PEN] = button(tools, Ui.Icon.PEN);
        drawing[PENCIL] = button(tools, Ui.Icon.PENCIL);
        drawing[HIGHLIGHT] = button(tools, Ui.Icon.HIGHLIGHTER);
        drawing[TAPE] = button(tools, Ui.Icon.TAPE);
        eraser = button(tools, Ui.Icon.ERASER);
        lasso = button(tools, Ui.Icon.LASSO);
        words = button(tools, Ui.Icon.TEXTBOX);
        drawing[SHAPE] = button(tools, Ui.Icon.SHAPE);
        final Ui.IconButton image = button(tools, Ui.Icon.IMAGE);
        stickers = button(tools, Ui.Icon.STICKER);
        image.setOnClickListener(this::imageMenu);
        stickers.setOnClickListener(this::stickerMenu);
        laser = button(tools, Ui.Icon.LASER);
        divider(tools);
        presets = new LinearLayout(this);
        presets.setGravity(Gravity.CENTER_VERTICAL);
        // A fixed width, so the tools do not move when another tool shows fewer choices.
        tools.addView(presets, new LinearLayout.LayoutParams(dp(6 * 35 + 13), -1));

        // A first tap takes a tool up; tapping the tool in hand opens its menu.
        for (int group = PEN; group <= TAPE; group++) {
            final int g = group;
            drawing[g].setOnClickListener(v -> {
                if (mode == g) toolMenu(g);
                else pick(g);
            });
        }
        eraser.setOnClickListener(v -> {
            if (mode == ERASE) eraserMenu();
            else pick(ERASE);
        });
        laser.setOnClickListener(v -> pick(POINT));
        lasso.setOnClickListener(v -> {
            if (mode == LASSO) lassoMenu();
            else pick(LASSO);
        });
        tidy.setOnClickListener(v -> ink.startTidy());
        words.setOnClickListener(v -> pick(TEXT));

        LinearLayout stage = new LinearLayout(this);
        for (int i = 0; i < 2; i++) {
            slots[i] = new FrameLayout(this);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            if (i == 1) p.leftMargin = dp(3);
            stage.addView(slots[i], p);
        }
        slots[1].setVisibility(View.GONE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BACKGROUND);
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(42)));
        // Held upright the tools are wider than the screen, and slide sideways.
        android.widget.HorizontalScrollView slide = new android.widget.HorizontalScrollView(this);
        slide.setFillViewport(true);
        slide.setHorizontalScrollBarEnabled(false);
        slide.setBackgroundColor(Ui.TOOLBAR);
        slide.addView(tools, new FrameLayout.LayoutParams(-2, -1));
        root.addView(slide, new LinearLayout.LayoutParams(-1, dp(44)));
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        put(0, pane(folder));
        focus(shown[0]);
        setContentView(root);
        Ui.testTurn(this);
        int scroll = getIntent().getIntExtra("scroll", 0);
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 && scroll > 0) {
            ink.post(() -> ink.testScroll(scroll));
        }
        // And zoom: per cent, and the page unit at the screen's left edge.
        int zoomed = getIntent().getIntExtra("zoom", 0), panned = getIntent().getIntExtra("panx", 0);
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 && zoomed > 0) {
            ink.post(() -> ink.testZoom(zoomed / 100f, panned));
        }
        String sought = getIntent().getStringExtra("find");
        if (sought != null && state == null) {
            InkView first = ink;
            File read = new File(new File(getFilesDir(), "index"), folder.getName() + ".txt");
            first.post(() -> first.find(sought, InkIndex.read(read)));
        }
        // And several fingers: "x0,y0,x1,y1 x0,y0,x1,y1;…", one group of fingers after another.
        String touches = getIntent().getStringExtra("touches");
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 && touches != null) {
            int wait = 1200;
            for (String group : touches.split(";")) {
                String[] fingers = group.trim().split(" ");
                final float[][] paths = new float[fingers.length][];
                for (int i = 0; i < fingers.length; i++) {
                    String[] n = fingers[i].split(",");
                    paths[i] = new float[n.length];
                    for (int k = 0; k < n.length; k++) paths[i][k] = Float.parseFloat(n[k]);
                }
                ink.postDelayed(() -> ink.testFingers(paths, 160), wait);
                wait += 700;
            }
        }
        // Test hook: time the strokes as a recording would, without a microphone (10 s apart is added so that the
        // times can be told apart), and write them beside a recording file put there for the test.
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0
                && getIntent().getBooleanExtra("markTest", false)) {
            Marks marks = new Marks();
            File to = new File(folder, "rec1797000000000.marks");
            long from = android.os.SystemClock.elapsedRealtime();
            InkView first = ink;
            ink.written = s -> {
                int end = (int) (android.os.SystemClock.elapsedRealtime() - from) + 10000;
                marks.add(s, end - (int) (android.os.SystemClock.uptimeMillis() - first.strokeBegan), end);
                try {
                    marks.write(to);
                } catch (java.io.IOException ex) {
                    android.util.Log.e("InkleafAudio", "test marks", ex);
                }
            };
        }
        // Test hook, as above: tidy everything on the page.
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0
                && getIntent().getBooleanExtra("tidyAll", false)) ink.post(ink::tidyAll);
    }

    /** A page view for a notebook, set up as the tools are now. */
    private Pane pane(File folder) {
        Pane kept = loaded.get(folder.getPath());
        if (kept != null) return kept;
        final InkView ink = new InkView(this, library.item(folder).ink());
        configure(ink);
        if (getSharedPreferences("library", MODE_PRIVATE).getBoolean("reopen", true)) {
            ink.startAt(places().getFloat(folder.getName(), 0));
        }
        // Test hook: adb cannot fake a stylus, so debug builds can be told to draw with a finger.
        ink.fingerDraw = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0
                && getIntent().getBooleanExtra("finger", false);
        final LinearLayout prompt = new LinearLayout(this);
        prompt.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable pill = Ui.round(0xF2222326, dp(28));
        pill.setStroke(dp(1), 0x26FFFFFF);
        prompt.setBackground(pill);
        prompt.setElevation(dp(12));
        prompt.setPadding(dp(20), dp(4), dp(8), dp(4));
        prompt.setVisibility(View.GONE);
        final TextView hint = Ui.text(this, "", 15, Ui.TEXT, false);
        prompt.addView(hint);
        final TextView cancel = pill("Cancel", Ui.DIM);
        final TextView keep = pill("Keep", Ui.BLUE);
        cancel.setOnClickListener(v -> ink.cancelTidy());
        keep.setOnClickListener(v -> ink.keepTidy());
        prompt.addView(cancel);
        prompt.addView(keep);
        LinearLayout choice = choiceBar();
        PagesPanel panel = new PagesPanel(this, ink, folder);
        Pane page = new Pane(folder, ink, panel, choice);
        ink.listener = new InkView.Listener() {
            @Override
            public void onTidyState(boolean selecting, boolean previewing) {
                if (page.ink == EditorActivity.this.ink) tidy.setActive(selecting);
                hint.setText(selecting ? "Circle the writing to tidy      " : "Tidied. Keep it?   ");
                cancel.setVisibility(previewing ? View.VISIBLE : View.GONE);
                keep.setVisibility(previewing ? View.VISIBLE : View.GONE);
                boolean wanted = selecting || previewing;
                if (wanted && prompt.getVisibility() != View.VISIBLE) {
                    prompt.setVisibility(View.VISIBLE);
                    prompt.setTranslationY(dp(90));
                    prompt.animate().translationY(0).setDuration(520).setInterpolator(Ui.SPRING).withLayer()
                            .withEndAction(null).start();
                } else if (!wanted && prompt.getVisibility() == View.VISIBLE) {
                    prompt.animate().translationY(dp(90)).setDuration(180).setInterpolator(null).withLayer()
                            .withEndAction(() -> prompt.setVisibility(View.GONE)).start();
                }
            }

            @Override
            public void onHistory() {
                if (mode == LASSO && page.ink == EditorActivity.this.ink) showPresets();
            }

            @Override
            public void onLink(String payload) {
                follow(Link.of(payload));
            }

            @Override
            public void onTextAt(float x, float y, Stroke box) {
                TextSheet.show(EditorActivity.this, page.ink, x, y, box, false);
            }

            @Override
            public void onSelection(android.graphics.RectF box) {
                showChoice(page.choice, box);
            }
        };

        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, dp(56), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = dp(20);
        page.addView(ink);
        page.addView(prompt, bottom);
        page.addView(pageCounter(ink), corner());
        page.addView(choice, new FrameLayout.LayoutParams(-2, dp(44)));
        page.addView(panel, new FrameLayout.LayoutParams(dp(150), -1, Gravity.END));
        // One page callback serves the counter, the drawer's blue ring and the bookmark icon.
        final java.util.function.BiConsumer<Integer, Integer> counting = ink.onPageInView;
        ink.onPageInView = (at, count) -> {
            counting.accept(at, count);
            panel.lookAt();
            if (page.ink == EditorActivity.this.ink) markShown();
        };
        ink.onPages = () -> {
            panel.refresh();
            if (page.ink == EditorActivity.this.ink) markShown();
        };
        panel.pictureAt = at -> askForPagePicture(page, at);
        loaded.put(folder.getPath(), page);
        return page;
    }

    private void configure(InkView ink) {
        Stroke.classicFountain = prefs.getBoolean("classicFountain", false);
        ink.roundness = prefs.getFloat("round", Stroke.ROUNDEST);
        ink.straight = prefs.getBoolean("straight", false);
        ink.onlyHighlighter = prefs.getBoolean("onlyHighlighter", false);
        ink.prediction = prefs.getBoolean("prediction", true);
        ink.fadeUndo = prefs.getBoolean("fadeUndo", true);
        ink.eraseArea = prefs.getBoolean("eraseArea", false);
        ink.eraserRadius = prefs.getFloat("eraserRadius", 22);
        ink.laserColor = prefs.getInt("laser", LASERS[0]);
        ink.laserDot = prefs.getBoolean("laserDot", false);
        ink.pauseShape = prefs.getBoolean("pauseShape", true);
        ink.holdToShape = prefs.getBoolean("holdToShape", false);
        ink.scribbleErase = prefs.getBoolean("scribbleErase", false);
        for (int i = 0; i < ink.pickable.length; i++) ink.pickable[i] = prefs.getBoolean("pick" + i, true);
    }

    // ---- Tabs and the split screen ----

    private void focus(Pane p) {
        if (focused != null && focused != p) {
            focused.ink.dropSelection();
            focused.ink.listener.onTidyState(false, false);
        }
        focused = p;
        ink = p.ink;
        panel = p.panel;
        choice = p.choice;
        folder = p.folder;
        configure(ink);
        pick(mode);
        drawTabs();
        markShown();
    }

    /** The bookmark in the top bar is filled in when the page in hand has one. */
    private void markShown() {
        if (mark == null || ink == null || ink.book.pages.isEmpty()) return;
        int at = Math.min(ink.currentPage(), ink.book.pages.size() - 1);
        mark.setFilled(ink.book.pages.get(at).mark);
    }

    private InkView pictureInk;
    private File pictureFolder;
    private int pictureAt;

    /** Asks for a picture to become a page of its own at {@code at}. */
    private void askForPagePicture(Pane from, int at) {
        pictureInk = from.ink;
        pictureFolder = from.folder;
        pictureAt = at;
        pickPicture(PICK_PAGE);
    }

    private void addPicturePage(android.net.Uri source) {
        final InkView into = pictureInk;
        final File where = pictureFolder;
        final int at = pictureAt;
        if (into == null || where == null) return;
        say("Adding the picture");
        new Thread(() -> {
            try {
                Book.Page sheet = Imports.pictureSheet(this, source, where);
                runOnUiThread(() -> into.addPage(Math.max(0, Math.min(at, into.book.pages.size())), sheet));
            } catch (java.io.IOException | RuntimeException ex) {
                android.util.Log.e("Inkleaf", "picture page failed", ex);
                runOnUiThread(() -> say("That picture could not be added"));
            }
        }, "picture-page").start();
    }

    private void put(int slot, Pane p) {
        Pane before = shown[slot];
        if (before == p) return;
        slots[slot].removeAllViews();
        // Recording and playing belong to what is on screen.
        if (before != null && before == audioPane) quiet();
        if (before != null) before.ink.trim();
        shown[slot] = p;
        if (p != null) slots[slot].addView(p);
    }

    /** Shows a notebook in the side in hand, or goes to it if the other side has it. */
    private void switchTo(String path) {
        Popover.dismiss();
        for (Pane p : shown) {
            if (p != null && p.folder.getPath().equals(path)) {
                focus(p);
                return;
            }
        }
        int slot = shown[1] != null && focused == shown[1] ? 1 : 0;
        if (!tabs.contains(path)) tabs.add(path);
        Pane p = pane(new File(path));
        put(slot, p);
        focus(p);
        keepTabs();
    }

    private void splitWith(String path) {
        if (shown[0].folder.getPath().equals(path)) return;
        if (!tabs.contains(path)) tabs.add(path);
        slots[1].setVisibility(View.VISIBLE);
        put(1, pane(new File(path)));
        focus(shown[1]);
        keepTabs();
    }

    private void unsplit() {
        Pane stays = focused;
        put(1, null);
        if (stays != shown[0]) put(0, stays);
        slots[1].setVisibility(View.GONE);
        focus(stays);
    }

    private void close(String path) {
        int at = tabs.indexOf(path);
        if (at < 0) return;
        tabs.remove(at);
        keepTabs();
        for (int slot = 1; slot >= 0; slot--) {
            if (shown[slot] == null || !shown[slot].folder.getPath().equals(path)) continue;
            if (shown[1] != null) {
                Pane other = shown[1 - slot];
                put(1, null);
                put(0, other);
                slots[1].setVisibility(View.GONE);
                focused = null;
                focus(other);
            } else if (tabs.isEmpty()) {
                finish();
            } else {
                Pane next = pane(new File(tabs.get(Math.min(at, tabs.size() - 1))));
                put(0, next);
                focused = null;
                focus(next);
            }
        }
        Pane gone = loaded.remove(path);
        if (gone != null) {
            keepPlace(gone);
            gone.ink.release();
            gone.panel.release();
        }
        drawTabs();
    }

    private void drawTabs() {
        if (strip == null) return;
        strip.removeAllViews();
        for (String path : tabs) {
            final boolean active = focused != null && focused.folder.getPath().equals(path);
            final boolean beside = !active && (shown[0] != null && shown[0].folder.getPath().equals(path)
                    || shown[1] != null && shown[1].folder.getPath().equals(path));
            final String name = library.item(new File(path)).name;
            LinearLayout chip = new LinearLayout(this);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(Ui.round(active ? 0xFF2F3038 : beside ? 0xFF202127 : 0x00000000, dp(10)));
            TextView label = Ui.text(this, name, 14, active ? Ui.TEXT : Ui.DIM, active);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setMaxWidth(dp(170));
            label.setPadding(dp(12), dp(7), dp(4), dp(7));
            chip.addView(label);
            TextView shut = Ui.text(this, "\u2715", 12, Ui.DIM, false);
            shut.setPadding(dp(8), dp(7), dp(10), dp(7));
            shut.setOnClickListener(v -> close(path));
            chip.addView(shut);
            Ui.pressable(chip);
            chip.setOnClickListener(v -> {
                if (!active) {
                    switchTo(path);
                } else {
                    // Tapping the name of the note in hand changes it, as before.
                    Dialogs.ask(this, "Rename", name, "Save", typed -> {
                        try {
                            library.rename(library.item(new File(path)), typed);
                            drawTabs();
                        } catch (java.io.IOException ex) {
                            android.util.Log.e("Inkleaf", "rename failed", ex);
                            say("That did not work");
                        }
                    });
                }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(34));
            p.setMargins(0, 0, dp(4), 0);
            strip.addView(chip, p);
        }
        Ui.IconButton add = button(strip, Ui.Icon.PLUS);
        add.setOnClickListener(v -> chooseNotebook(v, "Open in a tab", true, this::switchTo));
    }

    // ---- Links, the chit sheet and the mistake page ----

    private void follow(Link to) {
        File target = to.book.isEmpty() ? folder : new File(folder.getParentFile(), new File(to.book).getName());
        if (!target.isDirectory()) {
            say("That note has been deleted");
            return;
        }
        meta = new Meta(getFilesDir());
        if (!target.equals(folder)) {
            if (meta.locked(target.getName()) && !tabs.contains(target.getPath())) {
                say("That note is locked: open it from the shelf first");
                return;
            }
            switchTo(target.getPath());
        }
        InkView on = ink;
        // Once it has a size, if it has only just been made.
        on.post(() -> on.showPage(Math.min(to.page, on.book.pages.size() - 1)));
    }

    private void linkTo(View anchor) {
        String here = folder.getPath();
        Popover p = menu(anchor, 300);
        title(p, "Link to");
        entry(p, "A page of this notebook", () -> askPage(here));
        entry(p, "Another notebook", () -> chooseNotebook(anchor, "Link to", this::askPage));
    }

    private void askPage(String path) {
        File target = new File(path);
        boolean here = path.equals(folder.getPath());
        int pages = here ? ink.book.pages.size() : Book.read(target).pages.size();
        Dialogs.page(this, "Link to page", "Link", pages, typed -> {
            int page;
            try {
                page = Math.max(1, Math.min(pages, Integer.parseInt(typed.trim()))) - 1;
            } catch (NumberFormatException notANumber) {
                say("That is not a page number");
                return;
            }
            String label = here ? "Page " + (page + 1) : library.item(target).name + ", p. " + (page + 1);
            ink.add(java.util.Collections.singletonList(Link.stroke(here ? "" : target.getName(), page, label,
                    ink.viewMiddle() - 150, ink.viewTop() + ink.viewHeight() / 2)));
        });
    }

    /** Reads the chosen handwriting and offers it as text. */
    private void toText() {
        InkView on = ink;
        List<Stroke> writing = new ArrayList<>();
        for (Stroke s : on.chosen()) if (s.writing()) writing.add(s);
        if (writing.isEmpty()) {
            say("Choose some handwriting first");
            return;
        }
        List<List<Stroke>> lines = InkIndex.linesOf(writing, Templates.spacing(on.book.template));
        Reader.read(this, lines, () -> say("Fetching the handwriting reader (once)"),
                texts -> {
                    Reader.close();
                    showText(on, writing, String.join("\n", texts));
                }, this::say);
    }

    /** Translates the chosen handwriting, or failing that the chosen text boxes. */
    private void translateChosen() {
        InkView on = ink;
        List<Stroke> writing = new ArrayList<>(), boxes = new ArrayList<>();
        for (Stroke s : on.chosen()) {
            if (s.writing()) writing.add(s);
            else if (s.tool == Stroke.TEXT) boxes.add(s);
        }
        if (writing.isEmpty() && boxes.isEmpty()) {
            say("Choose some writing or a text box first");
            return;
        }
        if (writing.isEmpty()) {
            boxes.sort((a, b) -> Float.compare(a.bounds()[1], b.bounds()[1]));
            StringBuilder typed = new StringBuilder();
            for (Stroke s : boxes) typed.append(TextBox.unpack(s.payload).text).append('\n');
            TranslateSheet.show(this, typed.toString(), false, said -> addBelow(on, boxes, said));
            return;
        }
        List<List<Stroke>> lines = InkIndex.linesOf(writing, Templates.spacing(on.book.template));
        Reader.read(this, lines, () -> say("Fetching the handwriting reader (once)"), texts -> {
            Reader.close();
            if (isDestroyed()) return;
            String text = String.join("\n", texts);
            if (text.trim().isEmpty()) {
                say("Nothing could be read");
                return;
            }
            TranslateSheet.show(this, text, true, said -> addBelow(on, writing, said));
        }, this::say);
    }

    /** A text box under {@code these}, in their colour. */
    private void addBelow(InkView on, List<Stroke> these, String words) {
        float left = Float.MAX_VALUE, right = 0, bottom = 0;
        for (Stroke s : these) {
            float[] b = s.bounds();
            left = Math.min(left, b[0]);
            right = Math.max(right, b[2]);
            bottom = Math.max(bottom, b[3]);
        }
        TextBox box = new TextBox();
        box.size = 34;
        box.text = words;
        box.width = Math.max(120, Math.min(Book.PAGE_W - left, Math.max(400, right - left + 80)));
        left = Math.min(left, Book.PAGE_W - box.width);
        Stroke s = new Stroke();
        s.tool = Stroke.TEXT;
        s.color = these.get(0).color | 0xFF000000;
        s.payload = box.pack();
        s.add(left, bottom + 16, 0);
        s.add(left + box.width, bottom + 16 + Brush.height(box), 0);
        on.add(java.util.Collections.singletonList(s));
    }

    /** Reads the handwriting on the page in view and lists the words the tablet's speller doubts. */
    private void checkSpelling() {
        InkView on = ink;
        int page = on.currentPage();
        List<Stroke> writing = new ArrayList<>();
        for (Stroke s : on.strokes()) if (s.writing() && Book.pageOf(s) == page) writing.add(s);
        if (writing.isEmpty()) {
            say("There is no handwriting on this page");
            return;
        }
        List<List<Stroke>> lines = InkIndex.linesOf(writing, Templates.spacing(on.book.template));
        say("Reading the page\u2026");
        Reader.read(this, lines, () -> say("Fetching the handwriting reader (once)"), texts -> {
            Reader.close();
            if (isDestroyed()) return;
            Speller.check(this, texts, misses -> showMisses(on, lines, misses), this::say);
        }, this::say);
    }

    private void showMisses(InkView on, List<List<Stroke>> lines, List<Speller.Miss> misses) {
        if (isDestroyed()) return;
        Popover p = Popover.show(this, null, 440);
        p.panel.setPadding(dp(22), dp(18), dp(22), dp(12));
        p.panel.addView(Ui.text(this, "Spelling on this page", 19, Ui.TEXT, true));
        TextView note = Ui.text(this, misses.isEmpty() ? "Nothing looks misspelt." : "Tap a word to see where it is. "
                + "It may also be the writing that was misread.", 14, Ui.DIM, false);
        note.setPadding(0, dp(6), 0, dp(8));
        p.panel.addView(note);
        if (misses.isEmpty()) return;
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (Speller.Miss miss : misses) {
            TextView row = Ui.text(this, miss.word + (miss.guesses.isEmpty() ? "" : "   \u2192   " + miss.guesses), 16,
                    Ui.TEXT, false);
            row.setPadding(dp(6), dp(10), dp(6), dp(10));
            Ui.pressable(row);
            row.setOnClickListener(v -> {
                p.close();
                if (miss.line < lines.size()) on.point(lines.get(miss.line));
            });
            list.addView(row);
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(list);
        p.panel.addView(scroll, new LinearLayout.LayoutParams(-1, misses.size() > 5 ? dp(230) : -2));
    }

    private void showText(InkView on, List<Stroke> writing, String text) {
        if (isDestroyed()) return;
        Popover p = Popover.show(this, null, 440);
        p.panel.setPadding(dp(22), dp(18), dp(22), dp(12));
        p.panel.addView(Ui.text(this, "As text", 19, Ui.TEXT, true));
        TextView shown = Ui.text(this, text.trim().isEmpty() ? "Nothing could be read" : text, 17, Ui.TEXT, false);
        shown.setTextIsSelectable(true);
        shown.setPadding(0, dp(10), 0, dp(10));
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(shown);
        // As tall as the words, until there are too many for that.
        p.panel.addView(scroll, new LinearLayout.LayoutParams(-1, text.split("\n").length > 4 || text.length() > 160 ? dp(160) : -2));
        if (text.trim().isEmpty()) return;
        // A sum written by hand is worked out.
        String answer = Sums.answer(text);
        if (answer != null) {
            p.panel.addView(Ui.text(this, "= " + answer, 22, Ui.BLUE, true));
            entry(p, "Write the answer after it", () -> {
                float right = 0, top = Float.MAX_VALUE, bottom = 0;
                for (Stroke s : writing) {
                    float[] b = s.bounds();
                    right = Math.max(right, b[2]);
                    top = Math.min(top, b[1]);
                    bottom = Math.max(bottom, b[3]);
                }
                TextBox box = new TextBox();
                box.size = Math.max(24, Math.min(80, (bottom - top) * 0.8f));
                box.text = (text.trim().endsWith("=") ? "" : "= ") + answer;
                box.width = box.size * box.text.length() * 0.65f + 30;
                Stroke s = new Stroke();
                s.tool = Stroke.TEXT;
                s.color = writing.get(0).color | 0xFF000000;
                s.payload = box.pack();
                float left = Math.min(right + 10, Book.PAGE_W - box.width);
                float y = (top + bottom) / 2 - Brush.height(box) / 2;
                s.add(left, y, 0);
                s.add(left + box.width, y + Brush.height(box), 0);
                on.add(java.util.Collections.singletonList(s));
            });
        }
        entry(p, "Copy", () -> getSystemService(android.content.ClipboardManager.class)
                .setPrimaryClip(android.content.ClipData.newPlainText("Inkleaf", text)));
        entry(p, "Translate", () -> TranslateSheet.show(this, text, true, said -> addBelow(on, writing, said)));
        entry(p, "Replace the handwriting with this", () -> {
            float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = 0, bottom = 0;
            for (Stroke s : writing) {
                float[] b = s.bounds();
                left = Math.min(left, b[0]);
                top = Math.min(top, b[1]);
                right = Math.max(right, b[2]);
                bottom = Math.max(bottom, b[3]);
            }
            TextBox box = new TextBox();
            // About as tall as the writing was.
            box.size = Math.max(24, Math.min(72, (bottom - top) / text.split("\n").length * 0.75f));
            box.text = text;
            box.width = Math.min(Book.PAGE_W - left, Math.max(400, right - left + 80));
            Stroke s = new Stroke();
            s.tool = Stroke.TEXT;
            s.color = writing.get(0).color | 0xFF000000;
            s.payload = box.pack();
            s.add(left, top, 0);
            s.add(left + box.width, top + Brush.height(box), 0);
            on.replace(writing, java.util.Collections.singletonList(s));
        });
    }

    /** Copies the chosen things, with a link back, into the notebook of this name (made if need be). */
    private void collect(String name, String template) {
        List<Stroke> piece = ink.chosen();
        if (piece.isEmpty()) return;
        File from = folder;
        String fromName = library.item(from).name;
        int fromPage = Book.pageOf(piece.get(0));
        try {
            Library.Item into = null;
            for (Library.Item item : library.list(Library.Shelf.NOTEBOOKS)) {
                if (item.name.equals(name)) into = item;
            }
            if (into == null) {
                into = library.create(name);
                Book book = Book.blank(1);
                book.template = template;
                book.write(into.file);
            }
            if (into.file.equals(from)) {
                say("That is the " + name.toLowerCase() + " itself");
                return;
            }
            // Pictures go with their notebook.
            for (int i = 0; i < piece.size(); i++) {
                Stroke s = piece.get(i);
                if (s.tool != Stroke.IMAGE || s.payload.startsWith(Stickers.PREFIX)) continue;
                File picture = new File(from, s.payload);
                int dot = s.payload.lastIndexOf('.');
                File copy = Library.free(into.file, s.payload.substring(0, Math.max(0, dot)),
                        s.payload.substring(Math.max(0, dot)), null);
                java.nio.file.Files.copy(picture.toPath(), copy.toPath());
                Stroke renamed = s.moved(1, 0, 0, 0, 0);
                renamed.payload = copy.getName();
                piece.set(i, renamed);
            }
            Pane open = loaded.get(into.file.getPath());
            if (open != null) {
                open.ink.add(Study.collect(open.ink.history.strokes, piece, from.getName(), fromPage, fromName));
            } else {
                File file = into.ink();
                List<Stroke> there = Library.readInk(file);
                there.addAll(Study.collect(there, piece, from.getName(), fromPage, fromName));
                Book book = Book.read(into.file);
                for (Stroke s : there) while (book.pages.size() <= Book.pageOf(s)) book.pages.add(new Book.Page());
                File part = new File(into.file, "ink.txt.part");
                Library.writeInk(part, there);
                if (!part.renameTo(file)) throw new java.io.IOException("cannot replace the ink");
                book.write(into.file);
            }
            ink.dropSelection();
            say("Added to “" + name + "”");
        } catch (java.io.IOException ex) {
            android.util.Log.e("Inkleaf", "collect failed", ex);
            say("That did not work");
        }
    }

    /** A list of the notebooks that may be opened from here: locked ones only from the shelf. */
    private void chooseNotebook(View anchor, String heading, java.util.function.Consumer<String> then) {
        chooseNotebook(anchor, heading, false, then);
    }

    /**
     * {@code forTab}: this is the list for a new tab, so the notebooks that are already open are left out,
     * and a new notebook can be made from it.
     */
    private void chooseNotebook(View anchor, String heading, boolean forTab, java.util.function.Consumer<String> then) {
        Popover p = menu(anchor, 300);
        title(p, heading);
        if (forTab) {
            TextView fresh = Ui.text(this, "New notebook", 15, Ui.BLUE, false);
            fresh.setPadding(dp(6), dp(11), dp(6), dp(11));
            Ui.pressable(fresh);
            fresh.setOnClickListener(v -> {
                p.close();
                newNotebook(then);
            });
            p.panel.addView(fresh);
        }
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        meta = new Meta(getFilesDir());
        for (Library.Item item : library.list(Library.Shelf.NOTEBOOKS)) {
            String path = item.file.getPath();
            if (meta.locked(item.file.getName()) && !tabs.contains(path)) continue;
            if (path.equals(focused.folder.getPath())) continue;
            if (forTab && tabs.contains(path)) continue;
            TextView t = Ui.text(this, item.name, 15, Ui.TEXT, false);
            t.setSingleLine(true);
            t.setPadding(dp(8), dp(11), dp(8), dp(11));
            Ui.pressable(t);
            t.setOnClickListener(v -> {
                p.close();
                then.accept(path);
            });
            list.addView(t);
        }
        if (list.getChildCount() == 0) {
            TextView none = Ui.text(this, forTab ? "Every notebook is already open" : "No other notebook to open", 14,
                    Ui.DIM, false);
            none.setPadding(dp(8), dp(11), dp(8), dp(11));
            list.addView(none);
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(list);
        int rows = Math.max(1, Math.min(8, list.getChildCount()));
        p.panel.addView(scroll, new LinearLayout.LayoutParams(-1, dp(rows * 43)));
    }

    /** The new-notebook card; the notebook it makes is then opened. */
    private void newNotebook(java.util.function.Consumer<String> then) {
        NoteSheet.show(this, (name, book) -> {
            try {
                Library.Item made = library.create(name);
                book.write(made.file);
                then.accept(made.file.getPath());
            } catch (java.io.IOException ex) {
                android.util.Log.e("Inkleaf", "new notebook failed", ex);
                say("That did not work");
            }
        });
    }

    /** The tabs of last time, with the notebook asked for among them. Locked notebooks are not remembered. */
    private void restoreTabs(String wanted) {
        for (String path : getSharedPreferences("editor", MODE_PRIVATE).getString("tabs", "").split("\n")) {
            File f = new File(path);
            if (!path.isEmpty() && f.isDirectory() && !f.getParentFile().getName().equals("trash")
                    && !meta.locked(f.getName()) && !tabs.contains(path)) tabs.add(path);
        }
        if (!tabs.contains(wanted)) tabs.add(wanted);
        while (tabs.size() > 8) tabs.remove(tabs.get(0).equals(wanted) ? 1 : 0);
        keepTabs();
    }

    private void keepTabs() {
        StringBuilder all = new StringBuilder();
        for (String path : tabs) {
            if (!meta.locked(new File(path).getName())) all.append(path).append('\n');
        }
        getSharedPreferences("editor", MODE_PRIVATE).edit().putString("tabs", all.toString()).apply();
    }

    /** Writing gets the whole screen; a swipe from the top shows the clock for a moment. */
    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        Popover.dismiss(); // Its place and its frosted picture belong to the old shape.
    }

    private android.content.SharedPreferences places() {
        return getSharedPreferences("places", MODE_PRIVATE);
    }

    private void keepPlace(Pane p) {
        places().edit().putFloat(p.folder.getName(), p.ink.place()).apply();
    }

    @Override
    protected void onPause() {
        for (Pane p : loaded.values()) keepPlace(p);
        super.onPause();
    }

    /** Hands memory back when the tablet asks for it, and whenever another app is in front. */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        boolean away = level >= TRIM_MEMORY_UI_HIDDEN;
        for (Pane p : loaded.values()) {
            boolean seen = p == shown[0] || p == shown[1];
            if (away || !seen && level >= TRIM_MEMORY_RUNNING_LOW) {
                p.ink.forget();
                p.panel.forget();
            }
        }
    }

    @Override
    protected void onStop() {
        // A recording carries on out of sight; playing does not.
        if (audio == null || !audio.recording()) quiet();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        quiet();
        for (Pane p : loaded.values()) {
            p.ink.release();
            p.panel.release();
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (Popover.dismiss()) return;
        if (panel.showing()) panel.toggle();
        else super.onBackPressed();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private void divider(LinearLayout bar) {
        View line = new View(this);
        line.setBackgroundColor(0x2BFFFFFF);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(1), dp(20));
        p.setMargins(dp(6), 0, dp(6), 0);
        bar.addView(line, p);
    }

    private Ui.IconButton button(LinearLayout bar, Ui.Icon icon) {
        Ui.IconButton b = new Ui.IconButton(this, icon);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(38), dp(38));
        p.setMargins(dp(2), 0, dp(2), 0);
        bar.addView(b, p);
        return b;
    }

    private TextView pill(String label, int color) {
        TextView t = Ui.text(this, label, 15, color, true);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        Ui.pressable(t);
        return t;
    }

    private void pick(int tool) {
        mode = tool;
        ink.eraser = tool == ERASE;
        ink.laser = tool == POINT;
        ink.lasso = tool == LASSO;
        ink.textMode = tool == TEXT;
        ink.tapeMode = tool == TAPE;
        words.setActive(tool == TEXT);
        if (tool != LASSO) ink.dropSelection();
        if (tool <= TAPE) use(kind(tool));
        for (int g = PEN; g <= TAPE; g++) drawing[g].setActive(tool == g);
        lasso.setActive(tool == LASSO);
        eraser.setActive(tool == ERASE);
        laser.setActive(tool == POINT);
        showPresets();
    }

    /** Which kind of pen, pencil or highlighter was last in use. */
    private int kind(int group) {
        return prefs.getInt("kind" + group, group == HIGHLIGHT ? Stroke.HIGHLIGHTER : KINDS[group][0]);
    }

    private static int groupOf(int kind) {
        for (int g = 0; g < KINDS.length; g++) for (int k : KINDS[g]) if (k == kind) return g;
        return PEN;
    }

    /** The ball pen's settings keep the names they had before there were other tools. */
    private static String key(String setting, int kind) {
        return kind == Stroke.BALL ? setting : setting + kind;
    }

    private int colorOf(int kind) {
        int first = kind == Stroke.HIGHLIGHTER ? 0x66FFE54A : kind == Stroke.MARKER ? 0xB3FF8AC4
                : kind == Stroke.HB || kind == Stroke.TWO_B ? 0xFF3A3A42
                // Tape covers: it is always solid. Its colour used to be kept under "tape".
                : kind == Stroke.TAPE ? prefs.getInt("tape", FIRST_COLORS[TAPE][0]) : Stroke.NAVY;
        return prefs.getInt(key("color", kind), first);
    }

    /** Takes up one kind of drawing tool with its own colour and thickness. */
    private void use(int kind) {
        ink.tool = kind;
        ink.penColor = colorOf(kind);
        ink.penWeight = prefs.getFloat(key("weight", kind), 1);
        prefs.edit().putInt("kind" + groupOf(kind), kind).apply();
    }

    // ---- The three quick thicknesses and colours each kind of tool keeps ----

    private float[] numbers(String name, float... otherwise) {
        String s = prefs.getString(name, "");
        if (s.isEmpty()) return otherwise;
        String[] parts = s.split(",");
        for (int i = 0; i < otherwise.length && i < parts.length; i++) otherwise[i] = Float.parseFloat(parts[i]);
        return otherwise;
    }

    private void keepNumbers(String name, float[] values) {
        prefs.edit().putString(name, values[0] + "," + values[1] + "," + values[2]).apply();
    }

    private int[] quickColors(int kind) {
        int[] out = new int[3];
        String s = prefs.getString("quick" + kind, "");
        if (!s.isEmpty()) {
            String[] parts = s.split(",");
            for (int i = 0; i < 3; i++) out[i] = Integer.parseInt(parts[i]);
            return out;
        }
        out[0] = 0xFF000000 | colorOf(kind);
        int n = 1;
        for (int c : FIRST_COLORS[groupOf(kind)]) if (n < 3 && c != out[0]) out[n++] = c;
        keepColors(kind, out);
        return out;
    }

    private void keepColors(int kind, int[] c) {
        prefs.edit().putString("quick" + kind, c[0] + "," + c[1] + "," + c[2]).apply();
    }

    private float[] quickSizes(int kind) {
        if (prefs.getString("sizes" + kind, "").isEmpty()) {
            keepNumbers("sizes" + kind, new float[]{0.6f, prefs.getFloat(key("weight", kind), 1), 1.7f});
        }
        return numbers("sizes" + kind, 0.6f, 1, 1.7f);
    }

    /** Sets the thickness in hand, and the quick choice that is selected along with it. */
    private void setWeight(float weight) {
        float[] sizes = quickSizes(ink.tool);
        ink.penWeight = weight;
        sizes[prefs.getInt("sslot" + ink.tool, 1)] = weight;
        keepNumbers("sizes" + ink.tool, sizes);
        prefs.edit().putFloat(key("weight", ink.tool), weight).apply();
        showPresets();
    }

    /** Sets the colour in hand, keeping its opacity, and the selected quick colour with it. */
    private void useColor(int color) {
        picked = null;
        int[] quick = quickColors(ink.tool);
        quick[prefs.getInt("qslot" + ink.tool, 0)] = 0xFF000000 | color;
        keepColors(ink.tool, quick);
        ink.penColor = ink.penColor & 0xFF000000 | color & 0xFFFFFF;
        prefs.edit().putInt(key("color", ink.tool), ink.penColor).apply();
        showPresets();
    }

    private void showPresets() {
        presets.removeAllViews();
        if (mode == TEXT) {
            presets.addView(Ui.text(this, "  Tap the page to type", 13, Ui.DIM, false));
            return;
        }
        if (mode == LASSO) {
            if (InkView.canPaste()) {
                TextView paste = pill("Paste", Ui.BLUE);
                paste.setPadding(dp(12), dp(6), dp(12), dp(6));
                paste.setOnClickListener(v -> ink.paste());
                presets.addView(paste);
            }
            return;
        }
        if (mode == ERASE) {
            final float[] sizes = eraserSizes();
            int slot = prefs.getInt("eslot", 1);
            for (int i = 0; i < 3; i++) {
                final int at = i;
                preset(Widgets.Preset.SIZE, 0, sizes[i], i == slot).setOnClickListener(v -> {
                    prefs.edit().putInt("eslot", at).apply();
                    setEraser(sizes[at]);
                });
            }
            return;
        }
        if (mode == POINT) {
            for (final boolean dot : new boolean[]{true, false}) {
                preset(dot ? Widgets.Preset.DOT : Widgets.Preset.TRAIL, 0, 0, ink.laserDot == dot).setOnClickListener(v -> {
                    ink.laserDot = dot;
                    prefs.edit().putBoolean("laserDot", dot).apply();
                    showPresets();
                });
            }
            divider(presets);
            for (final int color : LASERS) {
                preset(Widgets.Preset.COLOR, color, 0, color == ink.laserColor).setOnClickListener(v -> {
                    ink.laserColor = color;
                    prefs.edit().putInt("laser", color).apply();
                    showPresets();
                });
            }
            return;
        }
        final int kind = ink.tool;
        final float[] sizes = quickSizes(kind);
        final int[] colors = quickColors(kind);
        int size = prefs.getInt("sslot" + kind, 1), color = prefs.getInt("qslot" + kind, 0);
        boolean flat = groupOf(kind) == HIGHLIGHT || kind == Stroke.TAPE;
        for (int i = 0; i < 3; i++) {
            final int at = i;
            preset(flat ? Widgets.Preset.BAR : Widgets.Preset.LINE, 0, sizes[i], i == size).setOnClickListener(v -> {
                // Tapping the one already chosen opens it for changing.
                if (at == prefs.getInt("sslot" + kind, 1)) {
                    thicknessMenu(v);
                    return;
                }
                prefs.edit().putInt("sslot" + kind, at).apply();
                setWeight(sizes[at]);
            });
        }
        divider(presets);
        for (int i = 0; i < 3; i++) {
            final int at = i;
            preset(Widgets.Preset.COLOR, colors[i], 0, i == color).setOnClickListener(v -> {
                if (at == prefs.getInt("qslot" + kind, 0)) {
                    colourMenu(v);
                    return;
                }
                prefs.edit().putInt("qslot" + kind, at).apply();
                useColor(colors[at]);
            });
        }
    }

    private Widgets.Preset preset(int type, int color, float amount, boolean chosen) {
        Widgets.Preset p = new Widgets.Preset(this, type, color, amount, chosen);
        presets.addView(p, new LinearLayout.LayoutParams(dp(35), dp(38)));
        return p;
    }

    private float[] eraserSizes() {
        if (prefs.getString("esizes", "").isEmpty()) {
            keepNumbers("esizes", new float[]{14, ink.eraserRadius, 42});
        }
        return numbers("esizes", 14, 24, 42);
    }

    private void setEraser(float radius) {
        ink.eraserRadius = radius;
        float[] sizes = eraserSizes();
        sizes[prefs.getInt("eslot", 1)] = radius;
        keepNumbers("esizes", sizes);
        prefs.edit().putFloat("eraserRadius", radius).apply();
        showPresets();
    }

    // ---- Menus ----

    private Popover menu(View anchor, int widthDp) {
        Popover p = Popover.show(this, anchor, widthDp);
        p.panel.setPadding(dp(16), dp(12), dp(16), dp(12));
        return p;
    }

    private TextView title(Popover p, String name) {
        TextView t = Ui.text(this, name, 16, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        p.panel.addView(t, new LinearLayout.LayoutParams(-1, dp(34)));
        rule(p.panel);
        return t;
    }

    private void rule(LinearLayout into) {
        View line = new View(this);
        line.setBackgroundColor(0x22FFFFFF);
        into.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.7f))));
    }

    private void toolMenu(int group) {
        fillToolMenu(menu(drawing[group], 296), group);
    }

    private void fillToolMenu(Popover p, int group) {
        int chosen = 0;
        for (int i = 0; i < KINDS[group].length; i++) if (KINDS[group][i] == ink.tool) chosen = i;
        final TextView name = title(p, NAMES[group][chosen]);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        final Pens[] tray = new Pens[1];
        if (group == SHAPE || group == TAPE) {
            p.panel.addView(body, new LinearLayout.LayoutParams(-1, -2));
            fillBody(p, body, group, null);
            if (group == SHAPE) chemistry(p);
            return;
        }
        tray[0] = new Pens(this, KINDS[group], chosen, kind -> {
            use(kind);
            showPresets();
            for (int i = 0; i < KINDS[group].length; i++) if (KINDS[group][i] == kind) name.setText(NAMES[group][i]);
            fillBody(p, body, group, tray[0]);
            body.setAlpha(0.25f);
            body.animate().alpha(1).setDuration(220).start();
        });
        p.panel.addView(tray[0], new LinearLayout.LayoutParams(-1, dp(Pens.height())));
        rule(p.panel);
        p.panel.addView(body, new LinearLayout.LayoutParams(-1, -2));
        fillBody(p, body, group, tray[0]);
    }

    /** Rings, bonds and arrows: a tap puts one on the page, in the shape tool's colour and thickness. */
    private void chemistry(Popover p) {
        rule(p.panel);
        TextView heading = Ui.text(this, "Chemistry", 13, Ui.DIM, true);
        heading.setPadding(0, dp(6), 0, dp(2));
        p.panel.addView(heading);
        LinearLayout row = null;
        for (int i = 0; i < Chem.NAMES.length; i++) {
            final String name = Chem.NAMES[i];
            final List<float[]> lines = Chem.lines(name);
            if (i % 6 == 0) {
                row = new LinearLayout(this);
                p.panel.addView(row, new LinearLayout.LayoutParams(-1, dp(38)));
            }
            View v = new View(this) {
                private final android.graphics.Paint pen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

                @Override
                protected void onDraw(android.graphics.Canvas c) {
                    float wide = 0.6f, high = 0.6f;
                    for (float[] line : lines) {
                        for (int k = 0; k < line.length; k += 2) {
                            wide = Math.max(wide, Math.abs(line[k]));
                            high = Math.max(high, Math.abs(line[k + 1]));
                        }
                    }
                    float unit = Math.min((getWidth() / 2f - dp(4)) / wide, (getHeight() / 2f - dp(5)) / high);
                    pen.setStyle(android.graphics.Paint.Style.STROKE);
                    pen.setStrokeWidth(dp(1.3f));
                    pen.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                    pen.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                    pen.setColor(Ui.TEXT);
                    android.graphics.Path path = new android.graphics.Path();
                    for (float[] line : lines) {
                        path.moveTo(getWidth() / 2f + line[0] * unit, getHeight() / 2f + line[1] * unit);
                        for (int k = 2; k < line.length; k += 2) {
                            path.lineTo(getWidth() / 2f + line[k] * unit, getHeight() / 2f + line[k + 1] * unit);
                        }
                    }
                    c.drawPath(path, pen);
                }
            };
            v.setContentDescription(name);
            Ui.pressable(v);
            v.setOnClickListener(x -> {
                p.close();
                int color = ink.penColor;
                float weight = ink.penWeight;
                pick(LASSO);
                ink.stamp(lines, BOND, color, weight);
            });
            row.addView(v, new LinearLayout.LayoutParams(0, -1, 1));
        }
    }

    /** Everything under the pens: it depends on which pen is up. */
    private void fillBody(Popover p, LinearLayout body, int group, Pens tray) {
        final int kind = ink.tool;
        body.removeAllViews();
        Runnable refresh = () -> {
            if (tray != null) tray.show(current());
        };
        refresh.run();

        body.addView(thickness(refresh), block(40));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        float alpha = (ink.penColor >>> 24) / 255f;
        final TextView percent = Ui.text(this, Math.round(alpha * 100) + "%", 13, Ui.TEXT, false);
        row.addView(percent, new LinearLayout.LayoutParams(dp(40), -2));
        final Widgets.Slider opacity = new Widgets.Slider(this, (alpha - FAINTEST) / (1 - FAINTEST), t -> {
            int a = Math.round(255 * (FAINTEST + t * (1 - FAINTEST)));
            ink.penColor = a << 24 | ink.penColor & 0xFFFFFF;
            percent.setText(Math.round(a / 2.55f) + "%");
            refresh.run();
        });
        opacity.fade = 0xFF000000 | ink.penColor;
        opacity.released = () -> prefs.edit().putInt(key("color", kind), ink.penColor).apply();
        row.addView(opacity, new LinearLayout.LayoutParams(0, -1, 1));
        // Tape you could see through would hide nothing.
        if (kind != Stroke.TAPE) body.addView(row, block(32));

        body.addView(dots(group, () -> {
            opacity.fade = 0xFF000000 | ink.penColor;
            opacity.invalidate();
            refresh.run();
        }, () -> p.swap(() -> fillWheel(p, group, () -> fillToolMenu(p, group)), true)), block(40));

        if (kind == Stroke.FELT) {
            rule(body);
            final TextView label = Ui.text(this, roundnessLabel(), 14, Ui.TEXT, false);
            label.setPadding(0, dp(8), 0, 0);
            body.addView(label);
            Widgets.Slider[] round = new Widgets.Slider[1];
            round[0] = new Widgets.Slider(this, ink.roundness / Stroke.ROUNDEST, t -> {
                // Five settings: 0, 2.5, 5, 7.5 and 10 per cent.
                float step = Math.round(t * 4) / 4f;
                round[0].set(step);
                ink.roundness = step * Stroke.ROUNDEST;
                label.setText(roundnessLabel());
                refresh.run();
            });
            round[0].released = () -> prefs.edit().putFloat("round", ink.roundness).apply();
            body.addView(round[0], block(34));
        }
        if (kind == Stroke.SHAPE) {
            rule(body);
            body.addView(option("Pause to finish shape", ink.pauseShape, on -> {
                ink.pauseShape = on == 1;
                prefs.edit().putBoolean("pauseShape", ink.pauseShape).apply();
            }), block(40));
        } else if (kind == Stroke.HIGHLIGHTER) {
            rule(body);
            body.addView(option("Straight lines", ink.straight, on -> {
                ink.straight = on == 1;
                prefs.edit().putBoolean("straight", ink.straight).apply();
            }), block(40));
        } else if (kind == Stroke.TAPE) {
            rule(body);
            TextView how = Ui.text(this, "Drag to cover. Tap a strip with a finger to peek.", 13, Ui.DIM, false);
            how.setPadding(0, dp(8), 0, dp(4));
            body.addView(how);
            LinearLayout all = new LinearLayout(this);
            for (boolean peeled : new boolean[]{true, false}) {
                TextView t = Ui.text(this, peeled ? "Peek under all" : "Cover all again", 14, Ui.BLUE, false);
                t.setPadding(dp(6), dp(10), dp(14), dp(10));
                Ui.pressable(t);
                t.setOnClickListener(v -> ink.tapes(peeled));
                all.addView(t);
            }
            body.addView(all);
        } else if (group != HIGHLIGHT) {
            rule(body);
            body.addView(option("Stroke prediction", ink.prediction, on -> {
                ink.prediction = on == 1;
                prefs.edit().putBoolean("prediction", ink.prediction).apply();
            }), block(40));
            body.addView(option("Hold still to make a shape", ink.holdToShape, on -> {
                ink.holdToShape = on == 1;
                prefs.edit().putBoolean("holdToShape", ink.holdToShape).apply();
            }), block(40));
            body.addView(option("Scribble to erase", ink.scribbleErase, on -> {
                ink.scribbleErase = on == 1;
                prefs.edit().putBoolean("scribbleErase", ink.scribbleErase).apply();
            }), block(40));
        }
    }

    /** The tool in hand as a stroke, for drawing samples of it. */
    private Stroke current() {
        Stroke s = new Stroke();
        s.tool = ink.tool;
        s.color = ink.penColor;
        s.weight = ink.penWeight;
        s.round = ink.roundness;
        return s;
    }

    /** A number beside a track that widens with it. */
    private LinearLayout wedge(float value, Widgets.Changed changed, TextView number, Runnable released) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(number, new LinearLayout.LayoutParams(dp(40), -2));
        Widgets.Slider s = new Widgets.Slider(this, value, changed);
        s.wedge = true;
        s.released = released;
        row.addView(s, new LinearLayout.LayoutParams(0, -1, 1));
        return row;
    }

    private static String step(float weight) {
        return String.valueOf(Math.round(1 + 19 * (weight - THINNEST) / (THICKEST - THINNEST)));
    }

    private LinearLayout thickness(Runnable refresh) {
        final TextView number = Ui.text(this, step(ink.penWeight), 13, Ui.TEXT, false);
        return wedge((ink.penWeight - THINNEST) / (THICKEST - THINNEST), t -> {
            ink.penWeight = THINNEST + t * (THICKEST - THINNEST);
            number.setText(step(ink.penWeight));
            refresh.run();
        }, number, () -> setWeight(ink.penWeight));
    }

    /** The wheel, then the group's six colours. */
    private LinearLayout dots(int group, Runnable chosen, Runnable wheelTapped) {
        LinearLayout row = new LinearLayout(this);
        List<Integer> colors = recentColors(group);
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            row.removeAllViews();
            int now = 0xFF000000 | ink.penColor;
            Widgets.Swatch wheel = new Widgets.Swatch(this, null, !colors.contains(now));
            wheel.setOnClickListener(v -> wheelTapped.run());
            row.addView(wheel, new LinearLayout.LayoutParams(0, -1, 1));
            for (int color : colors) {
                Widgets.Swatch swatch = new Widgets.Swatch(this, color, color == now);
                swatch.setOnClickListener(v -> {
                    useColor(color);
                    draw[0].run();
                    chosen.run();
                });
                row.addView(swatch, new LinearLayout.LayoutParams(0, -1, 1));
            }
        };
        draw[0].run();
        return row;
    }

    private void thicknessMenu(View anchor) {
        Popover p = menu(anchor, 264);
        title(p, "Thickness");
        p.panel.addView(thickness(() -> { }), block(44));
    }

    private void colourMenu(View anchor) {
        fillColourMenu(menu(anchor, 296), groupOf(ink.tool));
    }

    private void fillColourMenu(Popover p, int group) {
        title(p, "Colour");
        p.panel.addView(dots(group, () -> { },
                () -> p.swap(() -> fillWheel(p, group, () -> fillColourMenu(p, group)), true)), block(44));
    }

    private String roundnessLabel() {
        float percent = Math.round(ink.roundness * 1000) / 10f;
        return "Roundness  " + (percent == (int) percent ? String.valueOf((int) percent) : String.valueOf(percent)) + "%";
    }

    private LinearLayout option(String name, boolean on, Widgets.Changed changed) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(Ui.text(this, name, 15, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(new Widgets.Toggle(this, on, changed), new LinearLayout.LayoutParams(dp(42), dp(24)));
        return row;
    }

    private void fillWheel(Popover p, int group, Runnable goBack) {
        TextView back = Ui.text(this, "‹  Colour wheel", 15, Ui.TEXT, true);
        back.setPadding(0, dp(2), 0, dp(8));
        Ui.pressable(back);
        p.panel.addView(back);
        Widgets.Sample sample = new Widgets.Sample(this);
        sample.stroke(current(), screenScale());
        Widgets.Slider[] light = new Widgets.Slider[1];
        Widgets.Wheel[] wheel = new Widgets.Wheel[1];
        wheel[0] = new Widgets.Wheel(this, 0xFF000000 | ink.penColor, v -> {
            // The wheel picks the colour; the opacity stays as it is.
            picked = wheel[0].color();
            ink.penColor = ink.penColor & 0xFF000000 | picked & 0xFFFFFF;
            light[0].set(wheel[0].brightness());
            sample.stroke(current(), screenScale());
            tint(light[0], picked);
        });
        light[0] = new Widgets.Slider(this, wheel[0].brightness(), v -> wheel[0].brightness(v));
        light[0].full = true;
        tint(light[0], ink.penColor);
        p.panel.addView(wheel[0], block(196));
        p.panel.addView(light[0], block(40));
        p.panel.addView(sample, block(50));
        // The wheel's choice joins the menu's colours once, when the menu closes or goes back.
        p.onClose = () -> keepPicked(group);
        back.setOnClickListener(v -> {
            keepPicked(group);
            p.swap(goBack, false);
        });
    }

    /** The brightness track runs from black to the colour at full strength. */
    private static void tint(Widgets.Slider light, int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | color, hsv);
        hsv[2] = 1;
        light.colors(0xFF000000, Color.HSVToColor(hsv));
    }

    private void eraserMenu() {
        Popover p = menu(eraser, 288);
        title(p, "Eraser");
        final TextView number = Ui.text(this, String.valueOf(Math.round(ink.eraserRadius)), 13, Ui.TEXT, false);
        p.panel.addView(wedge((ink.eraserRadius - SMALLEST) / (LARGEST - SMALLEST), t -> {
            ink.eraserRadius = SMALLEST + t * (LARGEST - SMALLEST);
            number.setText(String.valueOf(Math.round(ink.eraserRadius)));
        }, number, () -> setEraser(ink.eraserRadius)), block(44));
        rule(p.panel);
        p.panel.addView(option("Erase strokes", !ink.eraseArea, on -> {
            ink.eraseArea = on != 1;
            prefs.edit().putBoolean("eraseArea", ink.eraseArea).apply();
        }), block(42));
        rule(p.panel);
        p.panel.addView(option("Only erase highlighter", ink.onlyHighlighter, on -> {
            ink.onlyHighlighter = on == 1;
            prefs.edit().putBoolean("onlyHighlighter", ink.onlyHighlighter).apply();
        }), block(42));
        TextView clear = Ui.text(this, "CLEAR PAGE", 14, Ui.BLUE, true);
        clear.setGravity(Gravity.CENTER);
        clear.setBackground(Ui.round(0xFF38393E, dp(20)));
        Ui.pressable(clear);
        clear.setOnClickListener(v -> {
            ink.clearPage();
            p.close();
        });
        p.panel.addView(clear, block(40));
    }

    // ---- Pictures and stickers ----

    private static final int PICK_PICTURE = 8, TAKE_PHOTO = 9, PICK_STICKER = 10, PICK_PAGE = 13;

    private void imageMenu(View anchor) {
        Popover p = menu(anchor, 280);
        if (checkSelfPermission(PHOTOS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            recentPictures(p);
        } else {
            entry(p, "Show my recent photos here", () -> {
                pictureAnchor = anchor;
                requestPermissions(new String[]{PHOTOS}, ASK_PHOTOS);
            });
        }
        entry(p, "Choose a picture", () -> pickPicture(PICK_PICTURE));
        entry(p, "Take a photo", () -> {
            android.net.Uri to = ShareProvider.address(new File(new File(getCacheDir(), "share"), "photo.jpg"));
            Intent i = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, to);
            i.setClipData(android.content.ClipData.newRawUri("", to));
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivityForResult(i, TAKE_PHOTO);
            } catch (android.content.ActivityNotFoundException none) {
                say("No camera app was found");
            }
        });
    }

    private static final String PHOTOS = android.Manifest.permission.READ_EXTERNAL_STORAGE;
    private static final int ASK_PHOTOS = 11, ASK_MIC = 12;
    /** The recording being made or played, and the page it belongs to. */
    private AudioBar audio;
    private Pane audioPane;
    private File audioWanted;

    /** Words being written down as they are spoken; separate from recording, as both want the microphone. */
    private Dictation dictation;
    private boolean wantsDictation;

    private void dictate() {
        quiet();
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            wantsDictation = true;
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, ASK_MIC);
            return;
        }
        InkView on = ink;
        audioPane = focused;
        dictation = Dictation.start(this, focused, words -> placeWords(on, words));
        if (dictation == null) say("This tablet has no speech recogniser to use");
    }

    /** Puts the words in a text box near the top of what is in view. */
    private void placeWords(InkView on, String words) {
        TextBox box = new TextBox();
        box.size = 30;
        box.width = Book.PAGE_W - 160;
        // Broken into lines of about the box's width.
        StringBuilder lines = new StringBuilder();
        int length = 0, fits = (int) (box.width / (box.size * 0.55f));
        for (String word : words.split(" ")) {
            if (length > 0 && length + word.length() + 1 > fits) {
                lines.append('\n');
                length = 0;
            } else if (length > 0) {
                lines.append(' ');
                length++;
            }
            lines.append(word);
            length += word.length();
        }
        box.text = lines.toString();
        Stroke s = new Stroke();
        s.tool = Stroke.TEXT;
        s.color = 0xFF111111;
        s.payload = box.pack();
        float top = Math.max(0, on.viewTop()) + 40;
        s.add(80, top, 0);
        s.add(80 + box.width, top + Brush.height(box), 0);
        on.add(java.util.Collections.singletonList(s));
    }

    private void quiet() {
        if (dictation != null) dictation.stop();
        dictation = null;
        if (audio != null) audio.stop();
        audio = null;
        audioPane = null;
    }

    private void record(File folder) {
        quiet();
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            audioWanted = folder;
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, ASK_MIC);
            return;
        }
        audioPane = focused;
        audio = AudioBar.record(this, focused, ink, folder);
        if (audio == null) say("The microphone could not be used");
    }

    private void recordingsMenu(View anchor, File folder) {
        Popover p = menu(anchor, 250);
        title(p, "Audio");
        entry(p, "Start recording", () -> record(folder));
        entry(p, "Live transcript", this::dictate);
        // This one stays open and puts its own menu beside itself.
        TextView more = Ui.text(this, "Recordings  \u203a", 15, Ui.TEXT, false);
        more.setPadding(dp(6), dp(11), dp(6), dp(11));
        Ui.pressable(more);
        more.setOnClickListener(v -> recordingList(p, folder));
        p.panel.addView(more);
    }

    private void recordingList(Popover p, File folder) {
        LinearLayout side = p.beside(330);
        TextView head = Ui.text(this, "Recordings", 16, Ui.TEXT, true);
        head.setPadding(dp(6), dp(2), dp(6), dp(8));
        side.addView(head);
        List<File> all = AudioBar.recordings(folder);
        if (all.isEmpty()) {
            TextView none = Ui.text(this, "None in this notebook yet", 14, Ui.DIM, false);
            none.setPadding(dp(6), dp(6), dp(6), dp(10));
            side.addView(none);
            return;
        }
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (File one : all) list.addView(recordingRow(p, folder, one));
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(list);
        side.addView(scroll, new LinearLayout.LayoutParams(-1, all.size() > 4 ? dp(380) : -2));
    }

    private View recordingRow(Popover p, File folder, File one) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(6), dp(8), dp(6), dp(4));
        TextView name = Ui.text(this, AudioBar.name(one), 15, Ui.TEXT, true);
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(name);
        String made = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
                .format(new java.util.Date(AudioBar.made(one)));
        row.addView(Ui.text(this, made + "   " + AudioBar.length(one), 12, Ui.DIM, false));
        LinearLayout buttons = new LinearLayout(this);
        TextView play = action("Play", Ui.BLUE), rename = action("Rename", Ui.TEXT), delete = action("Delete", Ui.DANGER);
        play.setOnClickListener(v -> {
            p.close();
            quiet();
            audioPane = focused;
            audio = AudioBar.play(this, focused, ink, one);
            if (audio == null) say("That recording will not play");
        });
        rename.setOnClickListener(v -> {
            p.close();
            Dialogs.ask(this, "Name of the recording", AudioBar.name(one), "Rename", typed -> {
                try {
                    AudioBar.rename(one, typed);
                } catch (java.io.IOException ex) {
                    say("The name could not be saved");
                }
            });
        });
        delete.setOnClickListener(v -> {
            // Twice, so that one stray tap loses nothing.
            if (!delete.getText().toString().startsWith("Tap")) {
                delete.setText("Tap again to delete");
                return;
            }
            if (audio != null && audio.playing(one)) quiet();
            if (!AudioBar.delete(one)) say("Could not delete it");
            recordingList(p, folder);
        });
        buttons.addView(play);
        buttons.addView(rename);
        buttons.addView(delete);
        row.addView(buttons);
        return row;
    }

    private TextView action(String label, int colour) {
        TextView t = Ui.text(this, label, 14, colour, true);
        t.setPadding(0, dp(8), dp(22), dp(8));
        Ui.pressable(t);
        return t;
    }
    private View pictureAnchor;

    @Override
    public void onRequestPermissionsResult(int request, String[] names, int[] granted) {
        if (request == ASK_MIC && (audioWanted != null || wantsDictation)) {
            boolean dictating = wantsDictation;
            wantsDictation = false;
            if (granted.length > 0 && granted[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                if (dictating) dictate();
                else record(audioWanted);
            } else {
                say("Without the microphone nothing can be recorded");
            }
            audioWanted = null;
            return;
        }
        if (request != ASK_PHOTOS || pictureAnchor == null) return;
        if (granted.length > 0 && granted[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            // Once this screen is back in front, so the menu has something to frost.
            getWindow().getDecorView().post(() -> imageMenu(pictureAnchor));
        } else {
            say("Photos stay hidden. You can allow them in the tablet's app settings.");
        }
    }

    /** The nine newest pictures on the tablet, three to a row; a tap puts one on the page. */
    private void recentPictures(Popover p) {
        final List<android.net.Uri> newest = newestPictures(9);
        if (newest.isEmpty()) return;
        final List<android.widget.ImageView> tiles = new ArrayList<>();
        LinearLayout row = null;
        for (int i = 0; i < newest.size(); i++) {
            final android.net.Uri picture = newest.get(i);
            if (i % 3 == 0) {
                row = new LinearLayout(this);
                p.panel.addView(row, block(84));
            }
            android.widget.ImageView v = new android.widget.ImageView(this);
            v.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            v.setOnClickListener(x -> {
                p.close();
                insertPicture(picture, false);
            });
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(0, -1, 1);
            at.setMargins(dp(2), dp(2), dp(2), dp(2));
            row.addView(v, at);
            tiles.add(v);
        }
        // Empty places keep a short last row in line.
        for (int i = newest.size(); i % 3 != 0; i++) {
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(0, -1, 1);
            gap.setMargins(dp(2), dp(2), dp(2), dp(2));
            row.addView(new View(this), gap);
        }
        rule(p.panel);
        // Read away from the screen's own thread, so the menu opens at once.
        new Thread(() -> {
            for (int i = 0; i < newest.size(); i++) {
                final android.widget.ImageView tile = tiles.get(i);
                try {
                    final android.graphics.Bitmap small = thumbnail(newest.get(i));
                    runOnUiThread(() -> tile.setImageBitmap(small));
                } catch (java.io.IOException | RuntimeException | OutOfMemoryError ex) {
                    android.util.Log.w("Inkleaf", "no thumbnail", ex);
                }
            }
        }).start();
    }

    private List<android.net.Uri> newestPictures(int most) {
        List<android.net.Uri> found = new ArrayList<>();
        android.net.Uri all = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        try (android.database.Cursor c = getContentResolver().query(all,
                new String[]{android.provider.MediaStore.Images.Media._ID}, null, null,
                android.provider.MediaStore.Images.Media.DATE_ADDED + " DESC")) {
            while (c != null && found.size() < most && c.moveToNext()) {
                found.add(android.content.ContentUris.withAppendedId(all, c.getLong(0)));
            }
        } catch (RuntimeException ex) {
            android.util.Log.w("Inkleaf", "cannot list pictures", ex);
        }
        return found;
    }

    private android.graphics.Bitmap thumbnail(android.net.Uri picture) throws java.io.IOException {
        if ("content".equals(picture.getScheme())) {
            return getContentResolver().loadThumbnail(picture, new android.util.Size(dp(96), dp(96)), null);
        }
        return Imports.decode(this, picture, 200);
    }

    private void pickPicture(int why) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, why);
        } catch (android.content.ActivityNotFoundException none) {
            say("No gallery or file app was found");
        }
    }

    private void say(String words) {
        android.widget.Toast.makeText(this, words, android.widget.Toast.LENGTH_SHORT).show();
    }

    /** Copies the picture into the notebook, then leaves it chosen so it can be moved into place. */
    private void insertPicture(android.net.Uri source, boolean sticker) {
        try {
            File copy = Inserts.copy(this, source, folder, "img" + System.currentTimeMillis(), 1600);
            put(copy.getName(), Inserts.shape(copy), sticker ? 260 : 640);
        } catch (java.io.IOException | RuntimeException | OutOfMemoryError ex) {
            android.util.Log.e("Inkleaf", "picture failed", ex);
            say("Could not add that picture");
        }
    }

    private void put(String payload, float shape, float width) {
        pick(LASSO);
        ink.place(java.util.Collections.singletonList(Inserts.placed(ink, payload, shape, width)));
    }

    private File stickerFolder() {
        File f = new File(getFilesDir(), "stickers");
        f.mkdirs();
        return f;
    }

    private void keepSticker(android.net.Uri source) {
        try {
            Inserts.copy(this, source, stickerFolder(), "s" + System.currentTimeMillis(), 700);
            say("Sticker added");
        } catch (java.io.IOException | RuntimeException | OutOfMemoryError ex) {
            android.util.Log.e("Inkleaf", "sticker failed", ex);
            say("Could not add that picture");
        }
    }

    private void stickerMenu(View anchor) {
        Popover p = menu(anchor, 340);
        title(p, "Stickers");
        List<String> recent = new ArrayList<>();
        for (String n : prefs.getString("stickersUsed", "").split(",")) if (!n.isEmpty()) recent.add(n);
        if (!recent.isEmpty()) stickerRows(p, recent.subList(0, Math.min(6, recent.size())), 6, 46);
        if (!recent.isEmpty()) rule(p.panel);
        List<String> icons = new ArrayList<>(), labels = new ArrayList<>();
        for (String n : Stickers.ALL) (Stickers.shape(n) == 1 ? icons : labels).add(n);
        stickerRows(p, icons, 6, 46);
        stickerRows(p, labels, 3, 40);
        File[] own = stickerFolder().listFiles();
        if (own != null && own.length > 0) {
            rule(p.panel);
            LinearLayout row = null;
            for (int i = 0; i < own.length && i < 12; i++) {
                final File f = own[i];
                if (i % 6 == 0) {
                    row = new LinearLayout(this);
                    p.panel.addView(row, block(46));
                }
                android.widget.ImageView v = new android.widget.ImageView(this);
                v.setImageBitmap(android.graphics.BitmapFactory.decodeFile(f.getPath()));
                v.setPadding(dp(4), dp(4), dp(4), dp(4));
                v.setOnClickListener(x -> {
                    p.close();
                    insertPicture(android.net.Uri.fromFile(f), true);
                });
                row.addView(v, new LinearLayout.LayoutParams(dp(50), -1));
            }
        }
        rule(p.panel);
        entry(p, "Add a picture as a sticker", () -> pickPicture(PICK_STICKER));
        entry(p, "Sticky note", () -> TextSheet.show(this, ink, Math.max(20, ink.viewMiddle() - 280), ink.viewTop() + 120, null, true));
    }

    private void stickerRows(Popover p, List<String> names, int across, int high) {
        LinearLayout row = null;
        for (int i = 0; i < names.size(); i++) {
            final String name = names.get(i);
            if (i % across == 0) {
                row = new LinearLayout(this);
                p.panel.addView(row, block(high));
            }
            View v = new View(this) {
                @Override
                protected void onDraw(android.graphics.Canvas c) {
                    float shape = Stickers.shape(name), w = Math.min(getWidth() - dp(6), (getHeight() - dp(6)) * shape);
                    float h = w / shape, x = (getWidth() - w) / 2, y = (getHeight() - h) / 2;
                    Stickers.draw(c, name, new android.graphics.RectF(x, y, x + w, y + h));
                }
            };
            Ui.pressable(v);
            v.setOnClickListener(x -> {
                p.close();
                StringBuilder used = new StringBuilder(name);
                for (String n : prefs.getString("stickersUsed", "").split(",")) {
                    if (!n.isEmpty() && !n.equals(name)) used.append(',').append(n);
                }
                prefs.edit().putString("stickersUsed", used.toString()).apply();
                put(Stickers.PREFIX + name, Stickers.shape(name), Stickers.shape(name) == 1 ? 130 : 300);
            });
            row.addView(v, new LinearLayout.LayoutParams(0, -1, 1));
        }
        while (row != null && row.getChildCount() < across) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    }

    // ---- Sharing and export ----

    private static final int SAVE_PDF = 7;
    private File exporting;

    private void moreMenu(View anchor, File folder, String name) {
        Popover p = menu(anchor, 250);
        entry(p, ink.zoomBoxShown() ? "Close the zoom box" : "Zoom writing box", () -> ink.showZoomBox(!ink.zoomBoxShown()));
        entry(p, ink.rulerShown() ? "Put the ruler away" : "Ruler", () -> ink.showRuler(!ink.rulerShown()));
        entry(p, "Check spelling", this::checkSpelling);
        entry(p, "Audio", () -> recordingsMenu(anchor, folder));
        entry(p, "Tape quiz", () -> Revise.quiz(this, focused, ink));
        entry(p, "Flashcards", () -> Revise.cards(this, folder));
        entry(p, "Highlights", () -> Revise.highlights(this, folder, ink));
        entry(p, "Add a link to a page", () -> linkTo(anchor));
        entry(p, "Ask Claude", () -> AiSheet.open(this, ink, folder));
        entryWithMenu(p, "Share and save", () -> shareMenu(anchor, folder, name));
    }

    /** Everything that sends a notebook or a page away, under one heading. */
    private void shareMenu(View anchor, File folder, String name) {
        Popover p = menu(anchor, 250);
        title(p, "Share and save");
        entry(p, "Share as PDF", () -> share(folder, name, null));
        entry(p, "Share this page as a picture", () -> sharePage(folder, name));
        entry(p, "Send to Claude", () -> share(folder, name, "com.anthropic.claude"));
        entry(p, "Save as PDF", () -> {
            exporting = folder;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/pdf");
            i.putExtra(Intent.EXTRA_TITLE, fileName(name));
            startActivityForResult(i, SAVE_PDF);
        });
    }

    private void entry(Popover p, String label, Runnable action) {
        TextView t = Ui.text(this, label, 15, Ui.TEXT, false);
        t.setPadding(dp(6), dp(11), dp(6), dp(11));
        Ui.pressable(t);
        t.setOnClickListener(v -> {
            p.close();
            action.run();
        });
        p.panel.addView(t);
    }

    /** A row that opens another menu: an arrow at its end says so. */
    private void entryWithMenu(Popover p, String label, Runnable action) {
        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(11), dp(6), dp(11));
        TextView t = Ui.text(this, label, 15, Ui.TEXT, false);
        row.addView(t, new android.widget.LinearLayout.LayoutParams(0, -2, 1));
        TextView arrow = Ui.text(this, "\u203A", 22, Ui.TEXT, false);
        arrow.setAlpha(0.6f);
        row.addView(arrow);
        Ui.pressable(row);
        row.setOnClickListener(v -> {
            p.close();
            action.run();
        });
        p.panel.addView(row);
    }

    private static String fileName(String name) {
        return name.trim().replaceAll("[^\\p{L}\\p{N} ._()-]", "_") + ".pdf";
    }

    /** Writes the PDF off the screen's thread; the ink on disk is brought up to date first. */
    private void export(File folder, java.io.OutputStream opened, Runnable then) {
        android.widget.Toast.makeText(this, "Making the PDF…", android.widget.Toast.LENGTH_SHORT).show();
        ink.afterSaved(() -> {
            try (java.io.OutputStream out = opened) {
                Export.pdf(folder, out);
                runOnUiThread(then);
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError ex) {
                android.util.Log.e("Inkleaf", "export failed", ex);
                runOnUiThread(() -> android.widget.Toast.makeText(this, "Could not make the PDF",
                        android.widget.Toast.LENGTH_LONG).show());
            }
        });
    }

    private void share(File folder, String name, String app) {
        File room = new File(getCacheDir(), "share");
        room.mkdirs();
        File[] old = room.listFiles();
        if (old != null) for (File f : old) f.delete();
        File to = new File(room, fileName(name));
        try {
            export(folder, new java.io.FileOutputStream(to), () -> {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("application/pdf");
                send.putExtra(Intent.EXTRA_STREAM, ShareProvider.address(to));
                send.setClipData(android.content.ClipData.newRawUri("", ShareProvider.address(to)));
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    if (app != null) {
                        startActivity(new Intent(send).setPackage(app));
                        return;
                    }
                } catch (android.content.ActivityNotFoundException missing) {
                    android.widget.Toast.makeText(this, "The Claude app was not found. Choose where to send it.",
                            android.widget.Toast.LENGTH_LONG).show();
                }
                startActivity(Intent.createChooser(send, "Share PDF"));
            });
        } catch (java.io.FileNotFoundException ex) {
            android.util.Log.e("Inkleaf", "export failed", ex);
        }
    }

    private void sharePage(File folder, String name) {
        File room = new File(getCacheDir(), "share");
        room.mkdirs();
        File[] old = room.listFiles();
        if (old != null) for (File f : old) f.delete();
        final int page = ink.currentPage();
        String file = fileName(name);
        File to = new File(room, file.substring(0, file.length() - 4) + " page " + (page + 1) + ".png");
        ink.afterSaved(() -> {
            try (java.io.OutputStream out = new java.io.FileOutputStream(to)) {
                out.write(Export.png(folder, page, (int) Book.PAGE_W));
                runOnUiThread(() -> {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("image/png");
                    send.putExtra(Intent.EXTRA_STREAM, ShareProvider.address(to));
                    send.setClipData(android.content.ClipData.newRawUri("", ShareProvider.address(to)));
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(send, "Share page"));
                });
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError ex) {
                android.util.Log.e("Inkleaf", "page picture failed", ex);
                runOnUiThread(() -> android.widget.Toast.makeText(this, "Could not make the picture",
                        android.widget.Toast.LENGTH_LONG).show());
            }
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK) return;
        if (request == PICK_PICTURE && data != null) insertPicture(data.getData(), false);
        if (request == PICK_STICKER && data != null) keepSticker(data.getData());
        if (request == PICK_PAGE && data != null) addPicturePage(data.getData());
        if (request == TAKE_PHOTO) insertPicture(ShareProvider.address(new File(new File(getCacheDir(), "share"),
                "photo.jpg")), false);
        if (request != SAVE_PDF || data == null || exporting == null) return;
        try {
            export(exporting, getContentResolver().openOutputStream(data.getData()), () ->
                    android.widget.Toast.makeText(this, "PDF saved", android.widget.Toast.LENGTH_SHORT).show());
        } catch (java.io.FileNotFoundException ex) {
            android.util.Log.e("Inkleaf", "export failed", ex);
        }
    }

    // ---- Paper ----

    private boolean onlyThisPage;

    private void paperMenu(View anchor) {
        Popover p = menu(anchor, 400);
        title(p, "Paper and template");
        final int page = ink.currentPage();
        onlyThisPage = false;
        p.panel.addView(new PaperChooser(this, ink.book.paper, ink.book.templateOf(page), new PaperChooser.Picked() {
            @Override
            public void paper(int color) {
                ink.setPaper(color);
            }

            @Override
            public void template(String id) {
                ink.setTemplate(onlyThisPage ? page : -1, id);
            }
        }), new LinearLayout.LayoutParams(-1, -2));
        rule(p.panel);
        p.panel.addView(option("Template for this page only", false, on -> onlyThisPage = on == 1), block(40));
    }

    // ---- The lasso ----

    private void lassoMenu() {
        Popover p = menu(lasso, 280);
        title(p, "Lasso");
        String[] names = {"Handwriting", "Highlighter", "Shapes", "Pictures", "Text boxes"};
        for (int i = 0; i < names.length; i++) {
            final int kind = i;
            p.panel.addView(option(names[i], ink.pickable[i], on -> {
                ink.pickable[kind] = on == 1;
                prefs.edit().putBoolean("pick" + kind, on == 1).apply();
            }), block(38));
        }
    }

    /** "3 / 12" in the bottom left corner; a tap asks which page to go to. */
    private TextView pageCounter(InkView shownInk) {
        TextView counter = new TextView(this) {
            @Override
            public boolean onTouchEvent(android.view.MotionEvent e) {
                // The pen may tap it. The writing hand goes through to the page underneath.
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                        && e.getToolType(0) != android.view.MotionEvent.TOOL_TYPE_STYLUS
                        && (e.getTouchMajor() > 20 || ink.penBusy())) return false;
                return super.onTouchEvent(e);
            }
        };
        counter.setTextColor(Ui.TEXT);
        counter.setTextSize(14);
        counter.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable glass = Ui.round(0xD9222326, dp(18));
        glass.setStroke(dp(1), 0x26FFFFFF);
        counter.setBackground(glass);
        counter.setElevation(dp(6));
        Ui.pressable(counter);
        counter.setOnClickListener(v -> Dialogs.page(this, ink.book.pages.size(), typed -> {
            try {
                int wanted = Integer.parseInt(typed.trim());
                ink.showPage(Math.max(1, Math.min(ink.book.pages.size(), wanted)) - 1);
            } catch (NumberFormatException notANumber) {
                say("That is not a page number");
            }
        }));
        shownInk.onPageInView = (at, count) -> counter.setText((at + 1) + " / " + count);
        return counter;
    }

    private FrameLayout.LayoutParams corner() {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        p.setMargins(dp(12), 0, 0, dp(12));
        return p;
    }

    private LinearLayout choiceBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable glass = Ui.round(0xF7222326, dp(22));
        glass.setStroke(dp(1), 0x26FFFFFF);
        bar.setBackground(glass);
        bar.setElevation(dp(10));
        bar.setPadding(dp(6), 0, dp(6), 0);
        bar.setVisibility(View.GONE);
        choose(bar, "Cut", v -> {
            ink.copySelection();
            ink.deleteSelection();
            showPresets();
        });
        choose(bar, "Copy", v -> {
            ink.copySelection();
            showPresets();
        });
        choose(bar, "Duplicate", v -> ink.duplicateSelection());
        choose(bar, "Colour", v -> {
            Popover p = menu(v, 280);
            title(p, "Colour");
            LinearLayout row = new LinearLayout(this);
            for (final int color : recentColors(PEN)) {
                Widgets.Swatch swatch = new Widgets.Swatch(this, color, false);
                swatch.setOnClickListener(w -> {
                    ink.recolorSelection(color);
                    p.close();
                });
                row.addView(swatch, new LinearLayout.LayoutParams(0, -1, 1));
            }
            p.panel.addView(row, block(44));
        });
        choose(bar, "Rotate", v -> ink.turnSelection());
        choose(bar, "Delete", v -> ink.deleteSelection());
        choose(bar, "To text", v -> toText());
        choose(bar, "Translate", v -> translateChosen());
        choose(bar, "To chit sheet", v -> collect("Chit sheet", "blank"));
        choose(bar, "To mistakes", v -> collect("Mistake review", "mistakes"));
        return bar;
    }

    private void choose(LinearLayout bar, String label, View.OnClickListener action) {
        TextView t = Ui.text(this, label, 14, "Delete".equals(label) ? Ui.DANGER : Ui.TEXT, false);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        Ui.pressable(t);
        t.setOnClickListener(action);
        bar.addView(t);
    }

    /** Puts the bar above the choice, or below it when there is no room. */
    private void showChoice(LinearLayout choice, android.graphics.RectF box) {
        if (box == null) {
            choice.setVisibility(View.GONE);
            return;
        }
        View page = (View) choice.getParent();
        choice.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int w = choice.getMeasuredWidth(), h = dp(44), gap = dp(14);
        float x = Math.max(dp(8), Math.min(page.getWidth() - w - dp(8), box.centerX() - w / 2f));
        float y = box.top - h - gap;
        if (y < dp(8)) y = Math.min(page.getHeight() - h - dp(8), box.bottom + gap);
        choice.setTranslationX(x);
        choice.setTranslationY(Math.max(dp(8), y));
        if (choice.getVisibility() != View.VISIBLE) {
            choice.setVisibility(View.VISIBLE);
            choice.setAlpha(0);
            choice.animate().alpha(1).setDuration(150).start();
        }
    }

    private LinearLayout.LayoutParams block(int heightDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(heightDp));
        p.setMargins(0, dp(3), 0, dp(3));
        return p;
    }

    /** Screen pixels per page unit, as the page is drawn. */
    private float screenScale() {
        return getResources().getDisplayMetrics().widthPixels / 1200f;
    }

    private List<Integer> recentColors(int group) {
        List<Integer> colors = new ArrayList<>();
        String saved = prefs.getString(RECENT[group], "");
        if (!saved.isEmpty()) {
            for (String c : saved.split(",")) {
                if (!looksLike(colors, Integer.parseInt(c))) colors.add(Integer.parseInt(c));
            }
        }
        // Fill up with starting colours, leaving out any that would look like one already there.
        for (int c : FIRST_COLORS[group]) if (colors.size() < 6 && !looksLike(colors, c)) colors.add(c);
        return colors;
    }

    private static boolean looksLike(List<Integer> colors, int color) {
        for (int c : colors) {
            if (Math.abs(Color.red(c) - Color.red(color)) + Math.abs(Color.green(c) - Color.green(color))
                    + Math.abs(Color.blue(c) - Color.blue(color)) < 60) return true;
        }
        return false;
    }

    private void keepPicked(int group) {
        if (picked == null) return;
        useColor(picked);
        List<Integer> colors = recentColors(group);
        Integer color = 0xFF000000 | ink.penColor;
        colors.remove(color);
        colors.add(0, color);
        while (colors.size() > 6) colors.remove(colors.size() - 1);
        prefs.edit().putString(RECENT[group], TextUtils.join(",", colors)).apply();
    }
}
