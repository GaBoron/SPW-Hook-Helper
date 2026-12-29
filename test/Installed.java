import java.io.File;
import java.util.List;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** Exercise the actual embedded resolvers without starting a plugin or registering a hook. */
public final class Installed {
    public enum Mode { SEQUENTIAL }
    public record Entry(int token, Object song) {}
    public record Old(Mode mode, List<Entry> normal, int index, List<Entry> shuffled, int cursor, boolean ready) {}
    public record Renamed(Mode m, List<Entry> y, int c, List<Entry> x, int b, boolean r) {}
    public record Ambiguous(Mode m, List<Entry> y, int c, List<Entry> x, int b, boolean r) {
        public int extra() { return b; }
    }

    // Run one consumer against two layouts with all host type and getter names changed.
    private static void checkLayout(ClassLoader plugin) throws Exception {
        var type = plugin.loadClass("io.github.gaboron.spwhooks.QueueLayout");
        var inspect = type.getDeclaredMethod("inspect", Class.class, Class.class);
        inspect.setAccessible(true);
        var list = List.of(new Entry(1, "first"), new Entry(2, "second"));
        for (var model : List.of(Old.class, Renamed.class)) {
            var layout = inspect.invoke(null, model, Mode.class);
            var instance = model.getConstructors()[0].newInstance(Mode.SEQUENTIAL, list, 0, list.reversed(), 1, true);
            var getter = (java.lang.reflect.Method) type.getMethod("shuffledIndex").invoke(layout);
            if (!getter.invoke(instance).equals(1)) throw new AssertionError(model);
        }
        try {
            inspect.invoke(null, Ambiguous.class, Mode.class);
            throw new AssertionError("duplicate getter accepted");
        } catch (java.lang.reflect.InvocationTargetException expected) {
            if (!(expected.getCause() instanceof java.io.IOException e && e.getMessage().contains("Getter count")))
                throw expected;
        }
    }

    private static Object companion(Class<?> type) throws ReflectiveOperationException {
        return type.getField("Companion").get(null);
    }

    public static void main(String[] args) throws Exception {
        var host = Installed.class.getClassLoader();
        String root = "io.github.gaboron.spwhooks.";
        Path archive = Path.of(args[0]);
        for (int index = 1; index < args.length; index += 2) {
            String plugin = args[index];
            var artifact = Path.of(args[index + 1]);
            URL classes = new java.net.URI("jar:" + artifact.toUri() + "!/classes/").toURL();
            try (var loader = new URLClassLoader(new URL[]{classes}, host)) {
                var version = loader.loadClass(root + "SpwHooks").getField("VERSION").get(null);
                if (!"0.1.4".equals(version) || loader.loadClass(root + "SpwHooks").getClassLoader() != loader) throw new AssertionError(artifact + ": " + version);
                checkLayout(loader);
                var event = loader.loadClass(root + "HostEvent");
                var singing = event.getField("changeSingingEnabled").get(null);
                event.getMethod("resolve", ClassLoader.class).invoke(singing, host);
                switch (plugin) {
                    case "io.github.gaboron.amllspw" -> {
                        var lyrics = companion(loader.loadClass(root + "lyrics.NativeLyricsTarget"));
                        var cacheType = loader.loadClass(root + "HookPointCache");
                        var noCache = cacheType.getMethod("disabled").invoke(null);
                        lyrics.getClass().getMethod("discover", File.class, cacheType).invoke(lyrics, archive.toFile(), noCache);
                        var player = companion(loader.loadClass(root + "compose.NativePlayerTarget"));
                        player.getClass().getMethod("discover", File.class).invoke(player, archive.toFile());
                        loader.loadClass(plugin + ".host.NativeMixHooks").getConstructor(ClassLoader.class, File.class)
                                .newInstance(host, archive.toFile());
                    }
                    case "dev.gaboron.enhancement" -> {
                        loader.loadClass(plugin + ".audio.AudioBindings").getConstructor(ClassLoader.class).newInstance(host);
                        var bar = companion(loader.loadClass(root + "compose.PlayerBarTargets"));
                        var api = host.loadClass("com.xuncorp.spw.workshop.api.WorkshopApi");
                        var targets = bar.getClass().getMethod("resolve", Class.class).invoke(bar, api);
                        for (var getter : List.of("getCapsule", "getExpandedTime", "getUiArtist")) {
                            if (targets.getClass().getMethod(getter).invoke(targets) == null)
                                throw new AssertionError("Missing player bar binding on reference host: " + getter);
                        }
                    }
                    case "dev.gaboron.echo" -> {
                        var sidebar = companion(loader.loadClass(root + "compose.SidebarSymbols"));
                        sidebar.getClass().getMethod("resolve", ClassLoader.class).invoke(sidebar, host);
                    }
                    case "io.github.gaboron.spwisland" -> {
                        var player = companion(loader.loadClass(root + "compose.HostPlayerTarget"));
                        player.getClass().getMethod("discover", Path.class).invoke(player, archive);
                    }
                    case "dev.gaboron.spwlyrics" -> {
                        String ui = root + "navigation.";
                        var type = loader.loadClass(ui + "HostBytecodeIndex");
                        var data = type.getMethod("read", Path.class).invoke(null, archive);
                        loader.loadClass(ui + "HostUiDiscovery").getMethod("discover", type).invoke(null, data);
                        loader.loadClass(ui + "HostPlayerMenuDiscovery").getMethod("discover", ClassLoader.class)
                                .invoke(null, host);
                    }
                    case "dev.gaboron.spwtrackmix" -> {
                        var source = loader.loadClass(plugin + ".HostPlaybackSource").getDeclaredConstructor(ClassLoader.class);
                        source.setAccessible(true);
                        source.newInstance(host);
                    }
                    default -> loader.loadClass(root + "playback.ArtworkBindings")
                            .getConstructor(ClassLoader.class).newInstance(host);
                }
                System.out.println("Resolved " + artifact.getFileName());
            }
        }
    }
}
