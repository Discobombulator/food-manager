package ru.foodmanager.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.repository.DiscoveryQueryRepository;
import ru.foodmanager.repository.ReactionRepository;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ReactionService {
    private final DiscoveryQueryRepository queries;
    private final ReactionRepository reactions;

    public ReactionService(DiscoveryQueryRepository queries, ReactionRepository reactions) {
        this.queries = queries;
        this.reactions = reactions;
    }

    @Transactional
    public Map<String, Object> react(UUID user, UUID dish, String reaction, Boolean favorite) {
        reactions.lockAccount(user);
        if (!queries.dishExists(dish))
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Объект не найден");
        if (Boolean.TRUE.equals(favorite)) reaction = "LIKE";
        if (reaction != null && !Set.of("LIKE", "SKIP").contains(reaction)) throw new IllegalArgumentException();
        int changed = 0;
        if (favorite == null && reaction == null) {
            changed += reactions.remove(user, dish);
        } else if (reaction != null) {
            changed += reactions.write(user, dish, reaction);
        }
        if (Boolean.TRUE.equals(favorite))
            changed += reactions.addFavorite(user, dish);
        if (Boolean.FALSE.equals(favorite) || "SKIP".equals(reaction) || (favorite == null && reaction == null))
            changed += reactions.removeFavorite(user, dish);
        if (changed > 0)
            reactions.incrementRevision(user);
        var result = reactions.decisions(user);
        var response = new HashMap<String, Object>();
        response.put("reaction", result.reactions().get(dish));
        response.put("favorite", result.favorites().contains(dish));
        return response;
    }
}
