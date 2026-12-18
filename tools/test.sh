#!/usr/bin/env bash
# The logic tests, on a PC with a JDK. Run from anywhere.
cd "$(dirname "$0")/.."
J=notes/src/main/java/com/inkleaf/notes; rm -rf build/notestest; mkdir -p build/notestest
javac -encoding UTF-8 -d build/notestest $J/Stroke.java $J/History.java $J/Tidy.java $J/Lasso.java $J/Library.java $J/Shapes.java $J/ShapeEdit.java $J/Chem.java $J/Book.java $J/TextBox.java $J/Meta.java $J/Backup.java $J/Sealed.java $J/Claude.java $J/Office.java $J/Json.java $J/NoteFile.java $J/Card.java $J/Link.java $J/InkIndex.java $J/Marks.java $J/ZoomBox.java $J/Chunks.java $J/Scribble.java $(ls $J/Study.java $J/Sums.java $J/Ruler.java 2>/dev/null) notes/src/test/*.java || exit 1
for t in $(cd notes/src/test; ls *Test.java | sed 's/.java//'); do echo "$t: $(java -cp build/notestest com.inkleaf.notes.$t | grep -E 'FAIL|PASSED|Exception' | head -8)"; done
