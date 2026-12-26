package moe.frisk.myhooks.voiceassist;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.MethodDataList;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.dexkit.DexKitHost;
import moe.frisk.myhooks.dexkit.DexKitMethodLocator;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class ExpertModeNewSessionHook implements AppHook {

    private static final String TARGET_PACKAGE = "com.miui.voiceassist";
    private static final String TAG = "[MyHooks/voiceassist_expert_new_session] ";
    private static final String MAIN_AGENT_ID = "osbot.main";
    private static final String SPEECH_ENGINE_HELPER = "com.xiaomi.voiceassist.engine.SpeechEngineHelper";
    private static final String MESSAGE_CLASS = "com.aios.osbot.agent.model.Message";
    private static final long AGENT_MATCH_WINDOW_MS = 5000L;
    private static final long RENEW_CUSHION_MS = 100L;

    private final AtomicLong cutoffTimestampMs = new AtomicLong(0L);
    private final AtomicReference<String> lastLoadedAgentId = new AtomicReference<>(null);
    private final AtomicLong lastLoadedAgentAtMs = new AtomicLong(0L);
    private volatile Method messageGetTimestamp;

    @Override
    public boolean isSystemHook() {
        return true;
    }

    @Override
    public String getKey() {
        return "voiceassist_expert_new_session";
    }

    @Override
    public String getTitle() {
        return "超级小爱专家模式新会话隔离";
    }

    @Override
    public String getDescription() {
        return "浮窗或语音重新唤起专家模式触发新对话时，自动截断默认主会话的旧上下文，避免一直复用历史消息。";
    }

    @Override
    public String[] getTargetPackages() {
        return new String[]{TARGET_PACKAGE};
    }

    @Override
    public void onPackageLoaded(HostPackage host) throws Exception {
        if (!TARGET_PACKAGE.equals(host.packageName) || !TARGET_PACKAGE.equals(host.processName)) {
            return;
        }

        ClassLoader loader = host.classLoader;
        Class<?> speechHelper = Reflect.findClassIfExists(SPEECH_ENGINE_HELPER, loader);
        if (speechHelper == null) {
            Hooks.log(TAG + "SpeechEngineHelper not found");
            return;
        }

        Class<?> messageClass = Reflect.findClassIfExists(MESSAGE_CLASS, loader);
        if (messageClass == null) {
            Hooks.log(TAG + "Message class not found");
            return;
        }
        messageGetTimestamp = messageClass.getMethod("getTimestamp");
        messageGetTimestamp.setAccessible(true);

        Method getHistoryAnchor = DexKitHost.requireMethod(loader, getKey(), new DexKitMethodLocator() {
            @Override
            public String getCacheKey() {
                return "agent_context_state_get_history_anchor";
            }

            @Override
            public MethodData find(DexKitBridge bridge) throws Exception {
                return findGetHistoryAnchor(bridge);
            }
        });

        Method getCacheState = DexKitHost.requireMethod(loader, getKey(), new DexKitMethodLocator() {
            @Override
            public String getCacheKey() {
                return "history_load_result_get_cache_state";
            }

            @Override
            public MethodData find(DexKitBridge bridge) throws Exception {
                return findHistoryResultGetCacheState(bridge);
            }
        });

        Class<?> historyResultClass = getCacheState.getDeclaringClass();
        Class<?> cacheStateClass = getCacheState.getReturnType();
        Constructor<?> historyResultCtor = findTwoArgConstructor(historyResultClass, cacheStateClass);
        Object reanchoredState = findEnumConstant(cacheStateClass, "WARM_REANCHORED", "COLD");

        Hooks.hookAllMethods(speechHelper, "setRenewSession", new HookCallback() {
            @Override
            protected void before(Call call) {
                if (call.args.length > 0 && Boolean.TRUE.equals(call.args[0])) {
                    long cutoff = System.currentTimeMillis() - RENEW_CUSHION_MS;
                    cutoffTimestampMs.set(cutoff);
                    Hooks.log(TAG + "Renew session triggered, cutoffMs=" + cutoff);
                }
            }
        });

        Hooks.hookMethod(getHistoryAnchor, new HookCallback() {
            @Override
            protected void before(Call call) {
                if (call.args.length > 0 && call.args[0] instanceof String) {
                    lastLoadedAgentId.set((String) call.args[0]);
                    lastLoadedAgentAtMs.set(System.currentTimeMillis());
                }
            }
        });

        Hooks.hookMethod(historyResultCtor, new HookCallback() {
            @Override
            protected void before(Call call) {
                long cutoff = cutoffTimestampMs.get();
                if (cutoff <= 0L) {
                    return;
                }
                if (!MAIN_AGENT_ID.equals(lastLoadedAgentId.get())) {
                    return;
                }
                if (System.currentTimeMillis() - lastLoadedAgentAtMs.get() > AGENT_MATCH_WINDOW_MS) {
                    return;
                }
                if (call.args.length < 2 || !(call.args[1] instanceof List<?>)) {
                    return;
                }

                List<?> original = (List<?>) call.args[1];
                if (original.isEmpty()) {
                    return;
                }

                List<Object> filtered = new ArrayList<>(original.size());
                for (Object item : original) {
                    if (item == null) {
                        continue;
                    }
                    long ts = extractTimestamp(item);
                    if (ts >= cutoff) {
                        filtered.add(item);
                    }
                }

                if (filtered.size() < original.size()) {
                    call.args[1] = filtered;
                    if (reanchoredState != null) {
                        call.args[0] = reanchoredState;
                    }
                    Hooks.log(TAG + "Filtered osbot.main history: " + original.size() + " -> " + filtered.size());
                }
            }
        });

        Hooks.log(TAG + "Installed hooks on SpeechEngineHelper, " + getHistoryAnchor + ", " + historyResultCtor);
    }

    private long extractTimestamp(Object message) {
        try {
            Object value = messageGetTimestamp.invoke(message);
            if (value instanceof Long) {
                return (Long) value;
            }
        } catch (Throwable ignored) {
        }
        return Long.MAX_VALUE;
    }

    static MethodData findGetHistoryAnchor(DexKitBridge bridge) throws NoSuchMethodException {
        MethodDataList matches = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
            .declaredClass(ClassMatcher.create().usingStrings("history_message_anchor"))
            .name("getHistoryAnchor")
            .returnType("java.lang.String")
            .paramTypes("java.lang.String")));
        if (matches.size() != 1) {
            throw new NoSuchMethodException("Expected one getHistoryAnchor method, found " + matches.size());
        }
        return matches.get(0);
    }

    static MethodData findHistoryResultGetCacheState(DexKitBridge bridge) throws NoSuchMethodException {
        MethodDataList matches = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
            .declaredClass(ClassMatcher.create().usingStrings("cacheState", "messages"))
            .name("getCacheState")
            .paramCount(0)));
        if (matches.size() != 1) {
            throw new NoSuchMethodException("Expected one getCacheState method, found " + matches.size());
        }
        return matches.get(0);
    }

    private static Constructor<?> findTwoArgConstructor(Class<?> owner, Class<?> firstParam) throws NoSuchMethodException {
        for (Constructor<?> ctor : owner.getDeclaredConstructors()) {
            Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 2 && params[0] == firstParam && List.class.isAssignableFrom(params[1])) {
                ctor.setAccessible(true);
                return ctor;
            }
        }
        throw new NoSuchMethodException("No (CacheState, List) constructor on " + owner.getName());
    }

    private static Object findEnumConstant(Class<?> enumClass, String... names) {
        Object[] constants = enumClass.getEnumConstants();
        if (constants == null) {
            return null;
        }
        for (String name : names) {
            for (Object constant : constants) {
                if (constant instanceof Enum<?> && ((Enum<?>) constant).name().equals(name)) {
                    return constant;
                }
            }
        }
        return null;
    }
}
