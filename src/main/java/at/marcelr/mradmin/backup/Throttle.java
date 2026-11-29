package at.marcelr.mradmin.backup;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * Reads at most {@code bytesPerSecond} (0 = as fast as possible), counts what was read and stops with an exception
 * once {@code cancelled} says so - for packing (the disk shares with the server) and uploading (the line shares with
 * the players).
 */
final class Throttle extends FilterInputStream {

    /** Cancelled by MRadmin (shutting down, restart waited too long, "cancel" in the web). */
    static final class Cancelled extends IOException {
        Cancelled() {
            super("cancelled");
        }
    }

    private final long bytesPerSecond;
    private final AtomicLong counter;
    private final BooleanSupplier cancelled;
    private long windowStart = System.nanoTime();
    private long windowBytes;

    Throttle(InputStream in, long bytesPerSecond, AtomicLong counter, BooleanSupplier cancelled) {
        super(in);
        this.bytesPerSecond = bytesPerSecond;
        this.counter = counter;
        this.cancelled = cancelled;
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        int n = read(one, 0, 1);
        return n <= 0 ? -1 : one[0] & 0xFF;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (cancelled.getAsBoolean()) {
            throw new Cancelled();
        }
        int n = super.read(b, off, len);
        if (n > 0) {
            if (counter != null) {
                counter.addAndGet(n);
            }
            pace(n);
        }
        return n;
    }

    private void pace(int n) throws IOException {
        if (bytesPerSecond <= 0) {
            return;
        }
        windowBytes += n;
        long elapsed = System.nanoTime() - windowStart;
        long due = windowBytes * 1_000_000_000L / bytesPerSecond;
        if (due > elapsed) {
            try {
                Thread.sleep((due - elapsed) / 1_000_000L, (int) ((due - elapsed) % 1_000_000L));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new Cancelled();
            }
        }
        if (elapsed > 2_000_000_000L) {
            windowStart = System.nanoTime();
            windowBytes = 0;
        }
    }
}
