# The Inkleaf format manual (`.inkleaf`, version 1)

How to **make** a notebook that Inkleaf can open, and how to **read** one that Inkleaf has exported.
Written for people and for AI assistants. The code is the authority: `notes/src/main/java/com/inkleaf/notes/`
(`NoteFile`, `Stroke`, `TextBox`, `Link`, `Book`, `Card`).

## In plain words
- A `.inkleaf` file is an ordinary zip with a different ending. Inside is one text file, `notebook.json`, and a folder
  `files/` with any pictures, PDFs and recordings.
- **To bring notes in:** write `notebook.json` (you only need to write words; Inkleaf lays them out), zip it, and open
  it with Inkleaf: the **+** button, then **Import an Inkleaf file**.
- **To take notes out:** on the home screen, hold a notebook, choose **Export**, then **As an Inkleaf file**.
- An exported file holds **everything in the notebook, including its audio recordings**. Check that before you send
  one to someone.
- Favourites, folders, locks and the PIN do not travel. Tags do. A recording's sound travels, but not the timing that
  replays your writing with it.

## The container
| Entry | What it is |
|---|---|
| `notebook.json` | UTF-8 JSON, at the top level of the zip. Required. At most 40 MB. |
| `files/<name>` | A picture (`.png .jpg .jpeg .webp`), a PDF, or a recording (`.m4a`). The name is plain: no folders, at most 120 characters. Anything else is ignored. |

The whole file may unpack to at most 400 MB.

## `notebook.json`: the top level
| Key | Type | Default | Meaning |
|---|---|---|---|
| `format` | string | required | Must be `"inkleaf"`. |
| `version` | number | 1 | A file with a higher version than the app knows is refused. |
| `name` | string | `"Imported"` | The notebook's name. |
| `template` | string | `"ruled"` | Paper for every page that does not say otherwise (list below). |
| `paper` | `"#RRGGBB"` | white | Paper colour. |
| `cover` | string | `""` | Empty shows page 1. Otherwise `"pattern#RRGGBB"`. |
| `tags` | list of strings | none | |
| `pages` | list | one blank page | See below. |
| `cards` | list of `{"front","back"}` | none | Flashcards. |
| `ink` | list of strings | none | Exact strokes (exports use this; see "Reading an export"). |
| `typed` | list of `{"page","text"}` | written on export | The typed words again, for reading only. Ignored on import. |

Templates: `blank ruled wide narrow dotted graph-small graph-medium graph grid handwriting letter chinese music todo
meeting weekly monthly timeplan swot tasks mistakes reading cornell points`.

## A page
| Key | Meaning |
|---|---|
| `content` | Words for Inkleaf to lay out, top to bottom. Long text runs on to new pages by itself. |
| `items` | Things you place yourself, at `x`, `y`. |
| `template` | This page's own paper. |
| `bookmark` | `true` bookmarks the page. |
| `outline` | A name for the page in the outline list. |
| `pdf`, `pdfPage` | `"files/a.pdf"` and a page number (0 is the first): write over that PDF page. |

## Writing words: `content`
Never work out coordinates for text.

| `type` | Fields |
|---|---|
| `text` (default), `heading`, `subheading` | `text`; optional `bold`, `size` (12 to 120; body text is 34), `color` |
| `bullet`, `number` | `text`; numbers count up while they follow each other |
| `question` | `q`, `a` (the answer is covered with tape) |
| `gap` | `height` |

Inside any text:

| Write | Get |
|---|---|
| `{{words}}` | A blank: the words are covered with tape. Tap to peek; the tape quiz asks them in order. |
| `==words==` | Highlighted words. |
| `\n` | A new line. |

## Placing things: `items`
A page is **1200 wide and 1780 tall**; `0,0` is the top left corner of the page it is listed under.

