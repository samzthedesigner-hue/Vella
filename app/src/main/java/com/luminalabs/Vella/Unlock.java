package com.luminalabs.Vella;
import androidx.biometric.BiometricPrompt;
import androidx.fragment.app.FragmentActivity;
import java.util.concurrent.*;

class Unlock {
    static void then(FragmentActivity a, Runnable ok, Runnable fail) {
        new BiometricPrompt(a, a.getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { ok.run(); }
            @Override public void onAuthenticationError(int code, CharSequence msg) { fail.run(); }
        }).authenticate(new BiometricPrompt.PromptInfo.Builder().setTitle("Unlock vault")
            .setAllowedAuthenticators(0x800F).build());
    }
    // Background threads only
    static boolean await(FragmentActivity a) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        boolean[] ok = {false};
        a.runOnUiThread(() -> then(a, () -> { ok[0] = true; done.countDown(); }, done::countDown));
        done.await(2, TimeUnit.MINUTES);
        return ok[0];
    }
}

