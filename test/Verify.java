package io.github.gaboron.spwhooks;

import java.util.List;
import static io.github.gaboron.spwhooks.SpwHooks.*;

public class Verify {
    public static void main(String[] args) throws Exception {
        if (!VERSION.equals(args[0])) throw new AssertionError("version mismatch");
        QueueFixture.check();
        CacheFixture.check();
        ArchiveScanFixture.check();
        HostVariationFixture.check();
        var hooks = new SpwHooks(Verify.class.getClassLoader());
        var custom = new Point<>("test", host -> new Object());
        if (hooks.resolve(custom) != hooks.resolve(custom)
                || hooks.resolve(custom) == new SpwHooks(hooks.loader()).resolve(custom)) throw new AssertionError();
        for (var values : List.of(new Integer[0], new Integer[]{1, 2})) {
            try {
                hooks.resolve(new Point<>("ambiguous", h -> unique(values, v -> true, "number")));
                throw new AssertionError("unsafe match");
            } catch (ReflectiveOperationException expected) {
                if (!expected.getMessage().contains("ambiguous")) throw expected;
            }
        }
        if (args[1].isEmpty()) {
            System.out.println("No -PspwArchive supplied, skipping SPW checks");
            return;
        }
        // Keep real player classes out of the synthetic fixtures' parent loader.
        var archive = java.nio.file.Path.of(args[1]).toUri().toURL();
        try (var loader = new java.net.URLClassLoader(new java.net.URL[]{archive}, hooks.loader())) {
            verifyHost(new SpwHooks(loader));
        }
    }

    private static void verifyHost(SpwHooks hooks) throws Exception {
        for (var point : List.of(PLAYBACK, SERVICE_FIELD, SPEED, CHANGE_SPEED, CHANGE_VOLUME,
                QUEUE_FLOW, CHANGE_MODE, ENTRY_KEY, TITLE, ARTIST, LYRICS_CLOCK,
                AudioHooks.FILE_STREAM, AudioHooks.FILE_DECODER, AudioHooks.SOURCE,
                DesktopHooks.NAVIGATION, DesktopHooks.PLAYER_MENU))
            System.out.println(hooks.resolve(point));
        var balance = new io.github.gaboron.spwhooks.audio.ReplayGainBindings(hooks.loader());
        System.out.println(balance.getApplied() + " -> " + balance.getGain());
        for (var event : HostEvent.values()) event.resolve(hooks.loader());
        System.out.println("Verified " + HostEvent.values().length + " host events");
        var withoutHints = new SpwHooks(new ClassLoader(hooks.loader()) {
            @Override public java.io.InputStream getResourceAsStream(String name) {
                if (name.startsWith("androidx/compose/ui/")) return null;
                return super.getResourceAsStream(name);
            }
        });
        for (var point : List.of(DesktopHooks.NAVIGATION, DesktopHooks.PLAYER_MENU))
            if (!hooks.resolve(point).equals(withoutHints.resolve(point))) throw new AssertionError("UI fallback");
        var media = hooks.loader().loadClass(MEDIA).getConstructors()[0]
                .newInstance("id", "title", "artist", "album", "albumArtist", "path");
        for (var field : java.util.Map.of(MEDIA_ID, "id", TITLE, "title", ARTIST, "artist", MEDIA_PATH, "path").entrySet())
            if (!field.getValue().equals(hooks.resolve(field.getKey()).invoke(media))) throw new AssertionError(field);
        var q = hooks.resolve(QUEUE);
        var mode = q.mode().getReturnType().getEnumConstants()[0];
        var a = q.entry().getConstructors()[0].newInstance(7, "A");
        var b = q.entry().getConstructors()[0].newInstance(8, "B");
        var state = q.state().getConstructors()[0].newInstance(mode, List.of(a,b), 0, List.of(b,a), 1, true);
        if (q.mode().invoke(state) != mode || !q.original().invoke(state).equals(List.of(a,b))
                || !q.shuffled().invoke(state).equals(List.of(b,a)) || (int) q.index().invoke(state) != 0
                || (int) q.shuffledIndex().invoke(state) != 1 || !(boolean) q.ready().invoke(state)
                || (int) q.slot().invoke(a) != 7 || !"B".equals(q.media().invoke(b))) throw new AssertionError(q);
    }
}
