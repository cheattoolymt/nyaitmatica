package fi.dy.masa.litematica.printerplus;

import java.util.ArrayDeque;
import java.util.Deque;

/** Rolling wall-clock throughput, including travel and supply. */
final class BuildEstimate {
    private static final long SAMPLE_INTERVAL = 5_000L;
    private static final long WINDOW = 120_000L;
    private final Deque<Sample> samples = new ArrayDeque<>();

    private static final class Sample {
        final long time;
        final int placed;

        Sample(long time, int placed) {
            this.time = time;
            this.placed = placed;
        }
    }

    void reset(long now) {
        samples.clear();
        samples.add(new Sample(now, 0));
    }

    void sample(long now, int placed) {
        if (samples.isEmpty() || now - samples.getLast().time >= SAMPLE_INTERVAL) {
            samples.addLast(new Sample(now, placed));
        }
        while (samples.size() > 1 && now - samples.getFirst().time > WINDOW) {
            samples.removeFirst();
        }
    }

    long seconds(long now, int placed, int remaining) {
        if (samples.isEmpty() || remaining <= 0) return -1;
        Sample start = samples.getFirst();
        long millis = now - start.time;
        int progress = placed - start.placed;
        return progress < 8 || millis < 20_000L ? -1
                : (long) Math.ceil((millis / 1000.0) * remaining / progress);
    }
}
