package ru.foodmanager.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import ru.foodmanager.exception.ApiException;

import java.util.List;

public record GuestReaction(@Min(1) @Max(1073741823) long discoveryKey, @Min(1) @Max(3) int state) {
    public static List<GuestReaction> decode(List<GuestReaction> legacy, List<Long> packed) {
        if (packed == null) return legacy == null ? List.of() : legacy;
        if (legacy != null) throw ApiException.invalidGuestState();
        return packed.stream().map(value -> {
            int state = (int) (value & 3);
            if (state == 0) throw ApiException.invalidGuestState();
            return new GuestReaction(value >>> 2, state);
        }).toList();
    }
}
