package ru.foodmanager.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.model.MealAmounts.Nutrition;
import ru.foodmanager.repository.MealDiaryRepository;
import ru.foodmanager.repository.MealDiaryRepository.Slot;
import ru.foodmanager.repository.MealPlanRepository;
import ru.foodmanager.repository.PlanWriteRepository;
import ru.foodmanager.service.discovery.DiscoveryService;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class MealDiaryService {
    private static final Nutrition ZERO = new Nutrition(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

    private final MealDiaryRepository diary;
    private final MealPlanRepository plans;
    private final PlanWriteRepository writes;

    public MealDiaryService(MealDiaryRepository diary, MealPlanRepository plans, PlanWriteRepository writes) {
        this.diary = diary;
        this.plans = plans;
        this.writes = writes;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Period period(UUID user, UUID planId) {
        var plan = plans.findByIdAndUserId(planId, user).orElseThrow(DiscoveryService::notFound);
        var slots = diary.forPlan(user, planId);
        var byDate = byDate(slots);
        var start = plan.startDate();
        var end = start.plusDays(plan.daysCount() - 1);
        var days = start.datesUntil(end.plusDays(1))
                .map(date -> new Day(date, byDate.getOrDefault(date, List.of()))).toList();
        return new Period(planId, start, end, days, totals(slots));
    }

    @Transactional(readOnly = true)
    public CalendarMonth calendar(UUID user, LocalDate date) {
        var month = YearMonth.from(date);
        var first = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        var last = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        var byDate = byDate(diary.between(user, first, last));
        var days = first.datesUntil(last.plusDays(1))
                .map(day -> new Day(day, byDate.getOrDefault(day, List.of()))).toList();
        var plansToday = byDate.getOrDefault(date, List.of()).stream()
                .collect(Collectors.groupingBy(Slot::planId, LinkedHashMap::new, Collectors.toList()));
        var dailyPlans = plansToday.values().stream()
                .map(slots -> new DailyPlan(slots.getFirst().planId(), slots.getFirst().planStart(), totals(slots)))
                .toList();
        return new CalendarMonth(month, date, days, dailyPlans, totals(byDate.getOrDefault(date, List.of())));
    }

    @Transactional
    public LocalDate record(UUID user, UUID plan, UUID item, UUID version, int grams) {
        if (!writes.lockUser(user)) throw DiscoveryService.notFound();
        var slot = diary.findSlot(user, plan, item).orElseThrow(DiscoveryService::notFound);
        if (!slot.versionId().equals(version)) {
            throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT",
                    "Блюдо изменилось. Откройте дневник заново и проверьте порцию.");
        }
        if (grams == 0) {
            diary.clear(item);
        } else {
            diary.record(item, version, grams);
        }
        return slot.date();
    }

    private static Map<LocalDate, List<Slot>> byDate(List<Slot> slots) {
        return slots.stream().collect(Collectors.groupingBy(Slot::date));
    }

    private static Nutrition totals(List<Slot> slots) {
        return slots.stream().filter(slot -> slot.grams() != null)
                .map(slot -> slot.nutrition100g().forPortion(BigDecimal.valueOf(slot.grams())))
                .reduce(ZERO, Nutrition::plus);
    }

    public record Day(LocalDate date, List<Slot> slots) {
        public Nutrition nutrition() {
            return totals(slots);
        }

        public boolean recorded() {
            return slots.stream().anyMatch(slot -> slot.grams() != null);
        }
    }

    public record Period(UUID planId, LocalDate start, LocalDate end, List<Day> days, Nutrition nutrition) {}

    public record DailyPlan(UUID id, LocalDate start, Nutrition nutrition) {}

    public record CalendarMonth(YearMonth month, LocalDate date, List<Day> days, List<DailyPlan> plans, Nutrition nutrition) {}
}
