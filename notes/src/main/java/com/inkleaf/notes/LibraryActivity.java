package com.inkleaf.notes;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The home screen: a sidebar of shelves and a grid of notebooks and PDFs. */
public final class LibraryActivity extends Activity {
    private static final String TAG = "InkleafLibrary";
    private static final int PICK_PDF = 1, SAVE_BACKUP = 2, OPEN_BACKUP = 3, UNLOCK = 4, SAVE_EXPORT = 5, PICK_OWN = 6;
    /** What is being written to the file the owner is choosing. */
    private Library.Item exporting;
    private int exportKind;
    private static final int AS_PDF = 0, AS_PICTURES = 1, AS_INKLEAF = 2;
    /** What to do once the tablet's own lock screen says it is the owner. */
    private Runnable afterUnlock;
    private Meta meta;
    /** Null for a whole shelf, "*" for favourites, or a folder's name. */
    private String filter;
    private String looking = "";
    /** What each thing says, for searching; read once. */
    private final java.util.Map<String, String> words = new java.util.concurrent.ConcurrentHashMap<>();
    private LinearLayout extras;
    private TextView order;
    private TextView emptyTrash;
    private static final String[] TITLES = {"All notes", "Notebooks", "PDFs", "Recently deleted"};
    private static final Ui.Icon[] ICONS = {Ui.Icon.ALL, Ui.Icon.NOTEBOOK, Ui.Icon.DOCUMENT, Ui.Icon.TRASH};

    private final ExecutorService thumbnails = Executors.newSingleThreadExecutor();
    private Library library;
    private Library.Shelf shelf = Library.Shelf.ALL;
    private final LinearLayout[] rows = new LinearLayout[4];
    private final Ui.Glyph[] glyphs = new Ui.Glyph[4];
    private final TextView[] counts = new TextView[4];
    private TextView title, subtitle, empty;
    private GridLayout grid;
    private int cardWidth, sideWidth;
    private View add;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String toRead = getIntent().getStringExtra("readNote");
        if (toRead != null && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            probeReader(new File(new File(getFilesDir(), "notebooks"), new File(toRead).getName()));
        }
        Stroke.classicFountain = getSharedPreferences("pen", MODE_PRIVATE).getBoolean("classicFountain", false);
        library = new Library(getFilesDir());
        meta = new Meta(getFilesDir());

        LinearLayout root = new LinearLayout(this);
        root.setBackgroundColor(Color.BLACK);

        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setBackgroundColor(0x0BFFFFFF);
        side.setPadding(dp(10), dp(22), dp(10), dp(10));
        TextView brand = Ui.text(this, "Inkleaf", 23, Ui.TEXT, true);
        brand.setCompoundDrawables(new Ui.Mark(this, 26), null, null, null);
        brand.setCompoundDrawablePadding(dp(9));
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setLetterSpacing(0.01f);
        brand.setPadding(dp(10), 0, 0, dp(26));
        side.addView(brand);
        for (int i = 0; i < 4; i++) side.addView(row(i), new LinearLayout.LayoutParams(-1, dp(48)));
        ScrollView more = new ScrollView(this);
        extras = new LinearLayout(this);
        extras.setOrientation(LinearLayout.VERTICAL);
        more.addView(extras);
        side.addView(more, new LinearLayout.LayoutParams(-1, 0, 1));
        gear = sideButton(Ui.Icon.SETTINGS, "Settings", this::openSettings);
        side.addView(gear, new LinearLayout.LayoutParams(-1, dp(44)));
        sideWidth = dp(204);
        root.addView(side, new LinearLayout.LayoutParams(sideWidth, -1));
        View seam = new View(this);
        seam.setBackgroundColor(Ui.HAIRLINE);
        root.addView(seam, new LinearLayout.LayoutParams(Math.max(1, dp(0.7f)), -1));

