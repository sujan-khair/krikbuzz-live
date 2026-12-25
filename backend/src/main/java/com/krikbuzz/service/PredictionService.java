package com.krikbuzz.service;

import com.krikbuzz.dto.PredictionDtos.*;
import com.krikbuzz.model.BallEvent;
import com.krikbuzz.model.Match;
import com.krikbuzz.model.Prediction;
import com.krikbuzz.repository.BallEventRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.repository.PredictionRepository;
import com.krikbuzz.security.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Service
public class PredictionService {
    private static final List<String> BUCKET_ORDER = List.of("0-5", "6-10", "11+");

    private final PredictionRepository predictionRepository;
    private final MatchRepository matchRepository;
    private final BallEventRepository ballEventRepository;
    private final RealtimePublisher realtimePublisher;

    public PredictionService(PredictionRepository predictionRepository,
                             MatchRepository matchRepository,
                             BallEventRepository ballEventRepository,
                             RealtimePublisher realtimePublisher) {
        this.predictionRepository = predictionRepository;
        this.matchRepository = matchRepository;
        this.ballEventRepository = ballEventRepository;
        this.realtimePublisher = realtimePublisher;
    }

    @Transactional
    public PredictionDto placePrediction(String matchId, JwtService.AuthPrincipal user, CreatePredictionRequest req) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found"));

        if (req.innings() < match.getCurrentInnings()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That innings has already completed");
        }
        if (req.over() > match.getOversLimit()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Over exceeds match limit (" + match.getOversLimit() + ")");
        }