| `type` | Fields |
|---|---|
| `text` | `x`, `y`, `width`, `size`, `text`, optional `bold`, `italic`, `color`, `back` (a sticky note's colour) |
| `image` | `file` (`"files/name.png"`, which must be in the zip), `x`, `y`, `width`, `height` |
| `sticker` | `name` (`star heart tick cross question alert arrow pin flag bulb smile circle important revise exam done doubt learn`), `x`, `y`, `width` |
| `stroke` | `tool` (`ball fountain felt brush hb 2b highlighter marker shape tape`), `color`, `weight` (1 is medium), `points`: `[x1,y1,x2,y2,…]`, two points or more |
| `link` | `page` (1 is the first), `label`, `x`, `y`: a tappable link within the notebook |

Colours are `"#RRGGBB"`, or `"#AARRGGBB"` for see-through ink (`AA` is how solid it is).

## A complete example
```json
{
  "format": "inkleaf", "version": 1,
  "name": "The water cycle",
  "template": "ruled", "paper": "#FFFFFF",
  "tags": ["science"],
  "cards": [{"front": "Evaporation", "back": "Water turning into vapour"}],
  "pages": [
    { "bookmark": true, "outline": "The water cycle",
      "content": [
        {"type": "heading", "text": "The water cycle"},
        {"type": "text", "text": "Rain is {{precipitation}}, and ==the sun drives the cycle==."},
        {"type": "question", "q": "What do plants give off water by?", "a": "transpiration"},
        {"type": "bullet", "text": "A bullet point"}
      ],
      "items": [
        {"type": "sticker", "name": "exam", "x": 800, "y": 90},
        {"type": "stroke", "tool": "fountain", "color": "#1967C0", "points": [100, 1500, 300, 1540, 500, 1500]}
      ] }
  ]
}
```

Pack it (the script also picks up the files the JSON names, from beside it):
```
python -I tools/make_note.py note.json out.inkleaf
```
Or zip it by hand: `notebook.json` at the top, other files under `files/`, then rename `.zip` to `.inkleaf`.

## Reading an export
An exported file has the same shape. `pages` carry only their settings (no `content` or `items`): everything written,
typed or placed is in `ink`, one string per thing, in drawing order. `typed` repeats the typed text with page numbers
(the first page is 1). **Handwriting is strokes, not text**: it is not in `typed`.

### One `ink` line
Fields separated by single spaces:

```
tidied color weight tool round [payload] x y p  x y p  x y p …
```

| Field | Meaning |
|---|---|
| `tidied` | `1` if Tidy has moved this stroke (it is never tidied again), else `0`. |
| `color` | A signed 32-bit ARGB number. `-16777216` is solid black. |
| `weight` | Thickness multiplier (about 0.4 to 2.5 for pens). |
| `tool` | The number below. Numbers are only ever added, never renumbered. |
| `round` | Depends on the tool; see below. |
| `payload` | Only for tools 9, 10 and 12: base64 of UTF-8 text, followed by one extra `=` (strip exactly one before decoding). |
| `x y p` | A point. `x` is 0 to 1200. `y` counts down the whole notebook: page number (from 0) × 1780 + position on the page. `p` is pen pressure; this pen always reports 0.15. |

| `tool` | Name | `round` |
|---|---|---|
| 0 | ball | unused |
| 1 | fountain | below zero: minus the zoom it was written at; otherwise unused |
| 2 | felt | 0 square nib to 0.1 fully round |
| 3 | brush | as fountain |
| 4, 5 | HB, 2B pencil | unused |
| 6, 7 | highlighter, marker | unused |
| 8 | shape | 1 or more: strokes with the same number are one stamp |
| 9 | picture or sticker | unused |
| 10 | text box | unused |
| 11 | tape | -1: continues the blank of the tape before it |
| 12 | link | unused |

A picture, text box or link has two points: the top left and bottom right of its box.

**Widths are worked out when a page is drawn, not stored.** Ball and felt are even; fountain and brush change with how
fast the pen moved (the distance between points). That is why the "Even / Lively" fountain setting changes old
fountain writing too.

### Payloads
- **Picture:** a file name in `files/`. **Sticker:** `sticker:<name>`.
- **Text box:** eight fields separated by tabs: width, size, style (three digits, each 0 or 1: bold, italic,
  underline), alignment (0 left, 1 centre, 2 right), list (0 none, 1 bullets, 2 numbers, 3 letters), indent, sticky
  note colour (signed ARGB, 0 for none), then the text (may hold new lines).
- **Link:** three fields separated by tabs: the other notebook's folder name (empty for this one), page (from 0), label.

### Importing an export again
`ink` is read back exactly. A file may use `ink`, `content` and `items` together. If strokes lie below the last page
listed, pages are added for them.

## Putting a file on the tablet from the PC (for an agent with adb)
Check the tablet's front app first: never interrupt the owner. The `--es` hooks work only on debug builds.
```
adb push out.inkleaf /data/local/tmp/n.inkleaf
adb shell "run-as com.inkleaf.notes sh -c 'mkdir -p cache/inbox && cat /data/local/tmp/n.inkleaf > cache/inbox/n.inkleaf'"
adb shell rm /data/local/tmp/n.inkleaf
adb shell am start -n com.inkleaf.notes/.LibraryActivity --es importNote n.inkleaf
```
Export a notebook for reading (PDF, page pictures and `.inkleaf` appear in `cache/outbox`):
```
adb shell am start -n com.inkleaf.notes/.LibraryActivity --es exportNote <notebook folder>
adb exec-out run-as com.inkleaf.notes cat cache/outbox/note.inkleaf > note.inkleaf
```
In Git Bash set `MSYS_NO_PATHCONV=1` first.
