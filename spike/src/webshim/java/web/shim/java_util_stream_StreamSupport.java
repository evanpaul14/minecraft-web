package web.shim;

import java.util.Spliterator;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

/** Eager (not lazy): drains the spliterator into a stream builder. */
public final class java_util_stream_StreamSupport {
    private java_util_stream_StreamSupport() {}

    public static IntStream intStream(Spliterator.OfInt spliterator, boolean parallel) {
        IntStream.Builder b = IntStream.builder();
        while (spliterator.tryAdvance((java.util.function.IntConsumer) b)) { }
        return b.build();
    }

    public static LongStream longStream(Spliterator.OfLong spliterator, boolean parallel) {
        LongStream.Builder b = LongStream.builder();
        while (spliterator.tryAdvance((java.util.function.LongConsumer) b)) { }
        return b.build();
    }
}
