package com.krikbuzz.service;

import com.krikbuzz.dto.MatchDtos.BallDto;
import com.krikbuzz.dto.MatchDtos.InningsScore;
import com.krikbuzz.dto.MatchDtos.ScorecardDto;
import com.krikbuzz.model.BallEvent;
import com.krikbuzz.model.InningsSummary;
import com.krikbuzz.model.Match;
import com.krikbuzz.repository.BallEventRepository;
import com.krikbuzz.repository.InningsSummaryRepository;
import com.krikbuzz.repository.MatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Always-live T20 ball simulator driving match id='demo' (one ball every ~2.6s),
 * looping seamlessly across innings & cycles with realistic batters, bowlers,
 * strike rotation, extras, wickets, automatic prediction scoring, and AI innings summaries.
 */
@Service
public class MatchSimulatorService {
    private static final Logger log = LoggerFactory.getLogger(MatchSimulatorService.class);

    private static final List<String> IND_BATTERS = List.of(
            "R. Sharma", "Y. Jaiswal", "V. Kohli", "S. Yadav", "H. Pandya",
            "R. Pant", "R. Jadeja", "A. Patel", "J. Bumrah", "M. Siraj", "A. Singh"
    );
    private static final List<String> AUS_BATTERS = List.of(
            "T. Head", "M. Marsh", "S. Smith", "G. Maxwell", "M. Stoinis",
            "T. David", "J. Inglis", "P. Cummins", "M. Starc", "A. Zampa", "J. Hazlewood"
    );
    private static final List<String> IND_BOWLERS = List.of("J. Bumrah", "A. Singh", "M. Siraj", "H. Pandya", "R. Jadeja");
    private static final List<String> AUS_BOWLERS = List.of("M. Starc", "P. Cummins", "J. Hazlewood", "G. Maxwell", "A. Zampa");
    private static final List<String> WICKET_TYPES = List.of("CAUGHT", "BOWLED", "LBW", "STUMPED", "RUN_OUT");

    private final MatchRepository matchRepository;
    private final BallEventRepository ballEventRepository;
    private final InningsSummaryRepository inningsSummaryRepository;
    private final ScorecardService scorecardService;
    private final PredictionService predictionService;
    private final AiService aiService;
    private final RealtimePublisher realtimePublisher;
    private final Random random = new Random();

    @Value("${krikbuzz.simulator.enabled:true}")
    private boolean enabled;

    @Value("${krikbuzz.simulator.match-id:demo}")
    private String demoMatchId;

    private final Object simLock = new Object();

    public MatchSimulatorService(MatchRepository matchRepository,
                                 BallEventRepository ballEventRepository,
                                 InningsSummaryRepository inningsSummaryRepository,
                                 ScorecardService scorecardService,
                                 PredictionService predictionService,
                                 AiService aiService,
                                 RealtimePublisher realtimePublisher) {
        this.matchRepository = matchRepository;
        this.ballEventRepository = ballEventRepository;
        this.inningsSummaryRepository = inningsSummaryRepository;
        this.scorecardService = scorecardService;
        this.predictionService = predictionService;
        this.aiService = aiService;
        this.realtimePublisher = realtimePublisher;
    }

    @Scheduled(fixedDelayString = "${krikbuzz.simulator.interval-ms:2600}", initialDelay = 1800)
    public void scheduledTick() {
        if (!enabled) return;
        try {
            matchRepository.findById(demoMatchId).ifPresent(match -> {
                if (!match.isSimulatorPaused()) {
                    simulateNextBall(demoMatchId, null);
                }
            });
        } catch (Exception e) {
            log.warn("Simulator tick failed: {}", e.getMessage());
        }
    }

