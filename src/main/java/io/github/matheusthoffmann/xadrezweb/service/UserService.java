package io.github.matheusthoffmann.xadrezweb.service;

import io.github.matheusthoffmann.xadrezweb.domain.match.Match;
import io.github.matheusthoffmann.xadrezweb.domain.user.User;
import io.github.matheusthoffmann.xadrezweb.dto.match.MatchResponse;
import io.github.matheusthoffmann.xadrezweb.dto.user.UserRequest;
import io.github.matheusthoffmann.xadrezweb.dto.user.UserResponse;
import io.github.matheusthoffmann.xadrezweb.exception.BusinessException;
import io.github.matheusthoffmann.xadrezweb.exception.ResourceNotFoundException;
import io.github.matheusthoffmann.xadrezweb.repository.MatchRepository;
import io.github.matheusthoffmann.xadrezweb.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class UserService {

    private final UserRepository repository;
    private final MatchRepository matchRepository;
    private final UserPresenceService presenceService;

    public UserService(UserRepository repository,
                       MatchRepository matchRepository,
                       UserPresenceService presenceService) {
        this.repository = repository;
        this.matchRepository = matchRepository;
        this.presenceService = presenceService;
    }

    public UserResponse create(UserRequest request) {
        repository.findByUsername(request.username())
                .ifPresent(u -> {
                    throw new BusinessException("Username already exists");
                });

        User user = new User(request.username(), request.password());

        repository.save(user);
        presenceService.markActive(user.getId());
        return toResponse(user);
    }

    public UserResponse findById(Long id) {
        User user = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        return toResponse(user);
    }

    public List<UserResponse> findAll() {
        return repository.findAll()
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public List<UserResponse> findActive(Long requesterUserId) {
        User requester = repository.findById(requesterUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (!"demo".equals(requester.getUsername())) {
            throw new BusinessException("Forbidden");
        }

        return repository.findAll()
                .stream()
                .filter(user -> presenceService.isActive(user.getId()))
                .map(this::toResponse)
                .toList();
    }

    public UserResponse update(Long id, UserRequest request) {
        User user = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        repository.findByUsername(request.username())
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new BusinessException("Username already exists");
                });

        user.setUsername(request.username());
        user.setPassword(request.password());

        repository.save(user);
        return toResponse(user);
    }

    public void delete(Long id) {
        presenceService.markInactive(id);
        repository.deleteById(id);
    }

    private UserResponse toResponse(User user) {
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getElo(),
                presenceService.isActive(user.getId())
        );
    }

    public List<MatchResponse> getUserMatches(Long userId) {

        User user = repository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        List<Match> matches =
                matchRepository.findByPlayerWhiteOrPlayerBlack(user, user);

        return matches.stream()
                .map(MatchResponse::toMatchResponse)
                .toList();
    }
}
