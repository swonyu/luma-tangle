import com.saleh.lumatangle.core.RewardPreview;

/** Plain JVM tests of the SDK-free cosmetic preview. No ad inventory is requested. */
public final class RewardTests {
    private static int assertions;

    public static void main(String[] args) {
        for (boolean requested : new boolean[]{false, true}) {
            RewardPreview release = new RewardPreview(requested, true);
            release.setConsent(true);
            check(!release.isEnabled() && !release.canRequest() && release.request() == 0, "release is disabled");
            check(!release.loaded(1) && !release.present(1) && !release.earned(1), "release callbacks cannot grant");
        }
        RewardPreview disabled = new RewardPreview(false, false);
        disabled.setConsent(true);
        check(!disabled.isEnabled() && !disabled.hasConsent() && disabled.request() == 0, "debug still requires explicit test mode");

        RewardPreview preview = new RewardPreview(true, false);
        check(preview.isEnabled() && !preview.hasConsent() && !preview.canRequest() && preview.request() == 0, "fresh preview is denied");
        preview.setConsent(true);
        check(preview.canRequest() && preview.phase() == RewardPreview.Phase.IDLE, "consent does not load automatically");
        long token = preview.request();
        check(token > 0 && !preview.canRequest() && preview.request() == 0, "one active request");
        check(!preview.present(token) && !preview.earned(token), "loading is not presenting or earning");
        check(preview.loaded(token) && !preview.loaded(token), "one load transition");
        check(!preview.earned(token) && !preview.present(token + 99), "ready alone and wrong token cannot earn");
        check(preview.present(token) && preview.isPresenting(), "explicit presentation begins");
        check(!preview.present(token), "duplicate presentation rejected");
        check(preview.earned(token) && preview.isRewardEarned(), "current earned callback grants once");
        for (int i = 0; i < 20; i++) check(!preview.earned(token), "duplicate earned callback rejected");
        check(preview.dismiss(token) && !preview.isPresenting() && !preview.canRequest(), "dismissal retains earned reward");
        preview.setConsent(false);
        check(preview.isRewardEarned() && !preview.hasConsent(), "withdrawal retains earned decoration");

        RewardPreview cancelled = allowed();
        long old = ready(cancelled);
        cancelled.cancel();
        check(!cancelled.loaded(old) && !cancelled.present(old) && !cancelled.earned(old) && !cancelled.dismiss(old), "cancel invalidates every old event");
        long fresh = ready(cancelled);
        check(fresh != old && !cancelled.earned(old), "fresh request cannot reuse stale callback");
        check(cancelled.present(fresh), "retry presentation");
        check(!cancelled.dismiss(old) && cancelled.isPresenting(), "stale dismissal cannot cancel current preview");
        check(cancelled.dismiss(fresh) && !cancelled.earned(fresh) && !cancelled.isRewardEarned(), "dismissal is never a reward");

        for (int stage = 0; stage < 3; stage++) {
            RewardPreview denied = allowed(); long id = denied.request();
            if (stage >= 1) check(denied.loaded(id), "load for withdrawal phase");
            if (stage >= 2) check(denied.present(id), "present for withdrawal phase");
            denied.setConsent(false);
            check(!denied.earned(id) && !denied.canRequest() && !denied.isPresenting(), "withdrawal cancels each phase");
            denied.setConsent(true);
            check(denied.canRequest() && !denied.earned(id) && denied.phase() == RewardPreview.Phase.IDLE, "re-consent never revives old request");
        }

        RewardPreview background = allowed(); long paused = ready(background); check(background.present(paused), "background setup");
        background.setForeground(false);
        check(!background.earned(paused) && !background.canRequest() && !background.isPresenting(), "background cancels presentation");
        background.setForeground(true);
        check(background.canRequest() && background.phase() == RewardPreview.Phase.IDLE && !background.earned(paused), "foreground does not auto-present");

        RewardPreview newLaunch = new RewardPreview(true, false);
        check(!newLaunch.hasConsent() && !newLaunch.canRequest(), "permission is not persisted across launches");
        newLaunch.setConsent(true); long newID = ready(newLaunch);
        check(newID != paused && !newLaunch.earned(paused), "new instance cannot accept earlier instance token");
        check(newLaunch.present(newID) && newLaunch.earned(newID), "fresh explicit flow remains usable");
        System.out.println("RewardTests PASS: " + assertions + " assertions");
    }

    private static RewardPreview allowed() {
        RewardPreview preview = new RewardPreview(true, false); preview.setConsent(true); return preview;
    }

    private static long ready(RewardPreview preview) {
        long token = preview.request();
        check(token > 0 && preview.loaded(token), "prepare a current local test event");
        return token;
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
