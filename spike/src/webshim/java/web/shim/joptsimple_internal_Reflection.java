package web.shim;

import java.io.File;
import java.nio.file.Paths;
import joptsimple.ValueConverter;

/** joptsimple finds converters via reflective valueOf/constructor lookup, which TeaVM has no metadata for. */
public final class joptsimple_internal_Reflection {
    private joptsimple_internal_Reflection() {}

    private static final class Conv implements ValueConverter<Object> {
        private final Class<?> type;

        Conv(Class<?> type) { this.type = type; }

        @Override
        public Object convert(String s) {
            String n = type.getName();
            switch (n) {
                case "java.lang.String": return s;
                case "java.lang.Integer": case "int": return Integer.valueOf(s);
                case "java.lang.Long": case "long": return Long.valueOf(s);
                case "java.lang.Double": case "double": return Double.valueOf(s);
                case "java.lang.Float": case "float": return Float.valueOf(s);
                case "java.lang.Boolean": case "boolean": return Boolean.valueOf(s);
                case "java.io.File": return new File(s);
                case "java.nio.file.Path": return Paths.get(s);
                default: throw new IllegalArgumentException("no converter for " + n);
            }
        }

        @Override
        public Class<? extends Object> valueType() { return type; }

        @Override
        public String valuePattern() { return null; }
    }

    public static ValueConverter<?> override_findConverter(Class<?> clazz) { return new Conv(clazz); }
}
