package moe.frisk.myhooks.nn;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;

import moe.frisk.myhooks.hook.Reflect;

/** Bindings for 雷神加速器 3.0.1 (701). All coroutine objects use the host loader. */
final class NnHost {
    final ClassLoader loader;
    final Class<?> repositoryClass;
    final Class<?> observerClass;
    final Class<?> transitClass;
    final Class<?> activityClass;
    final Class<?> mineFragmentClass;
    final Class<?> baseFragmentClass;
    final Method stopConfirmed;
    final Method mobileStarted;
    final Method mobileStopped;
    private final Field repositoryInstance;
    private final Field baseBindingField;
    private final Field mineStatusField;
    private final Method pause;
    private final Class<?> continuationClass;
    private final Object emptyContext;
    private final Object accTools;
    private final Object transit;

    NnHost(ClassLoader loader) throws ReflectiveOperationException {
        this.loader = loader;
        repositoryClass = type("com.nn.common.db.repository.c0");
        repositoryInstance = Reflect.findField(repositoryClass, "p");
        continuationClass = type("kotlin.coroutines.d");
        emptyContext = Reflect.findField(type("kotlin.coroutines.h"), "INSTANCE").get(null);
        pause = Reflect.findMethodExact(repositoryClass, "d0", continuationClass);
        Reflect.findMethodExact(repositoryClass, "M");
        Reflect.findMethodExact(repositoryClass, "R");
        Reflect.findMethodExact(repositoryClass, "Y");
        observerClass = type("androidx.lifecycle.Observer");
        activityClass = type("androidx.appcompat.app.AppCompatActivity");
        accTools = Reflect.findField(type("com.nn.common.tool.AccTools"), "INSTANCE").get(null);
        transitClass = type("com.nn.libacc.accui.manager.e");
        transit = Reflect.findField(transitClass, "a").get(null);
        Reflect.findMethodExact(transitClass, "p");
        Reflect.findMethodExact(transitClass, "L", activityClass);
        mobileStarted = Reflect.findMethodExact(type("com.nn.common.tool.AccTools$saveLastAccGame$2"),
            "invokeSuspend", Object.class);
        mobileStopped = Reflect.findMethodExact(type("com.nn.common.tool.AccTools$cleanLastAccGame$2"),
            "invokeSuspend", Object.class);
        mineFragmentClass = type("com.nn.libminecenter.fragment.d");
        baseFragmentClass = type("com.nn.common.base.f");
        baseBindingField = Reflect.findField(baseFragmentClass, "q");
        mineStatusField = Reflect.findField(type("ta.s1"), "s");
        Reflect.findMethodExact(mineFragmentClass, "l0");
        Reflect.findMethodExact(mineFragmentClass, "m0");
        Reflect.findMethodExact(mineFragmentClass, "onResume");
        Reflect.findMethodExact(baseFragmentClass, "onHiddenChanged", boolean.class);
        Reflect.findMethodExact(baseFragmentClass, "onDestroyView");
        Method confirmed = null;
        for (Method method : type("com.nn.libacc.accui.manager.d$w").getDeclaredMethods()) {
            if (method.getName().equals("invoke") && method.getParameterCount() == 0
                && method.getReturnType() == void.class) confirmed = method;
        }
        if (confirmed == null) throw new NoSuchMethodException("MobileGameAccManager.stop confirmation");
        stopConfirmed = confirmed;
    }

    private Class<?> type(String name) {
        return Reflect.findClass(name, loader);
    }

    Object repository() throws IllegalAccessException {
        return repositoryInstance.get(null);
    }

    Object mineStatusView(Object fragment) {
        try {
            Object binding = baseBindingField.get(fragment);
            return binding != null ? mineStatusField.get(binding) : null;
        } catch (IllegalAccessException ignored) {
            return null;
        }
    }

    Object userData(Object repository) {
        return Reflect.callMethod(repository, "M");
    }

    Object loginData(Object repository) {
        return Reflect.callMethod(repository, "R");
    }

    IdlePausePolicy.TimingState timingState(Object repository) {
        if (repository == null) return IdlePausePolicy.TimingState.UNKNOWN;
        if (!Boolean.TRUE.equals(Reflect.callMethod(repository, "Y"))) {
            return IdlePausePolicy.TimingState.UNKNOWN;
        }
        Object user = Reflect.callMethod(userData(repository), "getValue");
        if (user == null) return IdlePausePolicy.TimingState.UNKNOWN;
        if (!Integer.valueOf(0).equals(Reflect.callMethod(user, "getPause_status_id"))) {
            return IdlePausePolicy.TimingState.NOT_TIMING;
        }
        Object remaining = Reflect.callMethod(user, "getExpiry_time_samp");
        boolean timing = remaining instanceof Number && ((Number) remaining).longValue() > 0
            && !Boolean.TRUE.equals(Reflect.callMethod(user, "getHasCDKeyTime"))
            && !Boolean.TRUE.equals(Reflect.callMethod(user, "getHasSuperTime"));
        return timing ? IdlePausePolicy.TimingState.TIMING : IdlePausePolicy.TimingState.NOT_TIMING;
    }

    boolean isAccelerating() {
        Object state = Reflect.callMethod(transit, "p");
        String name = state instanceof Enum<?> ? ((Enum<?>) state).name() : "";
        return Boolean.TRUE.equals(Reflect.callMethod(accTools, "isMobileAcc"))
            || "ACC_IN".equals(name) || "ACC_REQUEST".equals(name);
    }

    void observe(Object repository, Runnable changed) {
        Object observer = Proxy.newProxyInstance(loader, new Class<?>[]{observerClass}, (proxy, method, args) -> {
            if (method.getName().equals("onChanged")) {
                changed.run();
                return null;
            }
            return objectMethod(proxy, method, args);
        });
        Reflect.callMethod(userData(repository), "observeForever", new Class<?>[]{observerClass}, observer);
        Reflect.callMethod(loginData(repository), "observeForever", new Class<?>[]{observerClass}, observer);
    }

    void pause(Object repository, Consumer<Object> completion) throws ReflectiveOperationException {
        Object continuation = Proxy.newProxyInstance(loader, new Class<?>[]{continuationClass}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getContext": return emptyContext;
                case "resumeWith": completion.accept(args[0]); return null;
                default: return objectMethod(proxy, method, args);
            }
        });
        Object result = pause.invoke(repository, continuation);
        if (!isSuspended(result)) completion.accept(result);
    }

    static boolean isSuspended(Object result) {
        return result instanceof Enum<?> && "COROUTINE_SUSPENDED".equals(((Enum<?>) result).name());
    }

    static boolean isSuccess(Object result) {
        if (result == null || !result.getClass().getName().equals("com.nn.common.bean.other.NResponse")) return false;
        Object status = Reflect.callMethod(result, "getStatus");
        return status instanceof Enum<?> && "SUCCESS".equals(((Enum<?>) status).name());
    }

    private static Object objectMethod(Object proxy, Method method, Object[] args) {
        switch (method.getName()) {
            case "hashCode": return System.identityHashCode(proxy);
            case "equals": return proxy == args[0];
            case "toString": return "MyHooks.NnCallback";
            default: return null;
        }
    }
}
