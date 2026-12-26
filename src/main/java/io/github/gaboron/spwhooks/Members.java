package io.github.gaboron.spwhooks;

import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** JVM descriptors from bytecode are checked again when resolved in the host loader. */
public final class Members {
    private Members() {}

    public static Method method(ClassLoader loader, String owner, String name, String descriptor)
            throws ReflectiveOperationException {
        var type = MethodType.fromMethodDescriptorString(descriptor, loader);
        var method = loader.loadClass(owner.replace('/', '.')).getDeclaredMethod(name, type.parameterArray());
        if (method.getReturnType() != type.returnType() || !method.trySetAccessible())
            throw new NoSuchMethodException(owner + "." + name + descriptor);
        return method;
    }

    public static Field field(ClassLoader loader, String owner, String name, String descriptor)
            throws ReflectiveOperationException {
        var field = loader.loadClass(owner.replace('/', '.')).getDeclaredField(name);
        if (!field.getType().descriptorString().equals(descriptor) || !field.trySetAccessible())
            throw new NoSuchFieldException(owner + "." + name);
        return field;
    }
}
