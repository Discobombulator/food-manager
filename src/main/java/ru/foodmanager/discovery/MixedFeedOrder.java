package ru.foodmanager.discovery;

import ru.foodmanager.planning.PlanGenerator.MealType;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;

/** Produces a stable traversal independent of page size. */
final class MixedFeedOrder {
    private MixedFeedOrder() {}

    record Candidate<T>(long key, MealType type, int preferenceScore, T value) {}

    static <T> List<Candidate<T>> order(List<Candidate<T>> candidates, byte[] seed) {
        return order(candidates, seed, null);
    }

    static <T> List<Candidate<T>> order(List<Candidate<T>> candidates, byte[] seed, MealType previous) {
        var digest = sha256();
        var groups = new EnumMap<MealType, ArrayDeque<Candidate<T>>>(MealType.class);
        candidates.stream()
                .map(candidate -> new Ranked<>(candidate, rank(digest, seed, 0, candidate.key())))
                .sorted(Comparator.<Ranked<T>>comparingInt(r -> r.candidate().preferenceScore()).reversed()
                        .thenComparing(Ranked::rank, Long::compareUnsigned)
                        .thenComparingLong(r -> r.candidate().key()))
                .map(Ranked::candidate)
                .forEach(candidate -> groups.computeIfAbsent(candidate.type(), type -> new ArrayDeque<>()).add(candidate));

        var result = new ArrayList<Candidate<T>>(candidates.size());
        for (long cycle = 0; !groups.isEmpty(); cycle++) {
            var types = new ArrayList<>(groups.keySet());
            long cycleNumber = cycle;
            types.sort(Comparator.<MealType, Long>comparing(
                    type -> rank(digest, seed, cycleNumber + 1, type.ordinal()), Long::compareUnsigned)
                    .thenComparingInt(Enum::ordinal));
            if (types.size() > 1 && types.getFirst() == previous) {
                types.add(types.removeFirst());
            }
            for (MealType type : types) {
                var group = groups.get(type);
                result.add(group.removeFirst());
                if (group.isEmpty()) groups.remove(type);
                previous = type;
            }
        }
        return List.copyOf(result);
    }

    private record Ranked<T>(Candidate<T> candidate, long rank) {}

    private static long rank(MessageDigest digest, byte[] seed, long domain, long key) {
        digest.update(seed);
        return ByteBuffer.wrap(digest.digest(ByteBuffer.allocate(16).putLong(domain).putLong(key).array())).getLong();
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
