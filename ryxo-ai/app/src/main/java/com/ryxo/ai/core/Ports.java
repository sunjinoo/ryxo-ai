package com.ryxo.ai.core;

/**
 * Builds an optional component by class name, so a package that leaves it out still starts.
 *
 * <p>{@link #create(String, Object...)} returns null when the class is not in this build. Callers treat null as "this
 * edition does not carry that component": the control is hidden or disabled and nothing throws at the user.
 */
public final class Ports {

    private Ports() {}

    /** The component, or null when this build does not include it. */
    public static Object create(String className, Object... args) {
        Class<?> type;
        try {
            type = Class.forName(className);
        } catch (ClassNotFoundException e) {
            return null;
        }
        for (java.lang.reflect.Constructor<?> c : type.getDeclaredConstructors()) {
            Class<?>[] params = c.getParameterTypes();
            if (params.length != args.length) continue;
            boolean fits = true;
            for (int i = 0; i < params.length; i++) {
                if (args[i] != null && !params[i].isInstance(args[i])) {
                    fits = false;
                    break;
                }
            }
            if (!fits) continue;
            try {
                return c.newInstance(args);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("cannot build " + className + ": " + e, e);
            }
        }
        throw new IllegalStateException(className + " has no constructor taking " + args.length + " arguments");
    }

    /**
     * Calls an instance method by name on an optional component. Returns null when the component is not in this build
     * or does not have the method, so a caller in every edition can ask a capability-only object a question without
     * naming its class.
     */
    public static Object call(Object target, String method, Object... args) {
        if (target == null) return null;
        for (java.lang.reflect.Method m : target.getClass().getMethods()) {
            if (!m.getName().equals(method) || m.getParameterCount() != args.length) continue;
            Class<?>[] params = m.getParameterTypes();
            boolean fits = true;
            for (int i = 0; i < params.length; i++) {
                if (args[i] != null && !params[i].isInstance(args[i])) {
                    fits = false;
                    break;
                }
            }
            if (!fits) continue;
            try {
                return m.invoke(target, args);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("cannot call " + method + ": " + e, e);
            }
        }
        return null;
    }

    /** Calls a static method on an optional component, and does nothing when this build does not carry it. */
    public static Object callStatic(String className, String method, Object... args) {
        Class<?> type;
        try {
            type = Class.forName(className);
        } catch (ClassNotFoundException e) {
            return null;
        }
        for (java.lang.reflect.Method m : type.getDeclaredMethods()) {
            if (!m.getName().equals(method) || m.getParameterCount() != args.length) continue;
            Class<?>[] params = m.getParameterTypes();
            boolean fits = true;
            for (int i = 0; i < params.length; i++) {
                if (args[i] != null && !params[i].isInstance(args[i])) {
                    fits = false;
                    break;
                }
            }
            if (!fits) continue;
            try {
                return m.invoke(null, args);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("cannot call " + className + "." + method + ": " + e, e);
            }
        }
        throw new IllegalStateException(className + " has no static " + method + " taking " + args.length + " arguments");
    }
}
