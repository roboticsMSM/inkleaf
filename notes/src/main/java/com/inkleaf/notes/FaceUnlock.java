package com.inkleaf.notes;

import android.content.Context;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.huawei.facerecognition.FaceManager;

/**
 * The tablet's own face check, for locked notes (the service Huawei's face kit calls underneath). It
 * draws nothing itself. This tablet's sensor is a plain camera (2D), so it is a convenience in front of
 * the password, not stronger than it. Inkleaf never sees a picture.
 */
final class FaceUnlock {
    private static final String TAG = "InkleafFace";

    private FaceUnlock() {
    }

    /** The tablet's face service, or null where there is none. */
    private static FaceManager service(Context c) {
        try {
            return (FaceManager) Class.forName("com.huawei.facerecognition.FaceManagerFactory")
                    .getDeclaredMethod("getFaceManager", Context.class).invoke(null, c.getApplicationContext());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            Log.i(TAG, "no face service: " + ex);
            return null;
        }
    }

    static boolean available(Context c) {
        try {
            FaceManager m = service(c);
            FaceManager.FaceRecognitionCapability can = m == null ? null : m.getFaceRecognitionCapability();
            return can != null && can.isSupport && can.isEnrolled;
        } catch (RuntimeException | LinkageError ex) {
            Log.e(TAG, "no face check", ex);
            return false;
        }
    }

    interface Result {
        /** {@code why} is null when the face was recognised. */
        void done(String why);
    }

    /** Looks for the owner's face; {@code cancel} stops the camera. */
    static void look(Context c, CancellationSignal cancel, Result result) {
        try {
            service(c).authenticate(null, cancel, 0, new FaceManager.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(FaceManager.AuthenticationResult r) {
                    Log.i(TAG, "recognised");
                    result.done(null);
                }

                @Override
                public void onAuthenticationError(int code, CharSequence words) {
                    Log.i(TAG, "error " + code + " " + words);
                    result.done(words == null || words.length() == 0 ? "The face check stopped" : words.toString());
                }

                @Override
                public void onAuthenticationFailed() {
                    Log.i(TAG, "not recognised");
                    result.done("Face not recognised");
                }

                @Override
                public void onAuthenticationHelp(int code, CharSequence words) {
                    Log.i(TAG, "help " + code + " " + words);
                }
            }, new Handler(Looper.getMainLooper()));
        } catch (RuntimeException | LinkageError ex) {
            Log.e(TAG, "face check failed", ex);
            result.done("The face check did not start");
        }
    }
}