    @Transactional
    public BallDto simulateNextBall(String matchId, String forcedOutcome) {
        synchronized (simLock) {
            Match match = matchRepository.findById(matchId).orElse(null);
            if (match == null) return null;

            // If previous cycle finished, start a fresh looping match cycle immediately
            if ("COMPLETED".equalsIgnoreCase(match.getStatus())) {
                match.setCycleNumber(match.getCycleNumber() + 1);
                match.setCurrentInnings(1);
                match.setStatus("LIVE");
                match.setResultText(null);
                matchRepository.save(match);
            }

            List<BallEvent> cycleBalls = ballEventRepository
                    .findByMatchIdAndCycleNumberOrderBySeqAsc(matchId, match.getCycleNumber());
            int innings = match.getCurrentInnings();
            List<BallEvent> innBalls = cycleBalls.stream().filter(b -> b.getInnings() == innings).toList();

            boolean isInn1 = innings == 1;
            String battingTeam = isInn1 ? match.getTeamA() : match.getTeamB();
            String bowlingTeam = isInn1 ? match.getTeamB() : match.getTeamA();
            List<String> battingLineup = isInn1 ? IND_BATTERS : AUS_BATTERS;
            List<String> bowlingLineup = isInn1 ? AUS_BOWLERS : IND_BOWLERS;

            // Derive current legal balls, striker, non-striker, and wicket count
            int legalBallsSoFar = (int) innBalls.stream().filter(BallEvent::isLegalBall).count();
            int wicketsSoFar = (int) innBalls.stream().filter(BallEvent::isWicket).count();

            String striker = battingLineup.get(0);
            String nonStriker = battingLineup.get(1);
            int nextBatterIdx = 2;

            int seenLegal = 0;
            for (BallEvent prev : innBalls) {
                striker = prev.getBatter();
                nonStriker = prev.getNonStriker();
                if (prev.isWicket()) {
                    if (nextBatterIdx < battingLineup.size()) {
                        striker = battingLineup.get(nextBatterIdx++);
                    }
                } else if (prev.getRunsBat() % 2 == 1) {
                    String tmp = striker;
                    striker = nonStriker;
                    nonStriker = tmp;
                }
                if (prev.isLegalBall()) {
                    seenLegal++;
                    if (seenLegal % 6 == 0) {
                        String tmp = striker;
                        striker = nonStriker;
                        nonStriker = tmp;
                    }
                }
            }

            int overIdx = legalBallsSoFar / 6;       // 0-indexed for label
            int overNum = overIdx + 1;               // 1-indexed for DB / API
            int ballNumInOver = (legalBallsSoFar % 6) + 1;
            String bowler = bowlingLineup.get(overIdx % bowlingLineup.size());

            // Pick realistic delivery outcome (or admin-forced outcome)
            Outcome outcome = pickOutcome(forcedOutcome);

            int newSeq = Math.max(match.getLastSeq(), ballEventRepository.findMaxSeqByMatchId(matchId)) + 1;
            String overLabel = overIdx + "." + (outcome.legalBall ? ballNumInOver : (legalBallsSoFar % 6));

            BallEvent ball = new BallEvent();
            ball.setMatchId(matchId);
            ball.setSeq(newSeq);
            ball.setCycleNumber(match.getCycleNumber());
            ball.setInnings(innings);
            ball.setOverNum(overNum);
            ball.setBallInOver(outcome.legalBall ? ballNumInOver : (legalBallsSoFar % 6));
            ball.setOverLabel(overLabel);
            ball.setBattingTeam(battingTeam);
            ball.setBowlingTeam(bowlingTeam);
            ball.setBatter(striker);
            ball.setNonStriker(nonStriker);
            ball.setBowler(bowler);
            ball.setRunsBat(outcome.runsBat);
            ball.setRunsExtra(outcome.runsExtra);
            ball.setTotalRuns(outcome.runsBat + outcome.runsExtra);
            ball.setLegalBall(outcome.legalBall);
            ball.setExtraType(outcome.extraType);
            ball.setWicket(outcome.wicket);
            if (outcome.wicket) {
                ball.setWicketType(WICKET_TYPES.get(random.nextInt(WICKET_TYPES.size())));
                ball.setDismissedPlayer(striker);
            }
            ball.setBadge(outcome.badge);
            ball.setTimestamp(Instant.now());
            ball.setCommentary(aiService.instantCommentary(ball));
            ball.setAiGenerated(false);

            BallEvent saved = ballEventRepository.save(ball);
            match.setLastSeq(newSeq);
            match.setUpdatedAt(Instant.now());

            // Recompute cycle balls after this delivery
            List<BallEvent> updatedCycleBalls = new ArrayList<>(cycleBalls);
            updatedCycleBalls.add(saved);

            int newLegalBalls = legalBallsSoFar + (outcome.legalBall ? 1 : 0);
            int newWickets = wicketsSoFar + (outcome.wicket ? 1 : 0);

            // Check if over just completed -> score pending predictions for this over!
            boolean overCompleted = outcome.legalBall && (newLegalBalls % 6 == 0);
            if (overCompleted) {
                predictionService.scoreOver(matchId, match.getCycleNumber(), innings, overNum);
            }

            // Check if innings or match just completed
            List<BallEvent> inn1Balls = updatedCycleBalls.stream().filter(b -> b.getInnings() == 1).toList();
            List<BallEvent> inn2Balls = updatedCycleBalls.stream().filter(b -> b.getInnings() == 2).toList();
            int inn1Runs = inn1Balls.stream().mapToInt(BallEvent::getTotalRuns).sum();
            int inn2Runs = inn2Balls.stream().mapToInt(BallEvent::getTotalRuns).sum();

            boolean allOut = newWickets >= 10;
            boolean oversDone = newLegalBalls >= match.getOversLimit() * 6;
            boolean chaseAchieved = innings == 2 && inn2Runs > inn1Runs;

            InningsSummary newSummary = null;
            if (innings == 1 && (allOut || oversDone)) {
                InningsScore inn1Score = scorecardService.buildInningsScore(1, match.getTeamA(), match.getTeamB(), inn1Balls);
                newSummary = aiService.generateInningsSummary(matchId, match.getCycleNumber(), inn1Score);
                match.setCurrentInnings(2);
            } else if (innings == 2 && (allOut || oversDone || chaseAchieved)) {
                InningsScore inn2Score = scorecardService.buildInningsScore(2, match.getTeamB(), match.getTeamA(), inn2Balls);
                newSummary = aiService.generateInningsSummary(matchId, match.getCycleNumber(), inn2Score);
                match.setStatus("COMPLETED");
                if (inn2Runs > inn1Runs) {
                    match.setResultText(match.getTeamB() + " won by " + (10 - newWickets) + " wickets");
                } else if (inn1Runs > inn2Runs) {
                    match.setResultText(match.getTeamA() + " won by " + (inn1Runs - inn2Runs) + " runs");
                } else {
                    match.setResultText("Match Tied!");
                }
            }

            matchRepository.save(match);

            // Build fresh scorecard & publish live ball immediately (< 50ms fan-out!)
            List<InningsSummary> summaries = inningsSummaryRepository
                    .findByMatchIdAndCycleNumberOrderByInningsAsc(matchId, match.getCycleNumber());
            ScorecardDto scorecard = scorecardService.buildScorecard(match, updatedCycleBalls, summaries);
            BallDto ballDto = MatchService.toBallDto(saved);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("type", "ball");
            payload.put("seq", ballDto.seq());
            payload.put("matchId", matchId);
            payload.put("replay", false);
            payload.put("ball", ballDto);
            payload.put("scorecard", scorecard);
            if (newSummary != null) {
                payload.put("inningsEnded", innings);
            }
            realtimePublisher.publishAfterCommit(matchId, payload, ballDto.seq());

            // Push G2 AI innings summary event if innings just finished
            if (newSummary != null) {
                Map<String, Object> summaryEvt = new LinkedHashMap<>();
                summaryEvt.put("type", "innings_summary");
                summaryEvt.put("matchId", matchId);
                summaryEvt.put("innings", innings);
                summaryEvt.put("summary", newSummary);
                realtimePublisher.publishAfterCommit(matchId, summaryEvt, -1);
            }

            // Enrich commentary asynchronously via LLM (never blocks live feed!)
            aiService.enrichBallCommentaryAsync(saved.getId());

            return ballDto;
        }
    }

