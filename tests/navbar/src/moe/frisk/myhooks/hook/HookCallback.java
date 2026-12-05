package moe.frisk.myhooks.hook;
import java.lang.reflect.Member;
import java.util.HashMap;
import java.util.Map;
public abstract class HookCallback {
    protected void before(Call p) throws Throwable {
    }
    protected void after(Call p) throws Throwable {
    }
    public void runBefore(Call call) throws Throwable { before(call); }
    public void runAfter(Call call) throws Throwable { after(call); }
    public static class Call {
        public Object thisObject;
        public Object[] args;
        public Member method;
        public boolean returned;
        public Throwable error;
        private Object result;
        private final Map<String, Object> extras = new HashMap<>();
        public void setResult(Object value) {
            result = value;
            returned = true;
            error = null;
        }
        public Object getResult() {
            return result;
        }
        public boolean hasThrowable() {
            return error != null;
        }
        public void setObjectExtra(String key, Object value) {
            extras.put(key, value);
        }
        public Object getObjectExtra(String key) {
            return extras.get(key);
        }
    }
}
