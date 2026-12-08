package moe.frisk.myhooks.unreal;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Process;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import moe.frisk.myhooks.hook.Hooks;

final class UnrealRenderSession {
    private static final String FORTNITE_LOG = "UnrealGame/FortniteGame/FortniteGame/Saved/Logs/FortniteGame.log";
    private static final int MAX_READ = 256 * 1024;
    private static final Pattern PERCENT = Pattern.compile(
        "(?:Applied r\\.ScreenPercentage=|with r\\.ScreenPercentage=|\\br\\.ScreenPercentage = \")([0-9]+(?:\\.[0-9]+)?)");
    private static final Pattern PACE = Pattern.compile("r\\.FramePace : requesting (\\d+), set as (\\d+)");
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final Activity activity;
    private final Method graphicsCommand;
    private final SharedPreferences prefs;
    private UnrealOptions previous;
    private final UnrealGame game;
    private final File log;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener;
    private ScheduledFuture<?> changeTask;
    private long offset;
    private String partial = "";
    private float observedPercent = -1;
    private int confirmedFps = -1;
    private volatile boolean closed;

    UnrealRenderSession(Activity activity, Method graphicsCommand, UnrealGame game) {
        this.activity = activity;
        this.graphicsCommand = graphicsCommand;
        this.game = game;
        listener = (settings, key) -> {
            if (key == null || key.startsWith(game.prefix)) settingsChanged();
        };
        prefs = Hooks.preferences();
        File external = activity.getExternalFilesDir(null);
        // MHMobile's shipping log is not plaintext. Re-submit locked targets on the watchdog.
        log = game == UnrealGame.FORTNITE && external != null ? new File(external, FORTNITE_LOG) : null;
    }

    synchronized void start() {
        prefs.registerOnSharedPreferenceChangeListener(listener);
        worker.execute(this::watchdog);
    }

    synchronized void close() {
        closed = true;
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
        worker.shutdownNow();
    }

    private synchronized void settingsChanged() {
        if (closed) return;
        // One save can notify several keys. Read the complete profile once.
        if (changeTask != null) changeTask.cancel(false);
        changeTask = worker.schedule(this::tick, 50, TimeUnit.MILLISECONDS);
    }

    private void watchdog() {
        tick();
        synchronized (this) {
            if (!closed) worker.schedule(this::watchdog, previous == null ? 500 : 10000, TimeUnit.MILLISECONDS);
        }
    }

    boolean belongsTo(Activity owner) { return activity == owner; }

    private void tick() {
        if (closed) return;
        try {
            UnrealOptions options = new UnrealOptions(prefs, game);
            String lines = readChanges();
            boolean sceneSettings = lines.contains("LogConsoleResponse: Setting Frame Pace to ");
            boolean qualityChanged = lines.contains("LogFort: Applying EFortAntiAliasingMethod");
            boolean first = previous == null;
            long processAge = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime();
            if (first && !sceneSettings && !qualityChanged && processAge < 12000) return;
            Matcher m = PERCENT.matcher(lines);
            while (m.find()) observedPercent = Float.parseFloat(m.group(1));
            Matcher pace = PACE.matcher(lines);
            while (pace.find()) {
                int requested = Integer.parseInt(pace.group(1));
                int accepted = Integer.parseInt(pace.group(2));
                // When Android rounds an unsupported request, retry only after a scene change.
                confirmedFps = requested == options.fps && accepted > 0 ? requested : accepted;
            }
            boolean fps = first || options.fps != previous.fps
                || (options.lockFps && (!previous.lockFps || sceneSettings || confirmedFps != options.fps));
            boolean scale = first || options.percent != previous.percent
                || (options.lockScale && (!previous.lockScale || Math.abs(observedPercent - options.percent) > 0.5f));
            boolean quality = first || qualityChanged || !options.sameQuality(previous);
            if (fps || scale || quality) {
                boolean newTargets = first || options.fps != previous.fps || options.percent != previous.percent;
                activity.runOnUiThread(() -> {
                    if (closed) return;
                    apply(options, fps, scale, quality);
                    if (newTargets && !closed) Hooks.log("[MyHooks/" + game.getTitle() + "] Submitted targets: "
                        + options.fps + " FPS, " + options.percent + "%");
                });
            }
            previous = options;
        } catch (RuntimeException error) {
            Hooks.log(error);
        }
    }

    private String readChanges() {
        if (log == null) return "";
        try (RandomAccessFile f = new RandomAccessFile(log, "r")) {
            long size = f.length();
            if (size < offset || size - offset > MAX_READ) {
                offset = Math.max(0, size - MAX_READ);
                partial = "";
                observedPercent = -1;
                confirmedFps = -1;
            }
            if (size == offset) return "";
            f.seek(offset);
            byte[] bytes = new byte[(int) (size - offset)];
            f.readFully(bytes);
            offset = size;
            String text = partial + new String(bytes, StandardCharsets.UTF_8);
            int end = text.lastIndexOf('\n') + 1;
            partial = text.substring(Math.max(end, text.length() - 1024));
            return text.substring(0, end);
        } catch (IOException ignored) {
            observedPercent = -1;
            confirmedFps = -1;
            return "";
        }
    }

    private void command(String command) throws ReflectiveOperationException {
        graphicsCommand.invoke(activity, command);
    }

    private void apply(UnrealOptions options, boolean fps, boolean scale, boolean quality) {
        if (closed || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            if (quality) applyQuality(options);
            if (scale) command("r.ScreenPercentage " + options.percent);
            if (fps) {
                command("t.MaxFPS " + options.fps);
                command("r.SetFramePace " + options.fps);
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Hooks.log(failure);
            close();
        }
    }

    private void applyQuality(UnrealOptions options) throws ReflectiveOperationException {
        if (game == UnrealGame.MH_OUTLANDERS) {
            command("r.MobileContentScaleFactor 0");
        }
        if (options.epic) {
            if (game == UnrealGame.FORTNITE) {
                for (String group : new String[]{"ViewDistance", "Shadow", "PostProcess", "Effects", "Foliage", "Shading", "Landscape"}) {
                    command("sg." + group + "Quality 3");
                }
                command("r.DetailMode 3");
            }
            command("r.SkeletalMeshLODRadiusScale 1");
        }
        if (options.textures) {
            if (game == UnrealGame.FORTNITE) command("sg.TextureQuality 3");
            command("r.Streaming.MipBias 0");
            command("r.MaxAnisotropy 16");
        }
        if (game == UnrealGame.FORTNITE && options.cloth) command("p.ClothPhysics 1");
        if (options.aa != 0) {
            int method = options.aa == 1 ? 2 : (game == UnrealGame.FORTNITE ? 5 : 1);
            if (game == UnrealGame.FORTNITE) command("sg.AntiAliasingQuality 3");
            command("r.AntiAliasingMethod " + method);
            if (game == UnrealGame.FORTNITE) command("r.Mobile.AntiAliasing " + method);
            if (options.aa == 1) command("r.TemporalAA.Quality 2");
        }
    }
}