        // Strict lock: reject if ANY ball of the target over has already been bowled
        boolean overStarted = ballEventRepository.existsByMatchIdAndCycleNumberAndInningsAndOverNum(
                matchId, match.getCycleNumber(), req.innings(), req.over());
        if (overStarted) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Predictions are locked because innings " + req.innings() + " over " + req.over() + " has already started");
        }

        // Strict uniqueness: one prediction per fan per over
        Optional<Prediction> existing = predictionRepository.findByMatchIdAndUserIdAndCycleNumberAndInningsAndOverNum(
                matchId, user.id(), match.getCycleNumber(), req.innings(), req.over());
        if (existing.isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "You already predicted innings " + req.innings() + " over " + req.over());
        }

        Prediction pred = new Prediction();
        pred.setMatchId(matchId);
        pred.setUserId(user.id());
        pred.setUserName(user.name());
        pred.setCycleNumber(match.getCycleNumber());
        pred.setInnings(req.innings());
        pred.setOverNum(req.over());
        pred.setBucket(req.bucket());
        Prediction saved = predictionRepository.save(pred);
        return toDto(saved);
    }

    /**
     * Automatically scores all pending predictions for a completed over:
     * 10 pts for exact bucket match, 3 pts for adjacent bucket, 0 pts otherwise.
     */
    @Transactional
    public List<PredictionDto> scoreOver(String matchId, int cycleNumber, int innings, int overNum) {
        List<Prediction> pending = predictionRepository
                .findByMatchIdAndCycleNumberAndInningsAndOverNumAndScoredFalse(matchId, cycleNumber, innings, overNum);
        if (pending.isEmpty()) {
            return List.of();
        }

        List<BallEvent> overBalls = ballEventRepository
                .findByMatchIdAndCycleNumberAndInningsAndOverNumOrderBySeqAsc(matchId, cycleNumber, innings, overNum);
        int actualRuns = overBalls.stream().mapToInt(BallEvent::getTotalRuns).sum();
        String actualBucket = bucketForRuns(actualRuns);

        List<PredictionDto> scoredDtos = new ArrayList<>();
        for (Prediction p : pending) {
            int pts = computePoints(p.getBucket(), actualBucket);
            p.setScored(true);
            p.setActualRuns(actualRuns);
            p.setActualBucket(actualBucket);
            p.setPointsAwarded(pts);
            scoredDtos.add(toDto(predictionRepository.save(p)));
        }

        // Broadcast scored results & refreshed leaderboard live
        LeaderboardResponse lb = getLeaderboard(matchId);
        Map<String, Object> evt = new LinkedHashMap<>();
        evt.put("type", "leaderboard");
        evt.put("matchId", matchId);
        evt.put("innings", innings);
        evt.put("over", overNum);
        evt.put("actualRuns", actualRuns);
        evt.put("actualBucket", actualBucket);
        evt.put("scoredCount", scoredDtos.size());
        evt.put("leaderboard", lb.leaderboard());
        realtimePublisher.publishAfterCommit(matchId, evt, -1);

        return scoredDtos;
    }

    public LeaderboardResponse getLeaderboard(String matchId) {
        return getLeaderboard(matchId, "cycle");
    }

    public LeaderboardResponse getLeaderboard(String matchId, String scope) {
        List<Prediction> all;
        if ("all".equalsIgnoreCase(scope)) {
            all = predictionRepository.findByMatchIdOrderByCreatedAtDesc(matchId);
        } else {
            int cycle = matchRepository.findById(matchId).map(Match::getCycleNumber).orElse(1);
            all = predictionRepository.findByMatchIdAndCycleNumberOrderByCreatedAtDesc(matchId, cycle);
        }
        Map<Long, LeaderAcc> accMap = new HashMap<>();

        for (Prediction p : all) {
            LeaderAcc acc = accMap.computeIfAbsent(p.getUserId(), id -> new LeaderAcc(id, p.getUserName()));
            acc.totalPredictions++;
            acc.totalPoints += p.getPointsAwarded();
            if (p.isScored()) {
                if (p.getPointsAwarded() == 10) acc.exactHits++;
                else if (p.getPointsAwarded() == 3) acc.adjacentHits++;
            }
        }

        List<LeaderAcc> sorted = new ArrayList<>(accMap.values());
        sorted.sort(Comparator
                .comparingInt((LeaderAcc a) -> a.totalPoints).reversed()
                .thenComparingInt(a -> -a.exactHits)
                .thenComparing(a -> a.userName.toLowerCase()));

        List<LeaderboardEntry> entries = new ArrayList<>();
        int rank = 1;
        for (LeaderAcc a : sorted) {
            double accuracy = a.totalPredictions == 0 ? 0.0 :
                    ScorecardService.round2((a.exactHits * 100.0) / a.totalPredictions);
            entries.add(new LeaderboardEntry(
                    rank++, a.userId, a.userName, a.totalPoints,
                    a.totalPredictions, a.exactHits, a.adjacentHits, accuracy
            ));
        }
        return new LeaderboardResponse(matchId, entries);
    }

    public List<PredictionDto> getUserPredictions(String matchId, Long userId) {
        return predictionRepository.findByMatchIdAndUserIdOrderByCreatedAtDesc(matchId, userId)
                .stream().map(this::toDto).toList();
    }

    public static String bucketForRuns(int runs) {
        if (runs <= 5) return "0-5";
        if (runs <= 10) return "6-10";
        return "11+";
    }

    public static int computePoints(String predictedBucket, String actualBucket) {
        int i1 = BUCKET_ORDER.indexOf(predictedBucket);
        int i2 = BUCKET_ORDER.indexOf(actualBucket);
        if (i1 < 0 || i2 < 0) return 0;
        int diff = Math.abs(i1 - i2);
        if (diff == 0) return 10;
        if (diff == 1) return 3;
        return 0;
    }

    private PredictionDto toDto(Prediction p) {
        return new PredictionDto(
                p.getId(), p.getMatchId(), p.getUserId(), p.getUserName(),
                p.getInnings(), p.getOverNum(), p.getBucket(),
                p.isScored(), p.getActualRuns(), p.getActualBucket(),
                p.getPointsAwarded(), p.getCreatedAt()
        );
    }

    private static class LeaderAcc {
        final Long userId;
        final String userName;
        int totalPoints = 0, totalPredictions = 0, exactHits = 0, adjacentHits = 0;
        LeaderAcc(Long userId, String userName) {
            this.userId = userId;
            this.userName = userName;
        }
    }
}
