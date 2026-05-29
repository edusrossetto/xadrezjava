package io.github.matheusthoffmann.xadrezweb.service;

import io.github.matheusthoffmann.xadrezweb.domain.chess_system.chess.ChessMatch;
import io.github.matheusthoffmann.xadrezweb.domain.chess_system.chess.ChessPiece;
import io.github.matheusthoffmann.xadrezweb.domain.chess_system.chess.ChessPosition;
import io.github.matheusthoffmann.xadrezweb.domain.chess_system.chess.Color;
import io.github.matheusthoffmann.xadrezweb.domain.match.Match;
import io.github.matheusthoffmann.xadrezweb.domain.match.MatchStatus;
import io.github.matheusthoffmann.xadrezweb.domain.user.User;
import io.github.matheusthoffmann.xadrezweb.dto.board.BoardResponse;
import io.github.matheusthoffmann.xadrezweb.dto.board.PossibleMovesResponse;
import io.github.matheusthoffmann.xadrezweb.dto.match.AdminEndMatchesResponse;
import io.github.matheusthoffmann.xadrezweb.dto.match.MatchResponse;
import io.github.matheusthoffmann.xadrezweb.dto.match.MoveRequest;
import io.github.matheusthoffmann.xadrezweb.exception.BusinessException;
import io.github.matheusthoffmann.xadrezweb.exception.ResourceNotFoundException;
import io.github.matheusthoffmann.xadrezweb.repository.MatchRepository;
import io.github.matheusthoffmann.xadrezweb.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional
public class MatchService {

    private static final String ADMIN_USERNAME = "demo";

    private final MatchRepository matchRepository;
    private final UserRepository userRepository;
    private final GameManager gameManager;
    private final MatchmakingService matchmakingService;

    public MatchService(MatchRepository matchRepository,
                        UserRepository userRepository,
                        GameManager gameManager,
                        MatchmakingService matchmakingService) {
        this.matchRepository = matchRepository;
        this.userRepository = userRepository;
        this.gameManager = gameManager;
        this.matchmakingService = matchmakingService;
    }

    public MatchResponse create(Long playerWhiteId, Long playerBlackId) {

        User white = userRepository.findById(playerWhiteId)
                .orElseThrow(() -> new ResourceNotFoundException("White player not found"));

        User black = userRepository.findById(playerBlackId)
                .orElseThrow(() -> new ResourceNotFoundException("Black player not found"));

        Match match = new Match(white, black);

        matchRepository.save(match);

        ChessMatch chessMatch = gameManager.createGame(match.getId());

        return toResponse(match);
    }

    public MatchResponse createSimulationMatch() {
        Match match = Match.createPlayground();
        matchRepository.save(match);
        gameManager.createGame(match.getId());
        return toResponse(match);
    }

