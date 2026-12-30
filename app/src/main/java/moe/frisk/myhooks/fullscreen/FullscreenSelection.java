package moe.frisk.myhooks.fullscreen;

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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import moe.frisk.myhooks.hook.Hooks;

final class FullscreenSelection {
    private volatile Set<String> selected = Collections.emptySet();
    private Context context;
    private Handler worker;
    private BroadcastReceiver unlockReceiver;
    private ContentObserver contentObserver;
    private long retryMillis = 1000;
    private final Runnable refresh = this::read;

    Set<String> packages() { return selected; }

    boolean contains(String pkg) {
        return pkg != null && selected.contains(pkg);
    }

    synchronized void start(Context host) {
        if (worker != null || host == null) return;
        context = host;
        HandlerThread thread = new HandlerThread("MyHooks-Fullscreen");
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
                context.getContentResolver().registerContentObserver(FullscreenConfig.URI, false, observer);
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
            Bundle data = context.getContentResolver().call(FullscreenConfig.URI, "read", null, null);
            ArrayList<String> list = data == null ? null : data.getStringArrayList(FullscreenConfig.PACKAGES);
            if (list == null) throw new IllegalStateException("Missing fullscreen selection");
            selected = Collections.unmodifiableSet(new HashSet<>(list));
            retryMillis = 1000;
        } catch (RuntimeException e) {
            boolean waitingForAms = unlockReceiver == null && e instanceof NullPointerException;
            long delay = waitingForAms ? 1000 : retryMillis;
            if (!waitingForAms && retryMillis == 1000) Hooks.log("[MyHooks/legacy_fullscreen] " + e);
            synchronized (this) {
                if (worker == null) return;
                worker.removeCallbacks(refresh);
                worker.postDelayed(refresh, delay);
            }
            if (!waitingForAms) retryMillis = Math.min(60000, retryMillis * 2);
        }
    }
}
