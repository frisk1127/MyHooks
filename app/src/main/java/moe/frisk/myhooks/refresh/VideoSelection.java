package moe.frisk.myhooks.refresh;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.UserManager;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import moe.frisk.myhooks.hook.Hooks;

final class VideoSelection {
    private volatile Set<String> selected = Collections.emptySet();
    private Context context;
    private Handler worker;
    private Runnable changed;
    private BroadcastReceiver unlockReceiver;
    private ContentObserver contentObserver;
    private volatile float limit;
    private long retryMillis = 1000;
    private final Runnable refresh = this::read;

    Set<String> packages() { return selected; }
    float userLimit() { return limit; }

    synchronized void start(Context host, Runnable onChanged) {
        if (worker != null || host == null) return;
        context = host;
        changed = onChanged;
        HandlerThread thread = new HandlerThread("MyHooks-VideoRefresh");
        thread.start();
        worker = new Handler(thread.getLooper());
        Hooks.onUnload(this::stop);
        worker.post(refresh);
    }

    synchronized void stop() {
        if (worker == null) return;
        worker.removeCallbacksAndMessages(null);
        if (unlockReceiver != null) {
            try { context.unregisterReceiver(unlockReceiver); } catch (Throwable ignored) { }
            unlockReceiver = null;
        }
        if (contentObserver != null) {
            try { context.getContentResolver().unregisterContentObserver(contentObserver); } catch (Throwable ignored) { }
            contentObserver = null;
        }
        worker.getLooper().quitSafely();
        worker = null;
    }

    private void registerObservers() {
        if (unlockReceiver == null) {
            BroadcastReceiver unlock = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent intent) { schedule(); }
            };
            IntentFilter filter = new IntentFilter(Intent.ACTION_USER_UNLOCKED);
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(unlock, filter, null, worker, Context.RECEIVER_NOT_EXPORTED);
            } else {
                context.registerReceiver(unlock, filter, null, worker);
            }
            unlockReceiver = unlock;
        }
        if (contentObserver == null) {
            ContentObserver observer = new ContentObserver(worker) {
                @Override public void onChange(boolean selfChange) { schedule(); }
            };
            try {
                context.getContentResolver().registerContentObserver(VideoRefreshConfig.URI, false, observer);
                context.getContentResolver().registerContentObserver(Settings.Secure.getUriFor("user_refresh_rate"), false, observer);
                context.getContentResolver().registerContentObserver(Settings.System.getUriFor("peak_refresh_rate"), false, observer);
                contentObserver = observer;
            } catch (RuntimeException e) {
                context.getContentResolver().unregisterContentObserver(observer);
                throw e;
            }
        }
    }

    private synchronized void schedule() {
        if (worker == null) return;
        worker.removeCallbacks(refresh);
        worker.post(refresh);
    }

    private boolean isUserUnlocked() {
        UserManager um = context.getSystemService(UserManager.class);
        return um == null || um.isUserUnlocked();
    }

    private void read() {
        if (worker == null) return;
        try {
            registerObservers();
            if (!isUserUnlocked()) {
                retryMillis = 1000;
                return;
            }
            float rate = Settings.Secure.getFloat(context.getContentResolver(), "user_refresh_rate", 0);
            if (rate <= 0) rate = Settings.System.getFloat(context.getContentResolver(), "peak_refresh_rate", 120);
            limit = Math.min(rate, 120);
            Bundle data = context.getContentResolver().call(VideoRefreshConfig.URI, "read", null, null);
            ArrayList<String> list = data == null ? null : data.getStringArrayList(VideoRefreshConfig.PACKAGES);
            if (list == null) throw new IllegalStateException("Missing refresh selection");
            Set<String> next = Collections.unmodifiableSet(new HashSet<>(list));
            if (!next.equals(selected)) {
                selected = next;
                if (changed != null) changed.run();
            }
            retryMillis = 1000;
        } catch (RuntimeException e) {
            boolean waitingForAms = unlockReceiver == null && e instanceof NullPointerException;
            long delay = waitingForAms ? 1000 : retryMillis;
            if (!waitingForAms && retryMillis == 1000) Hooks.log("[MyHooks/video_refresh] " + e);
            synchronized (this) {
                if (worker == null) return;
                worker.removeCallbacks(refresh);
                worker.postDelayed(refresh, delay);
            }
            if (!waitingForAms) retryMillis = Math.min(60000, retryMillis * 2);
        }
    }
}
