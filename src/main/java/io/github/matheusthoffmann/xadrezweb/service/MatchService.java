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
import io.github.matheusthoffmann.xadrezweb.dto.match.MatchResponse;
import io.github.matheusthoffmann.xadrezweb.dto.match.MoveRequest;
import io.github.matheusthoffmann.xadrezweb.exception.BusinessException;
import io.github.matheusthoffmann.xadrezweb.exception.ResourceNotFoundException;
import io.github.matheusthoffmann.xadrezweb.repository.MatchRepository;
import io.github.matheusthoffmann.xadrezweb.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class MatchService {

    private final MatchRepository matchRepository;
    private final UserRepository userRepository;
    private final GameManager gameManager;

    public MatchService(MatchRepository matchRepository,
                        UserRepository userRepository, GameManager gameManager) {
        this.matchRepository = matchRepository;
        this.userRepository = userRepository;
        this.gameManager = gameManager;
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
        long now = System.currentTimeMillis();

        User white = new User("sim-white-" + now, "sim");
        User black = new User("sim-black-" + now, "sim");

        userRepository.save(white);
        userRepository.save(black);

        Match match = new Match(white, black);
        matchRepository.save(match);
        gameManager.createGame(match.getId());

        return toResponse(match);
    }

    public MatchResponse findById(Long id) {
        Match match = matchRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));

        return toResponse(match);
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
                match.getPlayerWhite().getId(),
                match.getPlayerBlack().getId(),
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

        if (!isSimulationMatch(match)) {
            validatePlayerTurn(match, game, request.userId());
        }

        ChessPosition source = ChessPosition.fromString(request.source());
        ChessPosition target = ChessPosition.fromString(request.target());

        game.performChessMove(source, target, request.promotionType());

        if (game.isCheckMate()) {

            User winner = game.getCurrentPlayer() == Color.WHITE
                    ? match.getPlayerBlack()
                    : match.getPlayerWhite();

            User loser = (winner == match.getPlayerWhite())
                    ? match.getPlayerBlack()
                    : match.getPlayerWhite();

            int winnerNewElo = calculateElo(
                    winner.getElo(),
                    loser.getElo(),
                    1.0
            );

            int loserNewElo = calculateElo(
                    loser.getElo(),
                    winner.getElo(),
                    0.0
            );

            winner.setElo(winnerNewElo);
            loser.setElo(loserNewElo);

            userRepository.save(winner);
            userRepository.save(loser);

            match.finish(winner);
            matchRepository.save(match);
        }
    }

    public void resetMatch(Long matchId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));

        if (match.getStatus() == MatchStatus.FINISHED) {
            match.reopen();
            matchRepository.save(match);
        }

        gameManager.resetGame(matchId);
    }

    public BoardResponse getBoard(Long matchId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));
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
        if (!isSimulationMatch(match)) {
            validateMatchParticipant(match, userId);
        }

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
        String whiteUsername = match.getPlayerWhite().getUsername();
        String blackUsername = match.getPlayerBlack().getUsername();
        return whiteUsername != null
                && whiteUsername.startsWith("sim-white-")
                && blackUsername != null
                && blackUsername.startsWith("sim-black-");
    }

    private void validatePlayerTurn(Match match, ChessMatch game, Long userId) {
        if (userId == null) {
            return;
        }

        boolean isWhitePlayer = validateMatchParticipant(match, userId);
        boolean isBlackPlayer = match.getPlayerBlack().getId().equals(userId);

        Color expectedColor = isWhitePlayer ? Color.WHITE : Color.BLACK;
        if (game.getCurrentPlayer() != expectedColor) {
            throw new BusinessException("Not your turn");
        }
    }

    private boolean validateMatchParticipant(Match match, Long userId) {
        if (userId == null) {
            return false;
        }

        boolean isWhitePlayer = match.getPlayerWhite().getId().equals(userId);
        boolean isBlackPlayer = match.getPlayerBlack().getId().equals(userId);
        if (!isWhitePlayer && !isBlackPlayer) {
            throw new BusinessException("You are not part of this match");
        }
        return isWhitePlayer;
    }

    private String serializePiece(ChessPiece piece) {
        String symbol = piece.toString();
        if (piece.getColor() == Color.BLACK) {
            return symbol.toLowerCase();
        }
        return symbol.toUpperCase();
    }
}