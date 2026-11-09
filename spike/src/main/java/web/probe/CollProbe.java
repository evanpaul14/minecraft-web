package web.probe;

import java.util.*;

/** Checks Set.of/Set.copyOf/Map.of/Map.copyOf (patched TTemplateCollections) against HashSet/HashMap on random data. */
public final class CollProbe {
    public static void main(String[] args) {
        Random r = new Random(42);
        int failures = 0;
        for (int round = 0; round < 400; round++) {
            int n = 3 + r.nextInt(round < 200 ? 12 : 300);
            List<Object> src = new ArrayList<>();
            for (int i = 0; i < n; i++) src.add(r.nextBoolean() ? (Object) ("k" + r.nextInt(n * 2)) : (Object) Integer.valueOf(r.nextInt(n * 2) - n));
            Set<Object> ref = new HashSet<>(src);
            Set<Object> copy = Set.copyOf(src); // duplicates ignored
            Object[] distinct = ref.toArray();
            Set<Object> of = Set.of(distinct);  // no duplicates
            Map<Object, Object> refMap = new HashMap<>();
            for (Object o : distinct) refMap.put(o, "v" + o);
            Map<Object, Object> mapCopy = Map.copyOf(refMap);
            if (copy.size() != ref.size() || of.size() != ref.size() || mapCopy.size() != refMap.size()) { failures++; System.out.println("size mismatch n=" + n); }
            if (!new HashSet<>(copy).equals(ref) || !new HashSet<>(of).equals(ref)) { failures++; System.out.println("iteration mismatch n=" + n); }
            for (int q = -n - 2; q < n * 2 + 2; q++) {
                for (Object k : new Object[] { "k" + q, Integer.valueOf(q) }) {
                    boolean want = ref.contains(k);
                    if (copy.contains(k) != want || of.contains(k) != want || mapCopy.containsKey(k) != want
                        || !Objects.equals(mapCopy.get(k), refMap.get(k))
                        || mapCopy.entrySet().contains(Map.entry(k, "v" + k)) != want) { failures++; if (failures < 10) System.out.println("lookup mismatch " + k + " n=" + n); }
                }
            }
            try { Set.of(distinct.length > 0 ? distinct[0] : "x", distinct.length > 0 ? distinct[0] : "x", "y"); failures++; System.out.println("Set.of accepted a duplicate"); }
            catch (IllegalArgumentException expected) {}
        }
        List<String> big = new ArrayList<>();
        for (int i = 0; i < 1000; i++) big.add("e" + i);
        Set<String> bigSet = Set.copyOf(big);
        long t0 = System.currentTimeMillis();
        int hits = 0;
        for (int i = 0; i < 200_000; i++) if (bigSet.contains("m" + (i % 1000))) hits++;
        System.out.println("COLLPROBE 200k misses on a 1000-element Set.copyOf: " + (System.currentTimeMillis() - t0) + " ms (hits " + hits + ")");
        System.out.println(failures == 0 ? "COLLPROBE OK" : "COLLPROBE FAILURES " + failures);
    }
}
