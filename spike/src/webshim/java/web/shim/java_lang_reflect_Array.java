package web.shim;

import java.lang.reflect.Array;

public final class java_lang_reflect_Array {
    private java_lang_reflect_Array() {}

    public static Object newInstance(Class<?> componentType, int[] dimensions) {
        return build(componentType, dimensions, 0);
    }

    private static Object build(Class<?> type, int[] dims, int at) {
        if (at == dims.length - 1) return Array.newInstance(type, dims[at]);
        // element type of this level is an array of the remaining dimensions
        Class<?> elem = type;
        for (int i = at + 1; i < dims.length; i++) elem = Array.newInstance(elem, 0).getClass();
        Object arr = Array.newInstance(elem, dims[at]);
        for (int i = 0; i < dims[at]; i++) Array.set(arr, i, build(type, dims, at + 1));
        return arr;
    }
}
