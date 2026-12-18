package forgeadapter.web;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.function.Function;

/**
 * Stand-ins for Forge's view interfaces where Forge's controller code expects one of its screens
 * (the quest tournament view, an item manager, a button): every call does nothing and returns its
 * type's default, a stub of its own for an interface, unless a handler is given for the method's name.
 */
final class Stubs {
    private Stubs() { }

    static <T> T of(Class<T> type) { return of(type, Map.of()); }

    /** A stub whose named methods run their handler (given the call's arguments) instead. */
    static <T> T of(Class<T> type, Map<String, Function<Object[], Object>> handlers) {
        Object p = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            Function<Object[], Object> h = handlers.get(method.getName());
            if (h != null) return h.apply(args == null ? new Object[0] : args);
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> "Stub " + type.getSimpleName();
                };
            }
            Class<?> r = method.getReturnType();
            if (r == boolean.class) return false;
            if (r == int.class || r == short.class || r == byte.class) return 0;
            if (r == long.class) return 0L;
            if (r == float.class) return 0f;
            if (r == double.class) return 0d;
            if (r == char.class) return '\0';
            if (r.isInterface()) return of(r);
            return null;
        });
        return type.cast(p);
    }
}