    @Transactional
    public Match setPaused(String matchId, boolean paused) {
        Match match = matchRepository.findById(matchId).orElseThrow();
        match.setSimulatorPaused(paused);
        match.setUpdatedAt(Instant.now());
        return matchRepository.save(match);
    }

    @Transactional
    public Match resetCycle(String matchId) {
        Match match = matchRepository.findById(matchId).orElseThrow();
        match.setCycleNumber(match.getCycleNumber() + 1);
        match.setCurrentInnings(1);
        match.setStatus("LIVE");
        match.setResultText(null);
        match.setSimulatorPaused(false);
        match.setUpdatedAt(Instant.now());
        return matchRepository.save(match);
    }

    private Outcome pickOutcome(String forced) {
        if (forced != null && !forced.isBlank()) {
            return switch (forced.trim().toUpperCase()) {
                case "0" -> new Outcome(0, 0, true, null, false, "0");
                case "1" -> new Outcome(1, 0, true, null, false, "1");
                case "2" -> new Outcome(2, 0, true, null, false, "2");
                case "3" -> new Outcome(3, 0, true, null, false, "3");
                case "4" -> new Outcome(4, 0, true, null, false, "4");
                case "6" -> new Outcome(6, 0, true, null, false, "6");
                case "W" -> new Outcome(0, 0, true, null, true, "W");
                case "WD" -> new Outcome(0, 1, false, "WIDE", false, "WD");
                case "NB" -> new Outcome(0, 1, false, "NO_BALL", false, "NB");
                default -> randomOutcome();
            };
        }
        return randomOutcome();
    }

    private Outcome randomOutcome() {
        int r = random.nextInt(100);
        if (r < 24) return new Outcome(0, 0, true, null, false, "0");
        if (r < 54) return new Outcome(1, 0, true, null, false, "1");
        if (r < 68) return new Outcome(2, 0, true, null, false, "2");
        if (r < 71) return new Outcome(3, 0, true, null, false, "3");
        if (r < 84) return new Outcome(4, 0, true, null, false, "4");
        if (r < 90) return new Outcome(6, 0, true, null, false, "6");
        if (r < 95) return new Outcome(0, 0, true, null, true, "W");
        if (r < 98) return new Outcome(0, 1, false, "WIDE", false, "WD");
        return new Outcome(0, 1, false, "NO_BALL", false, "NB");
    }

    private record Outcome(int runsBat, int runsExtra, boolean legalBall, String extraType, boolean wicket, String badge) {}
}
