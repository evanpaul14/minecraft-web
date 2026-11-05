package java.lang;

import java.util.function.Function;
import java.util.stream.Stream;

/** Web shim: no stack introspection. getCallerClass fails; walk yields nothing. */
public final class StackWalker {
    public enum Option { RETAIN_CLASS_REFERENCE, SHOW_REFLECT_FRAMES, SHOW_HIDDEN_FRAMES }

    public interface StackFrame {
        String getClassName();
        String getMethodName();
        Class<?> getDeclaringClass();
        int getByteCodeIndex();
        String getFileName();
        int getLineNumber();
        boolean isNativeMethod();
        StackTraceElement toStackTraceElement();
    }

    private static final StackWalker INSTANCE = new StackWalker();

    private StackWalker() {}

    public static StackWalker getInstance() { return INSTANCE; }
    public static StackWalker getInstance(Option option) { return INSTANCE; }
    public static StackWalker getInstance(java.util.Set<Option> options) { return INSTANCE; }
    public static StackWalker getInstance(java.util.Set<Option> options, int estimateDepth) { return INSTANCE; }

    public Class<?> getCallerClass() { throw new UnsupportedOperationException("no stack introspection on the web"); }

    public <T> T walk(Function<? super Stream<StackFrame>, ? extends T> function) {
        return function.apply(Stream.<StackFrame>empty());
    }

    public void forEach(java.util.function.Consumer<? super StackFrame> action) {}
}
