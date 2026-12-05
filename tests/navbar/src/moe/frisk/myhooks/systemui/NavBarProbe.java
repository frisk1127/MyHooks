package moe.frisk.myhooks.systemui;
import android.graphics.Insets;
import android.os.Binder;
import android.os.Message;
import android.view.WindowInsets;
import android.view.WindowManager;
import dalvik.system.PathClassLoader;
import moe.frisk.myhooks.hook.*;
import java.lang.reflect.*;
import java.util.*;

public final class NavBarProbe {
    static int checks;
    static void check(boolean ok, String name) {
        if (!ok)
            throw new AssertionError(name);
        checks++;
        System.out.println("PASS " + name);
    }
    static HookCallback hook(String cls, String method) {
        for (Map.Entry<Member, HookCallback> entry : Hooks.hooks.entrySet()) {
            if (entry.getKey().getDeclaringClass().getName().equals(cls)
                && entry.getKey().getName().equals(method))
                return entry.getValue();
        }
        throw new AssertionError("Missing hook " + cls + "#" + method);
    }
    static HookCallback.Call parameter(Object self, Object... args) {
        HookCallback.Call p = new HookCallback.Call();
        p.thisObject = self;
        p.args = args;
        return p;
    }
    static WindowManager.LayoutParams layout(String title) throws Exception {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams();
        p.type = 2019;
        p.height = 60;
        p.width = -1;
        p.flags = 123456;
        p.setTitle(title);
        Class<?> cls = Class.forName("android.view.InsetsFrameProvider");
        Object providers = Array.newInstance(cls, 5);
        int[] types = {WindowInsets.Type.navigationBars(), WindowInsets.Type.tappableElement(),
            WindowInsets.Type.mandatorySystemGestures(), WindowInsets.Type.systemGestures(),
            WindowInsets.Type.systemGestures()};
        for (int i = 0; i < 5; i++) {
            Object provider = cls.getConstructor(Object.class, int.class, int.class)
                                  .newInstance(new Binder(), i == 4 ? 1 : 0, types[i]);
            cls.getMethod("setInsetsSize", Insets.class)
                .invoke(provider, Insets.of(i + 1, 0, 0, 60 + i));
            Array.set(providers, i, provider);
        }
        Reflect.findField(p.getClass(), "providedInsets").set(p, providers);
        return p;
    }
    static Insets size(Object providers, int index) {
        return (Insets) Reflect.callMethod(Array.get(providers, index), "getInsetsSize");
    }
    static Object providers(WindowManager.LayoutParams p) {
        return Reflect.getObjectField(p, "providedInsets");
    }
    static void assertInsets(WindowManager.LayoutParams p, Object original) {
        check(providers(p) == original && Array.getLength(original) == 5,
            "provider identities/count preserved");
        check(size(original, 0).equals(Insets.NONE) && size(original, 1).equals(Insets.NONE),
            "visual insets zero");
        for (int i = 2; i < 5; i++)
            check(size(original, i).equals(Insets.of(i + 1, 0, 0, 60 + i)),
                "gesture provider " + i + " unchanged");
        check(p.height == 60 && p.width == -1 && p.flags == 123456,
            "window geometry and flags unchanged");
    }
    public static final class Mode {
        public boolean mHideGestureLine;
    }
    public static void main(String[] args) {
        try {
            run();
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
    static void run() throws Throwable {
        String libraries = "/system_ext/framework/extphonelib.jar:/system_ext/framework/"
                           + "Miui-WindowManager-Shell.jar:"
            + "/system_ext/framework/androidx.window.extensions.jar:/system_ext/framework/"
              + "androidx.window.sidecar.jar:"
            + "/system_ext/app/miuisystem/miuisystem.apk:/system_ext/priv-app/MiuiSystemUI/"
              + "MiuiSystemUI.apk";
        ClassLoader loader = new PathClassLoader(libraries, NavBarProbe.class.getClassLoader());
        HyperOs4NavBarHook implementation = new HyperOs4NavBarHook();
        implementation.install(loader);
        check(Hooks.hooks.size() >= 8, "all critical hooks resolve against actual SystemUI");
        for (Member m : Hooks.hooks.keySet()) {
            check(m.getDeclaringClass() != android.view.View.class,
                "no global View hook: " + m.getName());
            check(!m.getName().equals("removeNavigationBar"),
                "configuration teardown remains native");
            check(!m.getDeclaringClass().getName().contains("RotationButton"),
                "rotation policy remains native");
        }
        HookCallback window = hook("android.view.WindowManagerImpl", "updateViewLayout");
        WindowManager.LayoutParams normal = layout("NavigationBar0");
        Object normalProviders = providers(normal);
        window.runBefore(parameter(null, null, normal));
        check(size(normalProviders, 0).bottom == 60,
            "inactive hiding leaves button-navigation inset intact");
        Reflect.setBooleanField(implementation, "hideGestureLine", true);
        WindowManager.LayoutParams otherDisplay = layout("NavigationBar1");
        window.runBefore(parameter(null, null, otherDisplay));
        check(size(providers(otherDisplay), 0).bottom == 60, "external display untouched");
        WindowManager.LayoutParams floating = layout("FloatingRotationButton");
        floating.type = 2024;
        window.runBefore(parameter(null, null, floating));
        check(size(providers(floating), 0).bottom == 60, "rotation suggestion window untouched");
        WindowManager.LayoutParams main = layout("NavigationBar0");
        WindowManager.LayoutParams[] rotations = new WindowManager.LayoutParams[4];
        Object[] originalRotations = new Object[4];
        for (int i = 0; i < 4; i++) {
            rotations[i] = layout("NavigationBar0");
            originalRotations[i] = providers(rotations[i]);
        }
        Reflect.findField(main.getClass(), "paramsForRotation").set(main, rotations);
        Object original = providers(main);
        window.runBefore(parameter(null, null, main));
        assertInsets(main, original);
        for (int i = 0; i < 4; i++) assertInsets(rotations[i], originalRotations[i]);
        window.runBefore(parameter(null, null, main));
        assertInsets(main, original);
        Reflect.setBooleanField(implementation, "hideGestureLine", false);
        WindowManager.LayoutParams restored = layout("NavigationBar0");
        window.runBefore(parameter(null, null, restored));
        check(size(providers(restored), 0).bottom == 60,
            "new system layout restores original inset after disabling");
        HookCallback create =
            hook("com.android.systemui.navigationbar.NavigationBarControllerImpl",
                "createNavigationBar");
        Mode mode = new Mode();
        HookCallback.Call creation = parameter(null);
        creation.setObjectExtra("myhooks.restoreGestureLineInjector", mode);
        creation.error = new RuntimeException("simulated creation failure");
        create.runAfter(creation);
        check(mode.mHideGestureLine, "creation failure restores native hide flag");
        HookCallback handler =
            hook("com.android.systemui.statusbar.phone.NavigationModeControllerInjector$mHandler$1",
                "handleMessage");
        Message msg = Message.obtain();
        msg.what = 0;
        HookCallback.Call dispatch = parameter(null, msg);
        dispatch.setObjectExtra("myhooks.restoreNavigationMessage", 1);
        dispatch.error = new RuntimeException("simulated dispatch failure");
        handler.runAfter(dispatch);
        check(msg.what == 1, "dispatch failure restores original message");
        System.out.println("PASS total=" + checks
            + "; real Android framework, recording Xposed shim (no live hooks)");
    }
}
