package io.github.gaboron.spwhooks;

import java.io.File;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeModel;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Synchronized operations on the host's WorkshopApi implementation. */
public record WorkshopLifecycle(Method plugins, Method update, Method start) {
    private static final String MANAGER = "org/pf4j/AbstractPluginManager.";

    public static WorkshopLifecycle resolve(Class<?> owner) throws IOException, ReflectiveOperationException {
        String resource = "/" + owner.getName().replace('.', '/') + ".class";
        try (var input = owner.getResourceAsStream(resource)) {
            if (input == null) throw new IOException(resource);
            var model = ClassFile.of().parse(input.readAllBytes());
            if (!model.thisClass().asSymbol().equals(owner.describeConstable().orElseThrow()))
                throw new IOException("Unexpected Workshop class");
            var methods = owner.getDeclaredMethods();
            Method list = SpwHooks.unique(methods, m -> m.getReturnType() == List.class
                    && m.getParameterCount() == 0 && matches(m, model, MANAGER + "getPlugins"),
                    "Workshop plugin list");
            Method update = SpwHooks.unique(methods, m -> m.getReturnType() == void.class
                    && List.of(m.getParameterTypes()).equals(List.of(String.class, File.class))
                    && matches(m, model, "com/xuncorp/spw/workshop/api/SpwPlugin.update",
                            MANAGER + "unloadPlugin", MANAGER + "getPlugin"), "Workshop update");
            Method start = SpwHooks.unique(methods, m -> m.getReturnType() == void.class
                    && List.of(m.getParameterTypes()).equals(List.of(String.class))
                    && matches(m, model, MANAGER + "enablePlugin", MANAGER + "startPlugin",
                            MANAGER + "disablePlugin"), "Workshop start");
            for (var method : List.of(list, update, start)) {
                if (!method.trySetAccessible()) throw new IllegalAccessException(method.toString());
            }
            return new WorkshopLifecycle(list, update, start);
        }
    }

    private static boolean matches(Method method, java.lang.classfile.ClassModel model, String... required) {
        int flags = method.getModifiers();
        if (Modifier.isStatic(flags) || !Modifier.isSynchronized(flags)) return false;
        var descriptor = java.lang.invoke.MethodType.methodType(method.getReturnType(), method.getParameterTypes());
        Set<String> calls = model.methods().stream()
                .filter(m -> m.methodName().equalsString(method.getName())
                        && m.methodType().equalsString(descriptor.descriptorString()))
                .flatMap(m -> m.code().stream()).flatMap(CodeModel::elementStream)
                .filter(InvokeInstruction.class::isInstance).map(InvokeInstruction.class::cast)
                .map(i -> i.owner().asInternalName() + "." + i.name().stringValue())
                .collect(Collectors.toSet());
        return calls.containsAll(List.of(required));
    }
}
