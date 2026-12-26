package io.github.gaboron.spwhooks;

import java.util.List;

/** Renamed getters, reordered assignments and identical media in two different slots. */
final class QueueFixture {
    enum Mode { Random }

    record Row(int number, Object value) {}

    static class Snapshot {
        private final Mode m;
        private final List<Row> x;
        private final List<Row> y;
        private final int i;
        private final int j;
        private final boolean r;

        Snapshot(Mode mode, List<Row> original, int index, List<Row> shuffled, int shuffledIndex, boolean ready) {
            y = shuffled;
            j = shuffledIndex;
            r = ready;
            i = index;
            x = original;
            m = mode;
        }

        public List<Row> a() { return y; }
        public Mode b() { return m; }
        public boolean c() { return r; }
        public int d() { return j; }
        public int e() { return i; }
        public List<Row> f() { return x; }
    }

    static void check() throws Exception {
        var layout = QueueLayout.inspect(Snapshot.class, Mode.class);
        var one = new Row(5, "same");
        var two = new Row(8, "same");
        var snapshot = new Snapshot(Mode.Random, List.of(one, two), 1, List.of(two, one), 0, true);
        if (!layout.original().invoke(snapshot).equals(List.of(one, two))
                || !layout.shuffled().invoke(snapshot).equals(List.of(two, one))
                || (int) layout.index().invoke(snapshot) != 1 || (int) layout.shuffledIndex().invoke(snapshot) != 0
                || (int) layout.slot().invoke(one) != 5 || !layout.media().invoke(two).equals("same"))
            throw new AssertionError("Queue layout lost occurrence identity");
    }
}