    public MatchResponse findById(Long id, Long userId) {
        Match match = matchRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));

        requireMatchParticipant(match, userId);
        return toResponse(match);
    }

    public AdminEndMatchesResponse endAllActiveMatches(Long requesterUserId) {
        User requester = userRepository.findById(requesterUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (!ADMIN_USERNAME.equals(requester.getUsername())) {
            throw new BusinessException("Forbidden");
        }

        List<Match> activeMatches = matchRepository.findByStatus(MatchStatus.IN_PROGRESS);
        for (Match match : activeMatches) {
            match.closeWithoutWinner();
            matchRepository.save(match);
            gameManager.removeGame(match.getId());
        }

        matchmakingService.clearAllPending();
        return new AdminEndMatchesResponse(activeMatches.size());
    }

    public MatchResponse findActiveMatchForUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        List<Match> activeMatches = matchRepository.findByUserAndStatusOrderByIdDesc(
                user,
                MatchStatus.IN_PROGRESS
        );

        if (activeMatches.isEmpty()) {
            return null;
        }

        return toResponse(activeMatches.get(0));
    }

    private MatchResponse toResponse(Match match) {
        return new MatchResponse(
                match.getId(),
                match.getPlayerWhite() != null ? match.getPlayerWhite().getId() : null,
                match.getPlayerBlack() != null ? match.getPlayerBlack().getId() : null,
                match.getStatus().name(),
                match.getWinner() != null ? match.getWinner().getId() : null
        );
    }

    public void makeMove(Long matchId, MoveRequest request) {

        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));

        if (match.getStatus() == MatchStatus.FINISHED) {
            throw new BusinessException("Match already finished");
        }

        ChessMatch game = getOrCreateGame(matchId, match.getStatus());

        requireMatchParticipant(match, request.userId());
        if (!isSimulationMatch(match)) {
            validatePlayerTurn(match, game, request.userId());
        }

        ChessPosition source = ChessPosition.fromString(request.source());
        ChessPosition target = ChessPosition.fromString(request.target());

        game.performChessMove(source, target, request.promotionType());

        if (game.isCheckMate()) {
            if (isSimulationMatch(match)) {
                match.closeWithoutWinner();
                matchRepository.save(match);
                gameManager.removeGame(matchId);
            } else {
                User winner = game.getCurrentPlayer() == Color.WHITE
                        ? match.getPlayerBlack()
                        : match.getPlayerWhite();

                User loser = winner.getId().equals(match.getPlayerWhite().getId())
                        ? match.getPlayerBlack()
                        : match.getPlayerWhite();

                finalizeMatchWithWinner(match, winner, loser);
            }
        }
    }

    public MatchResponse surrender(Long matchId, Long userId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));

        if (match.getStatus() == MatchStatus.FINISHED) {
            throw new BusinessException("Match already finished");
        }

        if (isSimulationMatch(match)) {
            throw new BusinessException("Cannot surrender simulation match");
        }

        requireMatchParticipant(match, userId);

        Long whiteId = match.getPlayerWhite().getId();
        Long blackId = match.getPlayerBlack().getId();
        Long winnerId = whiteId.equals(userId) ? blackId : whiteId;
        Long loserId = whiteId.equals(userId) ? whiteId : blackId;

        User winner = userRepository.findById(winnerId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        User loser = userRepository.findById(loserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        finalizeMatchWithWinner(match, winner, loser);
        gameManager.removeGame(matchId);

        return new MatchResponse(
                match.getId(),
                whiteId,
                blackId,
                MatchStatus.FINISHED.name(),
                winnerId
        );
    }

    private void finalizeMatchWithWinner(Match match, User winner, User loser) {
        int winnerNewElo = calculateElo(safeElo(winner.getElo()), safeElo(loser.getElo()), 1.0);
        int loserNewElo = calculateElo(safeElo(loser.getElo()), safeElo(winner.getElo()), 0.0);

        winner.setElo(winnerNewElo);
        loser.setElo(loserNewElo);

        userRepository.save(winner);
        userRepository.save(loser);

        match.finish(winner);
        matchRepository.save(match);
    }

    public void resetMatch(Long matchId, Long userId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));

        requireMatchParticipant(match, userId);

        if (match.getStatus() == MatchStatus.FINISHED) {
            match.reopen();
            matchRepository.save(match);
        }

        gameManager.resetGame(matchId);
    }

    public BoardResponse getBoard(Long matchId, Long userId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));

        requireMatchParticipant(match, userId);
        ChessMatch game = getOrCreateGame(matchId, match.getStatus());

        ChessPiece[][] pieces = game.getPieces();

        String[][] board = new String[8][8];

        for (int i = 0; i < 8; i++) {
            for (int j = 0; j < 8; j++) {

                if (pieces[i][j] == null) {
                    board[i][j] = null;
                } else {
                    board[i][j] = serializePiece(pieces[i][j]);
                }
            }
        }

        return new BoardResponse(
                board,
                game.getCurrentPlayer().toString(),
                game.isCheck(),
                game.isCheckMate()
        );
    }

    public PossibleMovesResponse getPossibleMoves(Long matchId, String source, Long userId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        ChessMatch game = getOrCreateGame(matchId, match.getStatus());
        requireMatchParticipant(match, userId);

        ChessPosition sourcePosition = ChessPosition.fromString(source);
        boolean[][] moves = game.possibleMoves(sourcePosition);

        java.util.List<String> targets = new java.util.ArrayList<>();
        for (int row = 0; row < moves.length; row++) {
            for (int col = 0; col < moves[row].length; col++) {
                if (moves[row][col]) {
                    char file = (char) ('a' + col);
                    int rank = 8 - row;
                    targets.add("" + file + rank);
                }
            }
        }

        return new PossibleMovesResponse(source, targets);
    }

    private int safeElo(Integer elo) {
        return elo != null ? elo : 1000;
    }

    private int calculateElo(int rating, int opponentRating, double score) {

        int K = 32;

        double expected = 1.0 / (1 + Math.pow(10, (opponentRating - rating) / 400.0));

        return (int) (rating + K * (score - expected));
    }

    private ChessMatch getOrCreateGame(Long matchId, MatchStatus matchStatus) {
        ChessMatch game = gameManager.getGame(matchId);
        if (game != null) {
            return game;
        }

        if (matchStatus == MatchStatus.FINISHED) {
            throw new BusinessException("Finished match state is unavailable");
        }

        return gameManager.createGame(matchId);
    }

    private boolean isSimulationMatch(Match match) {
        return match.isSimulation();
    }

    private void validatePlayerTurn(Match match, ChessMatch game, Long userId) {
        boolean isWhitePlayer = match.getPlayerWhite().getId().equals(userId);
        Color expectedColor = isWhitePlayer ? Color.WHITE : Color.BLACK;
        if (game.getCurrentPlayer() != expectedColor) {
            throw new BusinessException("Not your turn");
        }
    }

    private void requireMatchParticipant(Match match, Long userId) {
        if (isSimulationMatch(match)) {
            return;
        }

        if (userId == null) {
            throw new BusinessException("You are not part of this match");
        }

        boolean isWhitePlayer = match.getPlayerWhite().getId().equals(userId);
        boolean isBlackPlayer = match.getPlayerBlack().getId().equals(userId);
        if (!isWhitePlayer && !isBlackPlayer) {
            throw new BusinessException("You are not part of this match");
        }
    }

    private String serializePiece(ChessPiece piece) {
        String symbol = piece.toString();
        if (piece.getColor() == Color.BLACK) {
            return symbol.toLowerCase();
        }
        return symbol.toUpperCase();
    }
}