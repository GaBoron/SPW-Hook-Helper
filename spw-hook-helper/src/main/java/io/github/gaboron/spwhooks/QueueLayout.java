package io.github.gaboron.spwhooks;

import java.io.*;
import java.lang.reflect.*;
import java.util.*;

import static io.github.gaboron.spwhooks.SpwHooks.unique;

/** The two order/index pairs have identical types. Use labels for data classes and direct constructor slots for plain tuples. */
public record QueueLayout(Class<?> state, Class<?> entry, Method mode, Method original, Method index,
                          Method shuffled, Method shuffledIndex, Method ready, Method slot, Method media) {
    static Class<?> element(Type container) {
        var arguments = ((ParameterizedType) container).getActualTypeArguments();
        if (arguments.length != 1) throw new IllegalArgumentException(container.getTypeName());
        Type item = arguments[0];
        return (Class<?>) (item instanceof ParameterizedType p ? p.getRawType() : item);
    }

    static QueueLayout inspect(Class<?> state, Class<?> mode) throws Exception {
        String descriptor = "(" + mode.descriptorString() + "Ljava/util/List;ILjava/util/List;IZ)V";
        var getters = !state.isRecord() && state.getMethod("toString").getDeclaringClass() != Object.class
                ? new Method[] {
                    ModelFields.getter(state, "mode", mode),
                    ModelFields.getter(state, "normalQueue", List.class),
                    ModelFields.getter(state, "normalIndex", int.class),
                    ModelFields.getter(state, "randomQueue", List.class),
                    ModelFields.getter(state, "randomIndex", int.class),
                    ModelFields.getter(state, "readyToSave", boolean.class)
                } : getters(state, descriptor);
        var entry = element(getters[1].getGenericReturnType());
        if (element(getters[3].getGenericReturnType()) != entry) throw new IOException("Queue entry types differ");
        var slot = unique(entry.getDeclaredMethods(), m -> !Modifier.isStatic(m.getModifiers()) && Modifier.isPublic(m.getModifiers())
                && m.getParameterCount() == 0
                && m.getReturnType() == int.class && !m.getName().equals("hashCode"), "entry slot");
        var media = unique(entry.getMethods(), m -> !Modifier.isStatic(m.getModifiers()) && Modifier.isPublic(m.getModifiers())
                && m.getParameterCount() == 0
                && m.getReturnType() == Object.class, "entry media");
        return new QueueLayout(state, entry, getters[0], getters[1], getters[2], getters[3],
                getters[4], getters[5], slot, media);
    }

    static Method[] getters(Class<?> state, String descriptor) throws Exception {
        var fields = ModelFields.constructorFields(state, null);
        var params = java.lang.invoke.MethodType.fromMethodDescriptorString(descriptor, state.getClassLoader());
        if (!fields.stream().map(Field::getType).toList().equals(params.parameterList()))
            throw new IOException("Incomplete constructor getters");
        var getters = new Method[fields.size()];
        for (int i = 0; i < fields.size(); i++) {
            try {
                getters[i] = ModelFields.getter(fields.get(i));
            } catch (ReflectiveOperationException failure) {
                throw new IOException("Getter count for " + fields.get(i), failure);
            }
        }
        return getters;
    }
}
