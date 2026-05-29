package io.github.matheusthoffmann.xadrezweb.service;

import io.github.matheusthoffmann.xadrezweb.domain.match.Match;
import io.github.matheusthoffmann.xadrezweb.domain.match.MatchStatus;
import io.github.matheusthoffmann.xadrezweb.domain.user.User;
import io.github.matheusthoffmann.xadrezweb.repository.MatchRepository;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class MatchmakingService {

    private final Queue<User> queue = new LinkedList<>();
    private final Map<Long, Long> readyMatchByUserId = new HashMap<>();

    private final MatchRepository matchRepository;
    private final GameManager gameManager;

    public MatchmakingService(MatchRepository matchRepository,
                              GameManager gameManager) {
        this.matchRepository = matchRepository;
        this.gameManager = gameManager;
    }

    public synchronized Match findMatch(User user) {
        List<Match> activeMatches = matchRepository.findByUserAndStatusOrderByIdDesc(
                user,
                MatchStatus.IN_PROGRESS
        );
        if (!activeMatches.isEmpty()) {
            cancel(user.getId());
            return activeMatches.get(0);
        }

        Long readyMatchId = readyMatchByUserId.remove(user.getId());
        if (readyMatchId != null) {
            Match readyMatch = matchRepository.findById(readyMatchId).orElse(null);
            if (readyMatch == null) {
                return null;
            }
            return readyMatch;
        }

        if (isUserQueued(user.getId())) {
            return null;
        }

        if (queue.isEmpty()) {
            queue.add(user);
            return null;
        }

        User opponent = null;
        while (!queue.isEmpty()) {
            User candidate = queue.poll();
            if (candidate == null || candidate.getId().equals(user.getId())) {
                continue;
            }
            opponent = candidate;
            break;
        }

        if (opponent == null) {
            queue.add(user);
            return null;
        }

        boolean userStartsWhite = ThreadLocalRandom.current().nextBoolean();
        Match match = userStartsWhite
                ? new Match(user, opponent)
                : new Match(opponent, user);

        matchRepository.save(match);
        gameManager.createGame(match.getId());
        readyMatchByUserId.put(user.getId(), match.getId());
        readyMatchByUserId.put(opponent.getId(), match.getId());

        return match;
    }

    public synchronized void cancel(Long userId) {
        queue.removeIf(u -> u.getId().equals(userId));
        readyMatchByUserId.remove(userId);
    }

    public synchronized void clearAllPending() {
        queue.clear();
        readyMatchByUserId.clear();
    }

    private boolean isUserQueued(Long userId) {
        return queue.stream().anyMatch(queuedUser -> queuedUser.getId().equals(userId));
    }
}
