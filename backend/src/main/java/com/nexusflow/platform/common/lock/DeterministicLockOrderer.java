package com.nexusflow.platform.common.lock;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.ToIntFunction;

public final class DeterministicLockOrderer {

    public record WarehouseSkuKey(Long warehouseId, Long skuId) implements Comparable<WarehouseSkuKey> {
        private static final Comparator<WarehouseSkuKey> ORDER =
                Comparator.comparing(WarehouseSkuKey::warehouseId)
                        .thenComparing(WarehouseSkuKey::skuId);

        @Override
        public int compareTo(WarehouseSkuKey other) {
            return ORDER.compare(this, other);
        }
    }

    public record AggregatedSkuQuantity(Long warehouseId, Long skuId, int quantity) {}

    private DeterministicLockOrderer() {
    }

    public static <T> List<AggregatedSkuQuantity> aggregateAndSort(
            Collection<T> items,
            Function<T, Long> warehouseExtractor,
            Function<T, Long> skuExtractor,
            ToIntFunction<T> qtyExtractor) {
        Map<WarehouseSkuKey, Integer> aggregated = new TreeMap<>();
        for (T item : items) {
            WarehouseSkuKey key = new WarehouseSkuKey(warehouseExtractor.apply(item), skuExtractor.apply(item));
            aggregated.merge(key, qtyExtractor.applyAsInt(item), Integer::sum);
        }
        return aggregated.entrySet().stream()
                .map(e -> new AggregatedSkuQuantity(e.getKey().warehouseId(), e.getKey().skuId(), e.getValue()))
                .toList();
    }

    public static <T> List<Long> distinctSortedSkuIds(Collection<T> items, Function<T, Long> skuExtractor) {
        return items.stream()
                .map(skuExtractor)
                .distinct()
                .sorted()
                .toList();
    }
}
