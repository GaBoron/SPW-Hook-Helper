package io.github.gaboron.spwhooks.navigation;

import io.github.gaboron.spwhooks.DesktopHooks;
import io.github.gaboron.spwhooks.HookPointCache;
import io.github.gaboron.spwhooks.SpwHooks;
import java.util.Map;
import static io.github.gaboron.spwhooks.navigation.HostBytecodeIndex.*;

/** Finds the player menu builder so the host keeps ownership of rendering and existing actions. */
public final class HostPlayerMenuDiscovery {
    public static final String POINT_ID = "navigation.playerMenu";
    public static final HookPointCache.Codec<Targets> CACHE_CODEC = new HookPointCache.Codec<>() {
        @Override
        public void encode(Targets value, Map<String, String> out) {
            out.put("builder.owner", value.builder().owner());
            out.put("builder.name", value.builder().name());
            out.put("builder.descriptor", value.builder().descriptor());
            out.put("scopeParameter", Integer.toString(value.scopeParameter()));
        }

        @Override
        public Targets decode(Map<String, String> in) {
            var builder = new Method(
                    HookPointCache.requireValue(in, "builder.owner"),
                    HookPointCache.requireValue(in, "builder.name"),
                    HookPointCache.requireValue(in, "builder.descriptor"));
            int scopeParameter = Integer.parseInt(HookPointCache.requireValue(in, "scopeParameter"));
            if (scopeParameter < 0 || scopeParameter > 64) {
                throw new IllegalArgumentException("Invalid scopeParameter: " + scopeParameter);
            }
            return new Targets(builder, scopeParameter);
        }
    };

    public record Targets(Method builder, int scopeParameter) {}

    public static Targets discover(ClassLoader loader) throws ReflectiveOperationException {
        var method = new SpwHooks(loader).resolve(DesktopHooks.PLAYER_MENU);
        var descriptor = java.lang.invoke.MethodType.methodType(method.getReturnType(), method.getParameterTypes());
        var key = new Method(method.getDeclaringClass().getName().replace('.', '/'), method.getName(),
                descriptor.toMethodDescriptorString());
        return new Targets(key, method.getParameterCount() - 1);
    }
}
