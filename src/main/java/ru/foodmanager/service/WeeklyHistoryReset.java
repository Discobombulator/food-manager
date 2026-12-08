package ru.foodmanager.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.repository.ReactionRepository;

@Component
public class WeeklyHistoryReset {
    private static final Logger log = LoggerFactory.getLogger(WeeklyHistoryReset.class);

    private final ReactionRepository reactions;

    public WeeklyHistoryReset(ReactionRepository reactions) {
        this.reactions = reactions;
    }

    @Scheduled(cron = "0 0 0 * * MON", zone = "Asia/Yekaterinburg")
    @Transactional
    public void reset() {
        int users = reactions.resetWeeklyHistory();
        if (users > 0) log.info("Weekly reaction history reset for {} users", users);
    }
}
