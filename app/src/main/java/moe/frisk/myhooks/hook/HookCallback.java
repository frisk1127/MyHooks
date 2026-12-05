package moe.frisk.myhooks.hook;

import java.util.HashMap;
import java.util.Map;

import io.github.libxposed.api.XposedInterface.Chain;

public abstract class HookCallback {
    public static final class Call {
        public final Object thisObject;
        public final Object[] args;
        private boolean replaced;
        private Object result;
        private Throwable error;
        private Map<String, Object> extras;

        Call(Object receiver, Object[] args) {
            this.thisObject = receiver;
            this.args = args;
        }

        public void setResult(Object value) { result = value; error = null; replaced = true; }
        public Object getResult() { return result; }
        public boolean hasThrowable() { return error != null; }

        public void setObjectExtra(String key, Object value) {
            if (extras == null) extras = new HashMap<>();
            extras.put(key, value);
        }

        public Object getObjectExtra(String key) { return extras == null ? null : extras.get(key); }
    }

    protected void before(Call call) throws Throwable {}
    protected void after(Call call) throws Throwable {}

    final Object intercept(Chain chain) throws Throwable {
        Call call = new Call(chain.getThisObject(), chain.getArgs().toArray());
        try {
            before(call);
        } catch (Throwable callbackError) {
            Hooks.log(callbackError);
            return chain.proceed();
        }
        if (!call.replaced) {
            try {
                call.result = chain.proceed(call.args);
            } catch (Throwable targetError) {
                call.error = targetError;
            }
        }
        Object result = call.result;
        Throwable error = call.error;
        try {
            after(call);
        } catch (Throwable callbackError) {
            Hooks.log(callbackError);
            call.result = result;
            call.error = error;
        }
        if (call.error != null) throw call.error;
        return call.result;
    }
}
