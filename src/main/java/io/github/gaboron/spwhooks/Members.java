package io.github.gaboron.spwhooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

/** JVM descriptors from bytecode are checked again when resolved in the host loader. */
public final class Members {
    private Members() {}

    public static Method method(ClassLoader loader, String owner, String name, String descriptor)
            throws ReflectiveOperationException {
        var matches = Arrays.stream(loader.loadClass(owner.replace('/', '.')).getDeclaredMethods())
                .filter(m -> m.getName().equals(name) && descriptor.equals(descriptor(m))).toList();
        if (matches.size() != 1 || !matches.getFirst().trySetAccessible())
            throw new NoSuchMethodException(owner + "." + name + descriptor);
        return matches.getFirst();
    }

    public static String descriptor(Method method) {
        return java.lang.invoke.MethodType.methodType(method.getReturnType(), method.getParameterTypes())
                .descriptorString();
    }

    public static Method internal(Class<?> type, String name, Class<?> result, Class<?>... params)
            throws ReflectiveOperationException {
        return SpwHooks.unique(type.getDeclaredMethods(), m ->
                (m.getName().equals(name) || m.getName().startsWith(name + "$"))
                && !m.isSynthetic() && Modifier.isPublic(m.getModifiers()) && !Modifier.isStatic(m.getModifiers())
                && m.getReturnType() == result && Arrays.equals(m.getParameterTypes(), params), name);
    }

    public static Field field(ClassLoader loader, String owner, String name, String descriptor)
            throws ReflectiveOperationException {
        var matches = Arrays.stream(loader.loadClass(owner.replace('/', '.')).getDeclaredFields())
                .filter(f -> f.getName().equals(name) && f.getType().descriptorString().equals(descriptor)).toList();
        if (matches.size() != 1 || !matches.getFirst().trySetAccessible())
            throw new NoSuchFieldException(owner + "." + name);
        return matches.getFirst();
    }
}
