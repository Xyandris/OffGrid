package com.example.offgrid;

/** Dokładny punkt odczytu: czas serwera z nanosekundami oraz ID wiadomości. */
public final class ReadCursor implements Comparable<ReadCursor> {
    public final long seconds;
    public final int nanoseconds;
    public final String messageId;

    public ReadCursor(long seconds, int nanoseconds, String messageId) {
        if (nanoseconds < 0 || nanoseconds >= 1_000_000_000 ||
                messageId == null || messageId.isEmpty()) {
            throw new IllegalArgumentException("Invalid message cursor");
        }
        this.seconds = seconds;
        this.nanoseconds = nanoseconds;
        this.messageId = messageId;
    }

    @Override
    public int compareTo(ReadCursor other) {
        int result = Long.compare(seconds, other.seconds);
        if (result == 0) result = Integer.compare(nanoseconds, other.nanoseconds);
        if (result == 0) result = messageId.compareTo(other.messageId);
        return result;
    }

    public static ReadCursor latest(ReadCursor stored, ReadCursor received) {
        if (stored == null) return received;
        if (received == null) return stored;
        return stored.compareTo(received) >= 0 ? stored : received;
    }

    public static int countAfter(Iterable<ReadCursor> messages, ReadCursor read) {
        int count = 0;
        for (ReadCursor message : messages) {
            if (read == null || message.compareTo(read) > 0) count++;
        }
        return count;
    }
}
