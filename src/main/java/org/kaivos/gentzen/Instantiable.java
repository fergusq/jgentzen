package org.kaivos.gentzen;

import static java.util.stream.Collectors.toList;
import static org.kaivos.gentzen.Utils.fromEntries;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public interface Instantiable<T> {
    T withInstance(long instance);

    public static <K, T extends Instantiable<? extends T>> Map<
        K,
        T
    > mapWithInstance(Map<K, T> map, long instance) {
        return map
            .entrySet()
            .stream()
            .map(e ->
                Map.entry(e.getKey(), e.getValue().withInstance(instance))
            )
            .collect(fromEntries());
    }

    public static <T extends Instantiable<? extends T>> List<T> listWithInstance(
        Collection<T> list,
        long instance
    ) {
        return list
            .stream()
            .map(i -> i.withInstance(instance))
            .collect(toList());
    }

    public static <T extends Instantiable<? extends T>> Stream<T> streamWithInstance(
        Collection<T> list,
        long instance
    ) {
        return list.stream().map(i -> i.withInstance(instance));
    }
}
