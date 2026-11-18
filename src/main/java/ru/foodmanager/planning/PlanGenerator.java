package ru.foodmanager.planning;

import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Receives only LIKE candidates already checked by EligibilityService.
 */
@Service
public class PlanGenerator {
    public static final String ALGORITHM_VERSION = "rules-v1";

    public Generated generate(int days, long seed, List<Candidate> candidates) {
        if (days < 1 || days > 7) throw new IllegalArgumentException("Days must be between 1 and 7");
        var unique = new HashSet<UUID>();
        for (var candidate : candidates) {
            if (!unique.add(candidate.dishId())) throw new IllegalArgumentException("Duplicate dish candidate");
        }
        var pools = new EnumMap<MealType, List<Candidate>>(MealType.class);
        var counts = new EnumMap<MealType, Integer>(MealType.class);
        for (var meal : MealType.values()) {
            var pool = candidates.stream().filter(c -> c.meals().contains(meal))
                    .sorted(Comparator.comparing(Candidate::dishId)).toList();
            pools.put(meal, pool);
            counts.put(meal, pool.size());
        }
        if (counts.containsValue(0)) throw new InsufficientCandidates(counts);
        var random = new Random(seed);
        var usedCounts = new HashMap<UUID, Integer>();
        var previousDay = new EnumMap<MealType, UUID>(MealType.class);
        var result = new ArrayList<Selection>();
        for (int day = 1; day <= days; day++) {
            var usedToday = new HashSet<UUID>();
            var currentDay = new EnumMap<MealType, UUID>(MealType.class);
            for (var meal : MealType.values()) {
                Comparator<Candidate> priority = Comparator
                        .comparing((Candidate c) -> usedToday.contains(c.dishId()))
                        .thenComparingInt(c -> usedCounts.getOrDefault(c.dishId(), 0))
                        .thenComparing(c -> c.dishId().equals(previousDay.get(meal)))
                        .thenComparing(Comparator.comparingInt(Candidate::preferenceScore).reversed());
                var pool = pools.get(meal);
                var best = pool.stream().min(priority).orElseThrow();
                var ties = pool.stream().filter(c -> priority.compare(c, best) == 0).toList();
                var selected = ties.get(random.nextInt(ties.size()));
                result.add(new Selection(day, meal, selected, usedCounts.containsKey(selected.dishId())));
                usedToday.add(selected.dishId());
                usedCounts.merge(selected.dishId(), 1, Integer::sum);
                currentDay.put(meal, selected.dishId());
            }
            previousDay.clear();
            previousDay.putAll(currentDay);
        }
        return new Generated(List.copyOf(result), result.stream().anyMatch(Selection::repeated));
    }

    public enum MealType {BREAKFAST, LUNCH, SNACK, DINNER}

    public record Candidate(UUID dishId, UUID versionId, Set<MealType> meals, int preferenceScore) {
        public Candidate {
            meals = Set.copyOf(meals);
        }
    }

    public record Selection(int dayIndex, MealType mealType, Candidate candidate, boolean repeated) {
    }

    public record Generated(List<Selection> items, boolean repeatedDishes) {
    }

    public static class InsufficientCandidates extends IllegalArgumentException {
        private final Map<MealType, Integer> counts;

        InsufficientCandidates(Map<MealType, Integer> counts) {
            super("Нет понравившихся разрешённых блюд для всех приёмов пищи");
            this.counts = Collections.unmodifiableMap(new EnumMap<>(counts));
        }

        public Map<MealType, Integer> counts() {
            return counts;
        }

        public List<MealType> missingMealTypes() {
            return counts.entrySet().stream().filter(e -> e.getValue() == 0).map(Map.Entry::getKey).toList();
        }
    }
}
