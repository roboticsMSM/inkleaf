package com.huawei.facerecognition;

/**
 * An outline of the face service built into the tablet (/system/framework/hwPartSecurityFaceId.jar), with
 * only what Inkleaf calls. It is for compiling against; the tablet's own class is what runs.
 */
public class FaceManager {
    public static class CryptoObject {
    }

    public static class AuthenticationResult {
    }

    public abstract static class AuthenticationCallback {
        public void onAuthenticationError(int code, CharSequence words) {
        }

        public void onAuthenticationHelp(int code, CharSequence words) {
        }

        public void onAuthenticationSucceeded(AuthenticationResult result) {
        }

        public void onAuthenticationFailed() {
        }
    }

    public static class FaceRecognitionCapability {
        public boolean isSupport, isEnrolled, is3D;
    }

    public FaceRecognitionCapability getFaceRecognitionCapability() {
        throw new RuntimeException("stub");
    }

    public void authenticate(CryptoObject crypto, android.os.CancellationSignal cancel, int flags,
                             AuthenticationCallback callback, android.os.Handler handler) {
        throw new RuntimeException("stub");
    }
}
