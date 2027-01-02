package io.github.gaboron.reload;

import com.xuncorp.spw.workshop.api.PluginContext;
import com.xuncorp.spw.workshop.api.SpwPlugin;
import com.xuncorp.spw.workshop.api.WorkshopApi;
import io.github.gaboron.spwhooks.WorkshopLifecycle;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.pf4j.PluginState;
import org.pf4j.PluginWrapper;

public final class ReloadPlugin extends SpwPlugin {
    private ScheduledExecutorService worker;

    public ReloadPlugin(PluginContext context) {
        super(context);
    }

    @Override public void start() {
        var api = WorkshopApi.Companion.getInstance();
        var inbox = new Inbox(Path.of(System.getProperty("user.home"), ".spw-modkit"));
        var executor = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name("spw-hot-reload").factory());
        worker = executor;
        executor.scheduleWithFixedDelay(() -> {
            try {
                inbox.poll((id, file, work) -> {
                    synchronized (api) {
                        if (executor.isShutdown()) throw new IllegalStateException("Reload plugin stopped");
                        var host = new Workshop(api, WorkshopLifecycle.resolve(api.getClass()));
                        Replacement.apply(host, id, file, work);
                    }
                });
            } catch (Exception | LinkageError error) {
                System.err.println("SPW Hot Reload: " + error);
            }
        }, 1, 1, TimeUnit.SECONDS);
    }

    @Override public void stop() {
        if (worker != null) worker.shutdown();
    }

    private record Workshop(WorkshopApi api, WorkshopLifecycle methods) implements Replacement.Host {
        private Object call(Method method, Object... arguments) throws Exception {
            try {
                return method.invoke(api, arguments);
            } catch (InvocationTargetException error) {
                throw new IllegalStateException("Workshop: " + error.getCause(), error.getCause());
            }
        }

        public Replacement.Instance find(String id) throws Exception {
            Replacement.Instance result = null;
            for (Object item : (List<?>) call(methods.plugins())) {
                var plugin = (PluginWrapper) item;
                if (plugin.getDescriptor().getDependencies().stream().anyMatch(d -> id.equals(d.getPluginId())))
                    throw new IllegalStateException("Dependent plugin: " + plugin.getPluginId());
                if (!id.equals(plugin.getPluginId())) continue;
                if (result != null) throw new IllegalStateException("Duplicate plugin: " + id);
                result = new Replacement.Instance(plugin.getPluginClassLoader(), plugin.getPluginPath(),
                        plugin.getDescriptor().getVersion(), plugin.getPluginState() == PluginState.STARTED);
            }
            return result;
        }

        public void update(String id, Path archive) throws Exception {
            call(methods.update(), id, archive.toFile());
        }

        public void start(String id) throws Exception {
            call(methods.start(), id);
        }
    }
}
