# Inkleaf Notes

A light handwriting notebook for Android tablets with a pen, built for a 4 GB Huawei MatePad SE 11.
Free for non-commercial use, with the source open to read and change.

**[Home page](https://roboticsmsm.github.io/inkleaf/)** · **[Download the APK](https://github.com/roboticsMSM/inkleaf/releases/latest)** ·
**[User guide](https://roboticsmsm.github.io/inkleaf/guide.html)** · **[File format](FORMAT.md)** · **[Privacy](https://roboticsmsm.github.io/inkleaf/privacy.html)**

> **Made almost entirely by AI.** Nearly all of the code, drawings and documentation were written by
> [Claude Code](https://claude.com/claude-code), Anthropic's AI coding tool, over two days. The person who publishes it
> described what they wanted and tried it on their tablet. No programmer has reviewed the code line by line.

![Home screen](docs/img/home.png)

## Features
Ball, fountain, felt-tip and brush pens, pencils, highlighter, tape; two-finger undo and three-finger redo; snapping
shapes and chemistry stamps; lasso, ruler, zoom writing box; text boxes, pictures, stickers, page links, templates;
writing on PDFs; export to PDF, pictures or `.inkleaf`; handwriting search and to-text; tape quiz and flashcards; tabs
and split screen; audio that replays your writing; translation; locked notes; passphrase-encrypted backups.

## Google Drive
One tap: Settings > Google Drive > Sign in with Google. Details, and what your own build needs:
[user guide](https://roboticsmsm.github.io/inkleaf/guide.html#drive).

## Speed
On a Huawei MatePad SE 11 (Kirin 710, 4 GB RAM, HarmonyOS 2.0.0), cold start, middle of six: **Inkleaf 0.39 s,
Huawei Notes 0.53 s**. How it was measured, and more figures: [home page](https://roboticsmsm.github.io/inkleaf/#speed).

## Limitations
The
main limits: **pressure and tilt are untested** (no hardware for it), only **one tablet** has been tested, it needs
**Android 10+ on 64-bit ARM**, **Google Drive needs Google Play services or microG**, and handwriting is read as **English only**.

## Building
See [Build it yourself](https://roboticsmsm.github.io/inkleaf/guide.html#build). In short, with the Android SDK, a JDK
and Python, in Git Bash:

    python -I tools/fetch.py third_party/ink com.google.mlkit:digital-ink-recognition:19.0.0
    python -I tools/fetch.py build/translate com.google.mlkit:translate:17.0.3
    mkdir -p third_party/translate && cp build/translate/com.google.mlkit__translate-*.aar third_party/translate/
    ANDROID_HOME=/path/to/Android/Sdk bash build.sh notes --install

`bash tools/test.sh` runs the logic tests on the PC.

## Licence
[PolyForm Noncommercial 1.0.0](LICENSE): any non-commercial use is allowed, commercial use is not covered. That makes it
"source-available" rather than "open source" in the strict sense. Libraries keep their own terms ([NOTICE](NOTICE.md)).