        main = new FrameLayout(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        title = Ui.text(this, "", 32, Ui.TEXT, true);
        title.setLetterSpacing(-0.015f);
        title.setPadding(dp(20), dp(22), dp(20), 0);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.EditText search = Dialogs.field(this, "");
        search.setHint("Search");
        search.setTextSize(14);
        search.setSelectAllOnFocus(false);
        search.setBackground(Ui.round(0xFF17171A, dp(14))); // The field's own shade is lost on black.
        search.setPadding(dp(14), dp(6), dp(14), dp(6));
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence c, int a, int b, int d) { }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                looking = e.toString().trim().toLowerCase();
                show(shelf);
                if (!looking.isEmpty()) readHandwriting();
            }
        });
        LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(dp(220), -2);
        box.setMargins(0, dp(16), dp(10), 0);
        head.addView(search, box);
        order = Ui.text(this, "", 13, Ui.ACCENT, false);
        order.setPadding(dp(8), dp(22), dp(22), dp(8));
        order.setOnClickListener(v -> {
            prefs().edit().putBoolean("byName", !prefs().getBoolean("byName", false)).apply();
            show(shelf);
        });
        head.addView(order);
        emptyTrash = Ui.text(this, "Empty", 13, Ui.DANGER, false);
        emptyTrash.setPadding(dp(8), dp(22), dp(22), dp(8));
        emptyTrash.setOnClickListener(v -> askEmptyTrash());
        head.addView(emptyTrash);
        column.addView(head);
        subtitle = Ui.text(this, "", 11, Ui.DIM, true);
        subtitle.setAllCaps(true);
        subtitle.setLetterSpacing(0.14f);
        subtitle.setPadding(dp(21), dp(2), dp(20), dp(16));
        column.addView(subtitle);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(8), 0, dp(8), dp(96));
        grid = new GridLayout(this);
        scroll.addView(grid);
        column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        main.addView(column);

        empty = Ui.text(this, "", 16, Ui.DIM, false);
        empty.setGravity(Gravity.CENTER);
        main.addView(empty, new FrameLayout.LayoutParams(-1, -1));

        Ui.IconButton plus = new Ui.IconButton(this, Ui.Icon.PLUS);
        plus.glyph.tint(Color.WHITE);
        plus.setBackground(Ui.accent(dp(22)));
        plus.setElevation(dp(10));
        plus.setOnClickListener(v -> addMenu());
        add = plus;
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(60), dp(60), Gravity.BOTTOM | Gravity.END);
        corner.setMargins(0, 0, dp(22), dp(22));
        main.addView(plus, corner);
        root.addView(main, new LinearLayout.LayoutParams(0, -1, 1));
        // The search box must not take the keyboard up on its own.
        root.setFocusableInTouchMode(true);
        // Snow falls over everything and lets every touch through.
        snow = new Snow(this);
        FrameLayout top = new FrameLayout(this);
        top.addView(root, new FrameLayout.LayoutParams(-1, -1));
        top.addView(snow, new FrameLayout.LayoutParams(-1, -1));
        snow.wanted(snowOn());
        setContentView(top);
        getSharedPreferences("library", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(snowListener);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);

        Ui.testTurn(this);
        // Not again when the screen is only being rebuilt.
        if (state == null) {
            // Every opening of the app lays a little more snow on the notebooks.
            android.content.SharedPreferences opened = getSharedPreferences("library", MODE_PRIVATE);
            opened.edit().putInt("snowOpens", opened.getInt("snowOpens", 0) + 1).apply();
            receive(getIntent());
            thumbnails.execute(() -> {
                try {
                    Backup.keep(getFilesDir(), System.currentTimeMillis());
                } catch (IOException | RuntimeException ex) {
                    Log.e(TAG, "no safety copy", ex);
                }
            });
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        Popover.dismiss();
        show(shelf);
    }

    private Snow snow;

    private boolean snowOn() {
        return getSharedPreferences("library", MODE_PRIVATE).getBoolean("snow", true);
    }

    private int snowOpens() {
        return getSharedPreferences("library", MODE_PRIVATE).getInt("snowOpens", 0);
    }

    /** Held by this field: preferences keep only a weak reference to a listener. */
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener snowListener = (prefs, key) -> {
        if ("snow".equals(key) || "snowOpens".equals(key)) {
            snow.wanted(snowOn());
            show(shelf);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        snow.resumed(true);
        words.clear();
        int at = settingsPane == null ? -1 : settingsPane.getScrollY();
        show(shelf);
        if (at >= 0) {
            openSettings();
            final SettingsPane again = settingsPane;
            again.post(() -> again.scrollTo(0, at));
        }
    }

    @Override
    protected void onDestroy() {
        thumbnails.shutdownNow();
        getSharedPreferences("library", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(snowListener);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (Popover.dismiss()) return;
        if (settingsPane != null) show(shelf);
        else super.onBackPressed();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private View row(int index) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(13), 0, dp(12), 0);
        ImageView icon = new ImageView(this);
        glyphs[index] = new Ui.Glyph(this, ICONS[index], Ui.DIM, 20);
        icon.setImageDrawable(glyphs[index]);
        row.addView(icon);
        TextView label = Ui.text(this, TITLES[index], 14, Ui.TEXT, false);
        label.setPadding(dp(10), 0, 0, 0);
        label.setSingleLine(true);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        counts[index] = Ui.text(this, "", 12, Ui.DIM, false);
        row.addView(counts[index]);
        row.setOnClickListener(v -> {
            filter = null;
            show(Library.Shelf.values()[index]);
        });
        Ui.pressable(row);
        rows[index] = row;
        return row;
    }

    private android.content.SharedPreferences prefs() {
        return getSharedPreferences("library", MODE_PRIVATE);
    }

    private static String key(Library.Item item) {
        return (item.file.getParentFile().getName().equals("trash") ? "trash/" : "") + item.file.getName();
    }

    private FrameLayout main;
    private View gear;
    private SettingsPane settingsPane;

    private LinearLayout sideButton(Ui.Icon icon, String name, Runnable tap) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(13), 0, dp(12), 0);
        ImageView image = new ImageView(this);
        image.setImageDrawable(new Ui.Glyph(this, icon, Ui.DIM, 20));
        row.addView(image);
        TextView label = Ui.text(this, name, 14, Ui.TEXT, false);
        label.setPadding(dp(10), 0, 0, 0);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        row.setOnClickListener(v -> tap.run());
        Ui.pressable(row);
        return row;
    }

    /** A row under the shelves: favourites, a folder, or something to do. */
    private View sideRow(Ui.Icon icon, String name, boolean selected, Runnable tap) {
        LinearLayout row = sideButton(icon, name, tap);
        if (selected) {
            ((ImageView) row.getChildAt(0)).setImageDrawable(new Ui.Glyph(this, icon, Ui.ACCENT, 20));
            row.setBackground(Ui.pane(this, dp(15)));
        }
        extras.addView(row, new LinearLayout.LayoutParams(-1, dp(44)));
        return row;
    }

    private void openSettings() {
        closeSettings();
        settingsPane = new SettingsPane(this, this::backUp, this::restoreBackup, this::drive, this::about, this::bringBack, this::passphrase);
        main.addView(settingsPane, new FrameLayout.LayoutParams(-1, -1));
        gear.setBackground(Ui.pane(this, dp(15)));
        add.setVisibility(View.GONE); // It would float over the page.
        for (int i = 0; i < 4; i++) rows[i].setBackground(null);
        for (int i = 0; i < extras.getChildCount(); i++) extras.getChildAt(i).setBackground(null);
    }

    private void closeSettings() {
        if (settingsPane == null) return;
        main.removeView(settingsPane);
        settingsPane = null;
        gear.setBackground(null);
    }

    private void drive() {
        CloudSheet.open(this, () -> {
            meta = new Meta(getFilesDir());
            words.clear();
            show(shelf);
        });
    }

    private void backUp() {
        BackupKey.need(this, pass -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/octet-stream");
            i.putExtra(Intent.EXTRA_TITLE, "Inkleaf backup "
                    + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new Date())
                    + ".inkbackup");
            startActivityForResult(i, SAVE_BACKUP);
        });
    }

    private void passphrase() {
        BackupKey.choose(this, pass -> {
            Toast.makeText(this, "Passphrase saved", Toast.LENGTH_SHORT).show();
            if (settingsPane == null) return;
            int at = settingsPane.getScrollY();
            openSettings();
            SettingsPane again = settingsPane;
            again.post(() -> again.scrollTo(0, at));
        });
    }

    private void restoreBackup() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, OPEN_BACKUP);
    }

    private void sidebar() {
        extras.removeAllViews();
        sideRow(Ui.Icon.STAR, "Favourites", "*".equals(filter), () -> {
            filter = "*";
            show(Library.Shelf.ALL);
        });
        for (String folder : meta.folders()) {
            View row = sideRow(Ui.Icon.FOLDER, folder, folder.equals(filter), () -> {
                filter = folder;
                show(Library.Shelf.ALL);
            });
            row.setOnLongClickListener(v -> {
                folderMenu(folder, v);
                return true;
            });
        }
        for (String tag : meta.allTags()) {
            String marked = "#" + tag;
            sideRow(Ui.Icon.BOOKMARK, marked, marked.equals(filter), () -> {
                filter = marked;
                show(Library.Shelf.ALL);
            });
        }
        sideRow(Ui.Icon.PLUS, "New folder", false, () -> askName("New folder", "", "Create", name -> {
            meta.makeFolder(name);
            meta.save();
            filter = name;
            show(Library.Shelf.ALL);
        }));
    }

    /** The version, and the things that are not written on any button. */
    private void about() {
        Popover p = Popover.show(this, null, 520);
        p.panel.setPadding(dp(22), dp(18), dp(22), dp(18));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        head.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
        TextView name = Ui.text(this, "Inkleaf 1.1", 22, Ui.TEXT, true);
        name.setPadding(dp(14), 0, 0, 0);
        head.addView(name);
        p.panel.addView(head);
        TextView help = Ui.text(this, "Two fingers tap: undo.   Three: redo.\n"
                + "One finger scrolls, two pinch to zoom. Fingers never draw.\n"
                + "Sticker or picture: hold it, then drag. In a dotted frame it drags at once; pinch on it to resize.\n"
                + "Shape: tap its line for dots and a frame.\n"
                + "Tape: tap it to peek under it.\n"
                + "Pen held still after drawing: the shape is straightened (pen menu).\n"
                + "Page number (bottom left): tap to jump.\n"
                + "Lasso handwriting, then To text: copy it, replace it, or work out a sum.\n"
                + "Editor menu (top right): zoom writing box, ruler, audio, spelling, tape quiz, flashcards.\n"
                + "While a recording plays, tap writing with a finger to hear that moment.", 14, Ui.DIM, false);
        help.setLineSpacing(0, 1.35f);
        help.setPadding(0, dp(14), 0, 0);
        p.panel.addView(help);
    }

    private void folderMenu(String folder, View anchor) {
        Popover p = Popover.show(this, anchor, 250);
        menuRow(p, "Rename folder", Ui.TEXT, () -> askName("Rename folder", folder, "Save", name -> {
            meta.renameFolder(folder, name);
            meta.save();
            if (folder.equals(filter)) filter = name;
            show(shelf);
        }));
        menuRow(p, "Remove folder, keep notes", Ui.DANGER, () -> attempt(() -> {
            meta.removeFolder(folder);
            meta.save();
            if (folder.equals(filter)) filter = null;
        }));
    }

    // ---- Reading the handwriting, for search ----

    /** Set while notebooks are being read, so the work is not started twice. */
    private boolean reading;
    /** Set when the reader could not be had: it is not asked again until the next launch. */
    private static boolean readerFailed;

    private File index(Library.Item item) {
        return new File(new File(getFilesDir(), "index"), item.file.getName() + ".txt");
    }

    /** Brings the index up to date for every unlocked notebook written in since it was last read. */
    private void readHandwriting() {
        if (reading || readerFailed) return;
        reading = true;
        List<Library.Item> stale = new ArrayList<>();
        for (Library.Item item : library.list(Library.Shelf.NOTEBOOKS)) {
            if (meta.locked(key(item))) continue;
            File ink = item.ink(), index = index(item);
            if (ink.isFile() && (!index.isFile() || index.lastModified() < ink.lastModified())) stale.add(item);
        }
        readNext(stale, 0);
    }

    private void readNext(List<Library.Item> stale, int at) {
        if (at >= stale.size() || isDestroyed()) {
            reading = false;
            if (!stale.isEmpty()) Reader.close();
            return;
        }
        Library.Item item = stale.get(at);
        thumbnails.execute(() -> {
            try {
                List<Stroke> ink = Library.readInk(item.ink());
                float rule = Templates.spacing(Book.read(item.file).template);
                List<List<Stroke>> lines = InkIndex.linesOf(ink, rule);
                // Lines that have not changed keep what was read before.
                java.util.Map<String, String> before = new java.util.HashMap<>();
                for (InkIndex.Entry e : InkIndex.read(index(item))) before.put(e.key, e.text);
                List<InkIndex.Entry> entries = new ArrayList<>();
                List<List<Stroke>> fresh = new ArrayList<>();
                for (List<Stroke> line : lines) {
                    String key = InkIndex.key(line);
                    if (!before.containsKey(key)) fresh.add(line);
                }
                Runnable keep = () -> {
                    for (List<Stroke> line : lines) {
                        String key = InkIndex.key(line), text = before.get(key);
                        if (text == null) continue;
                        float top = InkIndex.top(line);
                        entries.add(new InkIndex.Entry((int) (Math.max(0, top) / Book.PAGE_H), top, key, text));
                    }
                    try {
                        InkIndex.write(index(item), entries);
                    } catch (IOException ex) {
                        Log.e(TAG, "cannot keep the index", ex);
                    }
                };
                runOnUiThread(() -> Reader.read(this, fresh,
                        () -> Toast.makeText(this, "Fetching the handwriting reader (once)", Toast.LENGTH_LONG).show(),
                        texts -> thumbnails.execute(() -> {
                            for (int i = 0; i < fresh.size(); i++) before.put(InkIndex.key(fresh.get(i)), texts.get(i));
                            keep.run();
                            runOnUiThread(() -> {
                                words.remove(key(item));
                                if (!looking.isEmpty()) show(shelf);
                                readNext(stale, at + 1);
                            });
                        }),
                        why -> {
                            reading = false;
                            readerFailed = true;
                            Toast.makeText(this, why, Toast.LENGTH_LONG).show();
                        }));
            } catch (IOException | RuntimeException ex) {
                Log.e(TAG, "cannot read a notebook", ex);
                runOnUiThread(() -> readNext(stale, at + 1));
            }
        });
    }

    /** Debug only: reads one notebook's handwriting and logs what was read and how long it took. */
    private void probeReader(File folder) {
        try {
            List<List<Stroke>> lines = InkIndex.linesOf(Library.readInk(new File(folder, "ink.txt")),
                    Templates.spacing(Book.read(folder).template));
            long from = android.os.SystemClock.uptimeMillis();
            Log.i("InkleafRead", "lines: " + lines.size());
            Reader.read(this, lines, () -> Log.i("InkleafRead", "fetching the model"),
                    texts -> Log.i("InkleafRead", "read in " + (android.os.SystemClock.uptimeMillis() - from)
                            + " ms: " + texts),
                    why -> Log.i("InkleafRead", "failed: " + why));
        } catch (IOException | RuntimeException ex) {
            Log.e("InkleafRead", "cannot probe", ex);
        }
    }

    /** Everything about an item that the search looks through. */
    private String wordsOf(Library.Item item) {
        String key = key(item), found = words.get(key);
        if (found != null) return found;
        StringBuilder all = new StringBuilder(item.name);
        for (String tag : meta.tags(key)) all.append("\n#").append(tag);
        // A locked notebook is found by its name only.
        if (!item.pdf && !meta.locked(key)) {
            try {
                for (Book.Page page : Book.read(item.file).pages) all.append('\n').append(page.outline);
                for (Stroke s : Library.readInk(item.ink())) {
                    if (s.tool == Stroke.TEXT) all.append('\n').append(TextBox.unpack(s.payload).text);
                }
            } catch (IOException | RuntimeException ex) {
                Log.e(TAG, "cannot search a notebook", ex);
            }
            // What has been read from the handwriting.
            for (InkIndex.Entry e : InkIndex.read(index(item))) {
                // Once more without spaces: the reader can run words together or split them.
                all.append('\n').append(e.text).append('\n').append(e.text.replace(" ", ""));
            }
        }
        found = all.toString().toLowerCase();
        words.put(key, found);
        return found;
    }

    private List<Library.Item> shown(Library.Shelf which) {
        List<Library.Item> items = library.list(which);
        for (java.util.Iterator<Library.Item> i = items.iterator(); i.hasNext(); ) {
            Library.Item item = i.next();
            if ("*".equals(filter) && !meta.favourite(key(item))
                    || filter != null && filter.startsWith("#") && !meta.tags(key(item)).contains(filter.substring(1))
                    || filter != null && !"*".equals(filter) && !filter.startsWith("#")
                    && !meta.folder(key(item)).equals(filter)
                    || !looking.isEmpty() && !wordsOf(item).contains(looking)
                    && !wordsOf(item).contains(looking.replace(" ", ""))) i.remove();
        }
        if (prefs().getBoolean("byName", false)) items.sort((x, y) -> x.name.compareToIgnoreCase(y.name));
        return items;
    }

    private void show(Library.Shelf which) {
        closeSettings();
        shelf = which;
        for (int i = 0; i < 4; i++) {
            boolean selected = filter == null && i == which.ordinal();
            rows[i].setBackground(selected ? Ui.pane(this, dp(15)) : null);
            glyphs[i].tint(selected ? Ui.ACCENT : Ui.DIM);
            counts[i].setText(String.valueOf(library.list(Library.Shelf.values()[i]).size()));
        }
        sidebar();
        List<Library.Item> items = shown(which);
        title.setText(filter == null ? TITLES[which.ordinal()] : "*".equals(filter) ? "Favourites" : filter);
        order.setText(prefs().getBoolean("byName", false) ? "By name" : "Newest first");
        subtitle.setText(items.size() + (items.size() == 1 ? " item" : " items"));
        empty.setText(!looking.isEmpty() ? "Nothing matches" : which == Library.Shelf.TRASH || "*".equals(filter)
                ? "Nothing here" : "Tap + to start a notebook");
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        add.setVisibility(which == Library.Shelf.TRASH || "*".equals(filter) ? View.GONE : View.VISIBLE);
        emptyTrash.setVisibility(which == Library.Shelf.TRASH && !library.list(which).isEmpty()
                ? View.VISIBLE : View.GONE);
        grid.removeAllViews();
        // As many columns as fit: three upright, more sideways.
        int room = getResources().getDisplayMetrics().widthPixels - sideWidth - dp(16);
        int columns = Math.max(2, room / dp(155));
        grid.setColumnCount(columns);
        cardWidth = room / columns - dp(20);
        for (int i = 0; i < items.size(); i++) {
            View card = card(items.get(i), i / columns);
            grid.addView(card);
            card.setAlpha(0);
            card.setTranslationY(dp(18));
            card.animate().alpha(1).translationY(0).setStartDelay(Math.min(i, 9) * 28L).setDuration(420)
                    .setInterpolator(Ui.SPRING).start();
        }
    }

    private View card(Library.Item item, int row) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(10), dp(8), dp(10), dp(12));
        ImageView page = new ImageView(this);
        page.setScaleType(ImageView.ScaleType.FIT_XY);
        page.setBackgroundColor(Color.WHITE);
        page.setClipToOutline(true);
        page.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(14));
            }
        });
        page.setForeground(new Cover(item));
        page.setElevation(dp(4));
        if (snowOn()) {
            // Snow piled on top of the notebook, resting on its upper edge.
            float density = getResources().getDisplayMetrics().density;
            // The top row takes the heaviest snow; each row below gets less.
            float deep = Snow.depth(snowOpens()) * density * Math.max(0.4f, (float) Math.pow(0.7, row)), corner = dp(14), over = dp(2);
            // The pile reaches a little past each side and down the rounded corners.
            float icicle = deep * 1.3f;
            int below = Math.round(corner + icicle + dp(3));
            View pile = new View(this);
            pile.setBackground(new Snow.Pile(item.file.getName().hashCode(), deep, corner, over, icicle, density));
            pile.setElevation(dp(6));
            LinearLayout.LayoutParams on = new LinearLayout.LayoutParams(Math.round(cardWidth + 2 * over),
                    Math.round(deep) + below);
            on.bottomMargin = -below;
            on.leftMargin = -Math.round(over);
            card.addView(pile, on);
        }
        card.addView(page, new LinearLayout.LayoutParams(cardWidth, Math.round(cardWidth * 1.35f)));
        boolean locked = meta.locked(key(item));
        TextView name = Ui.text(this, (meta.favourite(key(item)) ? "\u2605 " : "") + item.name, 14, Ui.TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(dp(2), dp(9), 0, 0);
        card.addView(name, new LinearLayout.LayoutParams(cardWidth, -2));
        TextView date = Ui.text(this, (locked ? "Locked  \u00b7  " : "") + (item.pdf ? "PDF  ·  " : "")
                + DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(item.modified)), 12, Ui.DIM, false);
        date.setPadding(dp(2), 0, 0, 0);
        card.addView(date);
        card.setClickable(true);
        card.setOnClickListener(v -> unlocked(item, () -> {
            if (shelf == Library.Shelf.TRASH) itemMenu(item, page);
            else open(item, page);
        }));
        card.setOnLongClickListener(v -> {
            unlocked(item, () -> itemMenu(item, page));
            return true;
        });
        Ui.pressable(card);
        if (locked) {
            // Nothing of a locked notebook is shown.
            page.setBackgroundColor(0xFF2A2C33);
            page.setScaleType(ImageView.ScaleType.CENTER);
            page.setImageDrawable(new Ui.Glyph(this, Ui.Icon.LOCK, Ui.DIM, 40));
        } else thumbnails.execute(() -> {
            Bitmap picture = thumbnail(item, cardWidth, Math.round(cardWidth * 1.35f));
            if (picture != null) runOnUiThread(() -> page.setImageBitmap(picture));
        });
        return card;
    }

    /** A fine edge round each card; notebooks also get a coloured spine, so they read as books. */
    private final class Cover extends android.graphics.drawable.Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean book;
        private final int spine;

        Cover(Library.Item item) {
            book = !item.pdf;
            int[] spines = {0xFF6E80E8, 0xFF3FB5A0, 0xFFEE8A66, 0xFFAB75E8, 0xFF4F9FE6};
            spine = spines[Math.floorMod(item.file.getName().hashCode(), spines.length)];
        }

        @Override
        public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height(), r = dp(14);
            if (book) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(spine);
                c.drawRect(0, 0, dp(11), h, paint);
                paint.setColor(0x22000000);
                c.drawRect(dp(11), 0, dp(13), h, paint);
            }
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            paint.setColor(0x30FFFFFF);
            c.drawRoundRect(1, 1, w - 1, h - 1, r, r, paint);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private static Bitmap thumbnail(Library.Item item, int width, int height) {
        try {
            Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            if (item.pdf) {
                try (ParcelFileDescriptor f = ParcelFileDescriptor.open(item.file, ParcelFileDescriptor.MODE_READ_ONLY);
                     PdfRenderer renderer = new PdfRenderer(f);
                     PdfRenderer.Page page = renderer.openPage(0)) {
                    int h = Math.round(width * (float) page.getHeight() / page.getWidth());
                    android.graphics.Rect to = new android.graphics.Rect(0, 0, width, Math.min(h, height));
                    page.render(b, to, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                }
            } else {
                Canvas c = new Canvas(b);
                Book book = Book.read(item.file);
                if (!book.cover.isEmpty()) {
                    Templates.cover(c, book.cover, width, height);
                } else {
                    c.drawColor(book.paper);
                    c.scale(width / 1200f, width / 1200f);
                    Book.Page first = book.pages.get(0);
                    Bitmap under = null;
                    if (!first.pdf.isEmpty()) {
                        PdfPages sheets = new PdfPages(item.file, width, () -> { });
                        under = sheets.make(first.pdf, first.pdfPage, width);
                        sheets.close();
                    }
                    new PageArt().draw(c, book, 0, Library.readInk(item.ink()), under);
                }
            }
            return b;
        } catch (IOException | RuntimeException ex) {
            Log.e(TAG, "no thumbnail", ex);
            return null;
        }
    }

    private void open(Library.Item item, View from) {
        Intent i = new Intent(this, item.pdf ? ReaderActivity.class : EditorActivity.class);
        i.putExtra("path", item.file.getPath());
        // Passed on for tests driven from adb (ignored outside debug builds).
        if (getIntent().getExtras() != null) i.putExtras(getIntent().getExtras());
        // Opened from a search, a notebook goes to the first place that matched.
        if (!looking.isEmpty()) i.putExtra("find", looking);
        startActivity(i, ActivityOptions.makeScaleUpAnimation(from, 0, 0, from.getWidth(), from.getHeight()).toBundle());
    }

    private View menuRow(Popover popover, String label, int color, Runnable action) {
        TextView t = Ui.text(this, label, 16, color, false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setOnClickListener(v -> {
            popover.close();
            action.run();
        });
        Ui.pressable(t);
        popover.panel.addView(t, new LinearLayout.LayoutParams(-1, dp(48)));
        return t;
    }

    /**
     * A locked notebook opens to the owner's face where the tablet offers it, else after the
     * tablet's own lock screen, or Inkleaf's number if the tablet has no lock or that is turned down.
     */
    private void unlocked(Library.Item item, Runnable then) {
        if (!meta.locked(key(item))) {
            then.run();
            return;
        }
        if (!FaceUnlock.available(this)) {
            askPassword(then);
            return;
        }
        Popover p = Popover.show(this, null, 320);
        p.panel.setPadding(Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 12));
        p.panel.addView(Ui.text(this, "Locked", 19, Ui.TEXT, true));
        TextView words = Ui.text(this, "Look at the tablet", 15, Ui.DIM, false);
        words.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        p.panel.addView(words);
        android.os.CancellationSignal camera = new android.os.CancellationSignal();
        faceCheck = camera;
        boolean[] over = {false};
        // Closing the panel by any route stops the camera.
        p.onClose = () -> {
            over[0] = true;
            camera.cancel();
        };
        menuRow(p, "Use the password instead", Ui.ACCENT, () -> askPassword(then));
        FaceUnlock.look(this, camera, why -> {
            if (over[0]) return;
            if (why == null) {
                p.close();
                // After the panel has gone, so that a menu has the shelf to frost.
                getWindow().getDecorView().postDelayed(then, 180);
            } else {
                words.setText(why);
            }
        });
    }

    /** Stops the camera of a face check in progress. */
    private android.os.CancellationSignal faceCheck;

    @Override
    protected void onPause() {
        snow.resumed(false);
        // Leaving the shelf must not leave the camera on.
        if (faceCheck != null && !faceCheck.isCanceled()) {
            faceCheck.cancel();
            Popover.dismiss();
        }
        faceCheck = null;
        super.onPause();
    }

    @SuppressWarnings("deprecation")
    private void askPassword(Runnable then) {
        android.app.KeyguardManager guard = getSystemService(android.app.KeyguardManager.class);
        Intent ask = guard.isDeviceSecure()
                ? guard.createConfirmDeviceCredentialIntent("Unlock note", "Show it is you to open this locked note")
                : null;
        if (ask == null) {
            askNumber(then);
            return;
        }
        afterUnlock = then;
        try {
            startActivityForResult(ask, UNLOCK);
        } catch (android.content.ActivityNotFoundException none) {
            afterUnlock = null;
            askNumber(then);
        }
    }

    private void askNumber(Runnable then) {
        Dialogs.number(this, "Number to unlock", "Unlock", typed -> {
            if (meta.pinIs(typed)) then.run();
            else Toast.makeText(this, "Wrong number", Toast.LENGTH_SHORT).show();
        });
    }

    private void lock(Library.Item item) {
        String key = key(item);
        if (meta.locked(key) || meta.hasPin()) {
            attempt(() -> {
                meta.locked(key, !meta.locked(key));
                meta.save();
            });
            return;
        }
        Dialogs.number(this, "Choose a number for locked notes", "Next", first -> Dialogs.number(this,
                "Type it again", "Lock", second -> {
                    if (!first.equals(second)) {
                        Toast.makeText(this, "The two numbers differ", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    attempt(() -> {
                        meta.pin(first);
                        meta.locked(key, true);
                        meta.save();
                    });
                }));
    }

    private void folderChoice(Library.Item item, View anchor) {
        Popover p = Popover.show(this, anchor, 250);
        String key = key(item);
        List<String> names = new ArrayList<>(meta.folders());
        names.add(0, "");
        for (String folder : names) {
            menuRow(p, folder.isEmpty() ? "No folder" : folder,
                    folder.equals(meta.folder(key)) ? Ui.ACCENT : Ui.TEXT, () -> attempt(() -> {
                        meta.folder(key, folder);
                        meta.save();
                    }));
        }
        menuRow(p, "New folder", Ui.BLUE, () -> askName("New folder", "", "Move there", name -> {
            meta.makeFolder(name);
            meta.folder(key, name);
            meta.save();
            show(shelf);
        }));
    }

    private void addMenu() {
        Popover p = Popover.show(this, add, 290);
        menuRow(p, "New notebook", Ui.TEXT, () -> NoteSheet.show(this, (name, book) -> attempt(() -> {
            Library.Item made = library.create(name);
            book.write(made.file);
            fresh = made;
            if (filter != null) {
                meta.folder(key(made), filter);
                meta.save();
            }
            if (shelf == Library.Shelf.PDFS) shelf = Library.Shelf.ALL;
        }, () -> {
            // The notebook just made opens at once.
            Library.Item made = fresh;
            fresh = null;
            if (made != null) open(made, add);
        })));
        menuRow(p, "Import a PDF, picture or text", Ui.TEXT, () -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            String openXml = "application/vnd.openxmlformats-officedocument.";
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/pdf", "image/*", "text/*", "application/octet-stream", "application/zip",
                    "application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint",
                    openXml + "wordprocessingml.document", openXml + "spreadsheetml.sheet",
                    openXml + "presentationml.presentation"});
            startActivityForResult(i, PICK_PDF);
        });
        menuRow(p, "Import an Inkleaf file", Ui.TEXT, () -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            // ".inkleaf" has no type of its own, so everything is offered and the name is checked after.
            i.setType("*/*");
            startActivityForResult(i, PICK_OWN);
        });
    }

    private void itemMenu(Library.Item item, View anchor) {
        Popover p = Popover.show(this, anchor, 270);
        if (shelf == Library.Shelf.TRASH) {
            menuRow(p, "Restore", Ui.ACCENT, () -> attempt(() -> {
                String from = key(item);
                meta.move(from, library.restore(item).getName());
                meta.save();
            }));
            menuRow(p, "Delete forever", Ui.DANGER, () -> Dialogs.confirm(this, "Delete forever?",
                    "\u201c" + item.name + "\u201d will be gone for good. " + KEPT_ELSEWHERE, "Delete",
                    () -> erase(java.util.Collections.singletonList(item))));
        } else {
            if (item.pdf) menuRow(p, "Write on a copy", Ui.TEXT, () -> importFiles(
                    java.util.Collections.singletonList(Uri.fromFile(item.file)), "application/pdf", null,
                    item.name, true));
            menuRow(p, "Rename", Ui.TEXT, () -> askName("Rename", item.name, "Save",
                    name -> {
                        String from = key(item);
                        meta.move(from, library.rename(item, name).getName());
                        meta.save();
                        words.clear();
                        show(shelf);
                    }));
            String key = key(item);
            menuRow(p, meta.favourite(key) ? "Remove from favourites" : "Add to favourites", Ui.TEXT,
                    () -> attempt(() -> {
                        meta.favourite(key, !meta.favourite(key));
                        meta.save();
                    }));
            menuRow(p, "Move to folder", Ui.TEXT, () -> folderChoice(item, anchor));
            menuRow(p, "Tags", Ui.TEXT, () -> Dialogs.ask(this, "Tags, separated by commas",
                    String.join(", ", meta.tags(key)), "Save", typed -> attempt(() -> {
                        meta.tags(key, java.util.Arrays.asList(typed.split(",")));
                        meta.save();
                        words.clear();
                    })));
            menuRow(p, meta.locked(key) ? "Remove lock" : "Lock", Ui.TEXT, () -> lock(item));
            menuRow(p, "Export", Ui.TEXT, () -> unlocked(item, () -> exportMenu(item, anchor)));
            menuRow(p, "Move to Recently deleted", Ui.DANGER, () -> attempt(() -> {
                String from = key(item);
                meta.move(from, "trash/" + library.delete(item).getName());
                meta.save();
            }));
        }
    }

    private static final String KEPT_ELSEWHERE =
            "Safety copies and backups made earlier still have what they held.";

    private void askEmptyTrash() {
        List<Library.Item> all = library.list(Library.Shelf.TRASH);
        if (all.isEmpty()) return;
        Runnable ask = () -> Dialogs.confirm(this, "Empty Recently deleted?",
                (all.size() == 1 ? "1 item" : all.size() + " items") + " will be gone for good. " + KEPT_ELSEWHERE,
                "Empty", () -> erase(all));
        // A locked note is not thrown away without its lock being opened.
        for (Library.Item item : all) {
            if (meta.locked(key(item))) {
                unlocked(item, ask);
                return;
            }
        }
        ask.run();
    }

    private void erase(List<Library.Item> items) {
        attempt(() -> {
            for (Library.Item item : items) {
                String key = key(item);
                library.erase(item);
                meta.forget(key);
                // The words read from its handwriting go too.
                new File(new File(getFilesDir(), "index"), item.file.getName() + ".txt").delete();
            }
            meta.save();
            words.clear();
        });
    }

    private void exportMenu(Library.Item item, View anchor) {
        Popover p = Popover.show(this, anchor, 270);
        menuRow(p, "As a PDF", Ui.TEXT, () -> exportTo(item, AS_PDF, "application/pdf", ".pdf"));
        // An imported PDF is only a PDF until something is written on a copy of it.
        if (item.pdf) return;
        menuRow(p, "As pictures (zip)", Ui.TEXT, () -> exportTo(item, AS_PICTURES, "application/zip", " pages.zip"));
        menuRow(p, "As an Inkleaf file", Ui.TEXT,
                () -> exportTo(item, AS_INKLEAF, "application/octet-stream", ".inkleaf"));
    }

    private void exportTo(Library.Item item, int kind, String type, String ending) {
        exporting = item;
        exportKind = kind;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(type);
        i.putExtra(Intent.EXTRA_TITLE, item.name.trim().replaceAll("[^\\p{L}\\p{N} ._()-]", "_") + ending);
        startActivityForResult(i, SAVE_EXPORT);
    }

    private void export(Uri to) {
        Library.Item item = exporting;
        int kind = exportKind;
        if (item == null) return;
        List<String> tags = meta.tags(key(item));
        Toast.makeText(this, "Exporting\u2026", Toast.LENGTH_SHORT).show();
        thumbnails.execute(() -> {
            String said = "Saved";
            try (java.io.OutputStream out = getContentResolver().openOutputStream(to)) {
                if (item.pdf) java.nio.file.Files.copy(item.file.toPath(), out);
                else if (kind == AS_PDF) Export.pdf(item.file, out);
                else if (kind == AS_PICTURES) Export.pictures(item.file, out);
                else NoteFile.write(item.file, tags, out);
            } catch (IOException | RuntimeException | OutOfMemoryError ex) {
                Log.e(TAG, "export failed", ex);
                said = "The export did not work";
            }
            final String message = said;
            runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
        });
    }

    private interface FileWork { void run() throws IOException; }

    private Library.Item fresh;

    private void attempt(FileWork work) {
        attempt(work, null);
    }

    private void attempt(FileWork work, Runnable after) {
        try {
            work.run();
        } catch (IOException ex) {
            Log.e(TAG, "file operation failed", ex);
            Toast.makeText(this, "That did not work", Toast.LENGTH_SHORT).show();
            fresh = null;
        }
        show(shelf);
        if (after != null) after.run();
    }

    private interface Named { void with(String name) throws IOException; }

    private void askName(String heading, String initial, String action, Named done) {
        Dialogs.ask(this, heading, initial, action, name -> attempt(() -> done.with(name)));
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == UNLOCK && afterUnlock != null) {
            Runnable then = afterUnlock;
            afterUnlock = null;
            // Once this screen is back in front, so that a menu has something to frost.
            getWindow().getDecorView().post(result == RESULT_OK ? then : () -> askNumber(then));
        }
        if (result == RESULT_OK && data != null && request == CloudSheet.PICK_ACCOUNT) {
            String account = data.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME);
            if (account != null) getWindow().getDecorView().post(() -> CloudSheet.chosen(this, account));
        }
        if (result == RESULT_OK && data != null && request == SAVE_BACKUP) backUp(data.getData());
        if (result == RESULT_OK && data != null && request == SAVE_EXPORT) export(data.getData());
        if (result == RESULT_OK && data != null && request == OPEN_BACKUP) restoreFrom(data.getData());
        if (request == PICK_PDF && result == RESULT_OK && data != null) {
            List<Uri> files = java.util.Collections.singletonList(data.getData());
            importFiles(files, null, null, Imports.nameOf(this, data.getData()), false);
        }
        if (request == PICK_OWN && result == RESULT_OK && data != null) {
            if (Imports.own(this, data.getData())) {
                importFiles(java.util.Collections.singletonList(data.getData()), null, null,
                        Imports.nameOf(this, data.getData()), true);
            } else {
                Toast.makeText(this, "That is not an Inkleaf file (its name ends in .inkleaf)", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void backUp(Uri to) {
        Toast.makeText(this, "Backing up\u2026", Toast.LENGTH_SHORT).show();
        thumbnails.execute(() -> {
            String said = "Encrypted backup saved";
            String pass = BackupKey.kept(this);
            try (java.io.OutputStream out = pass == null ? null
                    : Sealed.seal(getContentResolver().openOutputStream(to), pass.toCharArray())) {
                if (out == null) throw new IOException("no passphrase");
                Backup.write(getFilesDir(), out);
            } catch (IOException | RuntimeException ex) {
                Log.e(TAG, "backup failed", ex);
                said = "The backup did not work";
            }
            final String message = said;
            runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
        });
    }

    /** Adds back, from the newest safety copy, whatever is no longer here. */
    private void bringBack() {
        File[] copies = Backup.copies(getFilesDir());
        if (copies.length == 0) {
            Toast.makeText(this, "No safety copy yet", Toast.LENGTH_SHORT).show();
        } else restoreFrom(Uri.fromFile(copies[copies.length - 1]));
    }

    private void restoreFrom(Uri from) {
        BackupKey.restore(this, () -> getContentResolver().openInputStream(from), n -> {
            meta = new Meta(getFilesDir());
            words.clear();
            show(shelf);
            Toast.makeText(this, n < 0 ? "That file could not be restored"
                    : n == 0 ? "Nothing was missing" : "Brought back " + n, Toast.LENGTH_LONG).show();
        });
    }

    /** A new notebook holding the pages of the given files (or of the shared words). */
    private void importFiles(List<Uri> files, String type, CharSequence words, String name, boolean thenOpen) {
        View loading = loading("Importing \u201c" + name + "\u201d\u2026");
        thumbnails.execute(() -> {
            Library.Item item = null;
            String trouble = null;
            List<String> tags = new ArrayList<>();
            try {
                item = library.create(name);
                if (files.size() == 1 && Imports.own(this, files.get(0))) {
                    try (java.io.InputStream in = getContentResolver().openInputStream(files.get(0))) {
                        tags = NoteFile.read(in, item.file, Imports.screen());
                    }
                    item = library.item(item.file);
                } else {
                    Book book = new Book();
                    if (files.isEmpty()) Imports.addText(words, item.file, book);
                    for (Uri uri : files) Imports.add(this, uri, type, item.file, book);
                    book.write(item.file);
                }
            } catch (Imports.NeedsDrive ex) {
                trouble = "Sign in to Google Drive (left column) to import Word, PowerPoint or Excel files";
            } catch (Drive.SignedOut ex) {
                trouble = ex.getMessage();
            } catch (Imports.Unsupported ex) {
                trouble = "That kind of file cannot be turned into pages yet";
            } catch (IOException | RuntimeException | OutOfMemoryError ex) {
                Log.e(TAG, "import failed", ex);
                trouble = "Could not import that file";
            }
            // A notebook that did not get its pages is not left behind.
            if (trouble != null && item != null) {
                File[] parts = item.file.listFiles();
                if (parts != null) for (File f : parts) f.delete();
                item.file.delete();
            }
            final Library.Item made = item;
            final String said = trouble;
            final List<String> asked = tags;
            runOnUiThread(() -> {
                ((android.view.ViewGroup) loading.getParent()).removeView(loading);
                if (said == null && !asked.isEmpty()) {
                    attempt(() -> {
                        meta.tags(key(made), asked);
                        meta.save();
                    });
                }
                LibraryActivity.this.words.clear();
                show(shelf);
                if (said != null) Toast.makeText(this, said, Toast.LENGTH_LONG).show();
                else if (thenOpen) open(made, add);
            });
        });
    }

    /** A screen over everything that says work is going on; it takes the touches until it is removed. */
    private View loading(String doing) {
        Popover.dismiss();
        android.widget.LinearLayout cover = new android.widget.LinearLayout(this);
        cover.setOrientation(android.widget.LinearLayout.VERTICAL);
        cover.setGravity(android.view.Gravity.CENTER);
        cover.setBackgroundColor(0xE6000000);
        cover.setClickable(true);
        cover.setElevation(Ui.dp(this, 30));
        android.widget.ProgressBar wheel = new android.widget.ProgressBar(this);
        wheel.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.BLUE));
        cover.addView(wheel, new android.widget.LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        android.widget.TextView said = Ui.text(this, doing, 16, Ui.TEXT, false);
        said.setGravity(android.view.Gravity.CENTER);
        said.setPadding(Ui.dp(this, 40), Ui.dp(this, 16), Ui.dp(this, 40), 0);
        cover.addView(said);
        ((android.view.ViewGroup) findViewById(android.R.id.content)).addView(cover, -1, -1);
        return cover;
    }

    /** Files and words other apps send here, through "share" or "open with". */
    private void receive(Intent in) {
        // For an agent on the PC (FORMAT.md): a file it has put in the app's cache/inbox.
        String note = in.getStringExtra("importNote");
        if (note != null && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            in.removeExtra("importNote");
            File file = new File(new File(getCacheDir(), "inbox"), new File(note).getName());
            if (file.isFile()) {
                importFiles(java.util.Collections.singletonList(Uri.fromFile(file)), null, null,
                        file.getName().replace(".inkleaf", ""), false);
            }
            return;
        }
        // The other way, to read a notebook or check an export: everything Export makes, in cache/outbox.
        String wanted = in.getStringExtra("exportNote");
        if (wanted != null && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            in.removeExtra("exportNote");
            File folder = library.item(new File(new File(getFilesDir(), "notebooks"), new File(wanted).getName())).file;
            File out = new File(getCacheDir(), "outbox");
            out.mkdirs();
            if (folder.isDirectory() && !meta.locked(folder.getName())) thumbnails.execute(() -> {
                try (java.io.OutputStream pdf = new java.io.FileOutputStream(new File(out, "note.pdf"));
                     java.io.OutputStream pictures = new java.io.FileOutputStream(new File(out, "pages.zip"));
                     java.io.OutputStream own = new java.io.FileOutputStream(new File(out, "note.inkleaf"))) {
                    Export.pdf(folder, pdf);
                    Export.pictures(folder, pictures);
                    NoteFile.write(folder, meta.tags(folder.getName()), own);
                    Log.i(TAG, "exported " + folder.getName());
                } catch (IOException | RuntimeException ex) {
                    Log.e(TAG, "export failed", ex);
                }
            });
            return;
        }
        String action = in.getAction();
        List<Uri> files = new ArrayList<>();
        if (Intent.ACTION_VIEW.equals(action) && in.getData() != null) {
            files.add(in.getData());
        } else if (Intent.ACTION_SEND.equals(action)) {
            Uri one = in.getParcelableExtra(Intent.EXTRA_STREAM);
            if (one != null) files.add(one);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> many = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (many != null) files.addAll(many);
        } else {
            return;
        }
        CharSequence words = in.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (files.isEmpty() && words == null) return;
        String name = files.isEmpty() ? "Shared text" : Imports.nameOf(this, files.get(0));
        // Handled once: turning the tablet or coming back must not import it again.
        setIntent(new Intent(this, LibraryActivity.class));
        // With several kinds together, each file's own kind is asked for.
        String type = files.size() == 1 ? in.getType() : null;
        if (type != null && type.contains("*")) type = null;
        importFiles(files, type, words, name, true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receive(intent);
    }
}
