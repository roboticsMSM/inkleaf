package com.inkleaf.notes;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.textservice.SentenceSuggestionsInfo;
import android.view.textservice.SpellCheckerSession;
import android.view.textservice.SuggestionsInfo;
import android.view.textservice.TextInfo;
import android.view.textservice.TextServicesManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Asks the tablet's own spelling checker about lines of text that were read from handwriting. */
final class Speller {
    private static final String TAG = "InkleafSpell";

    /** A doubtful word, the line it is on, and what it might have been. */
    static final class Miss {
        final int line;
        final String word, guesses;

        Miss(int line, String word, String guesses) {
            this.line = line;
            this.word = word;
            this.guesses = guesses;
        }
    }

    static void check(Context context, List<String> lines, Consumer<List<Miss>> done, Consumer<String> failed) {
        TextServicesManager manager = (TextServicesManager) context.getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE);
        Handler main = new Handler(Looper.getMainLooper());
        final SpellCheckerSession[] session = new SpellCheckerSession[1];
        final boolean[] over = {false};
        Runnable giveUp = () -> {
            if (over[0]) return;
            over[0] = true;
            session[0].close();
            failed.accept("The spelling checker did not answer");
        };
        SpellCheckerSession.SpellCheckerSessionListener listener = new SpellCheckerSession.SpellCheckerSessionListener() {
            @Override
            public void onGetSuggestions(SuggestionsInfo[] results) {
            }

            @Override
            public void onGetSentenceSuggestions(SentenceSuggestionsInfo[] results) {
                if (over[0]) return;
                over[0] = true;
                main.removeCallbacks(giveUp);
                List<Miss> misses = new ArrayList<>();
                for (int i = 0; i < results.length && i < lines.size(); i++) {
                    SentenceSuggestionsInfo sentence = results[i];
                    if (sentence == null) continue;
                    for (int j = 0; j < sentence.getSuggestionsCount(); j++) {
                        SuggestionsInfo info = sentence.getSuggestionsInfoAt(j);
                        if ((info.getSuggestionsAttributes() & SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO) == 0) continue;
                        int from = sentence.getOffsetAt(j), to = from + sentence.getLengthAt(j);
                        if (from < 0 || to > lines.get(i).length()) continue;
                        StringBuilder guesses = new StringBuilder();
                        for (int k = 0; k < Math.min(3, info.getSuggestionsCount()); k++) {
                            guesses.append(k == 0 ? "" : ", ").append(info.getSuggestionAt(k));
                        }
                        misses.add(new Miss(i, lines.get(i).substring(from, to), guesses.toString()));
                    }
                }
                session[0].close();
                done.accept(misses);
            }
        };
        session[0] = manager == null ? null : manager.newSpellCheckerSession(null, Locale.US, listener, false);
        if (session[0] == null) {
            Log.w(TAG, "no spelling checker session");
            failed.accept("Spell checking is switched off on this tablet");
            return;
        }
        TextInfo[] asked = new TextInfo[lines.size()];
        for (int i = 0; i < asked.length; i++) asked[i] = new TextInfo(lines.get(i), 0, i);
        main.postDelayed(giveUp, 8000);
        session[0].getSentenceSuggestions(asked, 3);
    }
}
