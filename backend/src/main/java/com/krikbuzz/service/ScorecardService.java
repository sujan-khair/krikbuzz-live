package com.krikbuzz.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.dto.MatchDtos.*;
import com.krikbuzz.model.BallEvent;
import com.krikbuzz.model.InningsSummary;
import com.krikbuzz.model.Match;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Pure, deterministic cricket scoring engine computing exact runs, wickets,
 * legal-ball overs (X.Y), run rate, batter strike rates, bowler economies,
 * partnerships, and fall of wickets from persisted BallEvent records.
 */
@Service
public class ScorecardService {
    private final ObjectMapper objectMapper;

    public ScorecardService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public ScorecardDto buildScorecard(Match match, List<BallEvent> cycleBalls, List<InningsSummary> summaries) {
        List<BallEvent> inn1Balls = new ArrayList<>();
        List<BallEvent> inn2Balls = new ArrayList<>();
        for (BallEvent b : cycleBalls) {
            if (b.getInnings() == 1) inn1Balls.add(b);
            else if (b.getInnings() == 2) inn2Balls.add(b);
        }

        InningsScore inn1 = buildInningsScore(1, match.getTeamA(), match.getTeamB(), inn1Balls);
        InningsScore inn2 = buildInningsScore(2, match.getTeamB(), match.getTeamA(), inn2Balls);

        int currentInnings = match.getCurrentInnings();
        InningsScore active = currentInnings == 2 ? inn2 : inn1;
        List<BallEvent> activeBalls = currentInnings == 2 ? inn2Balls : inn1Balls;

        int currentOverNum = (active.legalBalls() / 6) + 1;
        int nextPredictableOver = currentOverNum + 1;
        // Before ball 1 of over 1 is bowled, over 1 itself is still open to predict
        if (activeBalls.isEmpty()) {
            currentOverNum = 1;
            nextPredictableOver = 1;
        } else if (active.legalBalls() % 6 == 0 && active.legalBalls() < match.getOversLimit() * 6 && active.wickets() < 10) {
            // Between overs: upcoming over hasn't started yet
            nextPredictableOver = (active.legalBalls() / 6) + 1;
        }

        Integer target = null;
        Integer runsNeeded = null;
        Integer ballsRemaining = null;
        Double requiredRunRate = null;
        if (currentInnings == 2 || !inn2Balls.isEmpty()) {
            target = inn1.runs() + 1;
            runsNeeded = Math.max(0, target - inn2.runs());
            ballsRemaining = Math.max(0, (match.getOversLimit() * 6) - inn2.legalBalls());
            if (ballsRemaining > 0 && runsNeeded > 0) {
                requiredRunRate = round2((runsNeeded * 6.0) / ballsRemaining);
            } else {
                requiredRunRate = 0.0;
            }
        }

        String striker = null;
        String nonStriker = null;
        String currentBowler = null;
        if (!activeBalls.isEmpty()) {
            BallEvent last = activeBalls.get(activeBalls.size() - 1);
            striker = last.getBatter();
            nonStriker = last.getNonStriker();
            currentBowler = last.getBowler();
        }

        int partnershipRuns = 0;
        int partnershipBalls = 0;
        for (int i = activeBalls.size() - 1; i >= 0; i--) {
            BallEvent b = activeBalls.get(i);
            if (b.isWicket()) break;
            partnershipRuns += b.getTotalRuns();
            if (b.isLegalBall()) partnershipBalls++;
        }

        List<InningsSummaryDto> summaryDtos = new ArrayList<>();
        if (summaries != null) {
            for (InningsSummary s : summaries) {
                summaryDtos.add(new InningsSummaryDto(
                        s.getInnings(),
                        s.getBattingTeam(),
                        s.getHeadline(),
                        parseHighlights(s.getHighlightsJson()),
                        s.getCreatedAt()
                ));
            }
        }

        return new ScorecardDto(
                match.getId(),
                match.getTitle(),
                match.getTeamA(),
                match.getTeamAShort(),
                match.getTeamB(),
                match.getTeamBShort(),
                match.getVenue(),
                match.getStatus(),
                match.getOversLimit(),
                currentInnings,
                currentOverNum,
                nextPredictableOver,
                match.getLastSeq(),
                match.getCycleNumber(),
                match.isSimulatorPaused(),
                target,
                runsNeeded,
                ballsRemaining,
                requiredRunRate,
                match.getResultText(),
                inn1,
                inn2,
                striker,
                nonStriker,
                currentBowler,
                partnershipRuns,
                partnershipBalls,
                summaryDtos
        );
    }

    public InningsScore buildInningsScore(int innings, String battingTeam, String bowlingTeam, List<BallEvent> balls) {
        int runs = 0;
        int wickets = 0;
        int legalBalls = 0;
        int extras = 0;

        Map<String, BatterAcc> batterMap = new LinkedHashMap<>();
        Map<String, BowlerAcc> bowlerMap = new LinkedHashMap<>();
        List<String> recent = new ArrayList<>();
        List<String> fow = new ArrayList<>();

        for (BallEvent b : balls) {
            runs += b.getTotalRuns();
            extras += b.getRunsExtra();
            if (b.isLegalBall()) {
                legalBalls++;
            }
            recent.add(b.getBadge());

            BatterAcc bat = batterMap.computeIfAbsent(b.getBatter(), BatterAcc::new);
            bat.runs += b.getRunsBat();
            // Wides do NOT count as a ball faced by the batter; no-balls DO count
            if (!"WIDE".equalsIgnoreCase(b.getExtraType())) {
                bat.balls++;
            }
            if (b.getRunsBat() == 4) bat.fours++;
            if (b.getRunsBat() == 6) bat.sixes++;

            BowlerAcc bowl = bowlerMap.computeIfAbsent(b.getBowler(), BowlerAcc::new);
            if (b.isLegalBall()) {
                bowl.legalBalls++;
            }
            // Byes and leg-byes are not charged to the bowler
            if (!"BYE".equalsIgnoreCase(b.getExtraType()) && !"LEG_BYE".equalsIgnoreCase(b.getExtraType())) {
                bowl.runsConceded += b.getTotalRuns();
            }

            if (b.isWicket()) {
                wickets++;
                String dismissed = b.getDismissedPlayer() != null ? b.getDismissedPlayer() : b.getBatter();
                BatterAcc outBat = batterMap.computeIfAbsent(dismissed, BatterAcc::new);
                outBat.out = true;
                outBat.dismissal = (b.getWicketType() != null ? b.getWicketType() : "OUT") + " b " + b.getBowler();
                if (!"RUN_OUT".equalsIgnoreCase(b.getWicketType())) {
                    bowl.wickets++;
                }
                fow.add(runs + "/" + wickets + " (" + dismissed + ", " + formatOvers(legalBalls) + " ov)");
            }
        }

        int recentStart = Math.max(0, recent.size() - 12);
        List<String> last12 = new ArrayList<>(recent.subList(recentStart, recent.size()));

        List<BatterStat> batters = batterMap.values().stream()
                .map(a -> new BatterStat(
                        a.name, a.runs, a.balls, a.fours, a.sixes,
                        a.balls == 0 ? 0.0 : round2((a.runs * 100.0) / a.balls),
                        a.out, a.dismissal
                ))
                .toList();

        List<BowlerStat> bowlers = bowlerMap.values().stream()
                .map(a -> new BowlerStat(
                        a.name, a.legalBalls, formatOvers(a.legalBalls),
                        a.runsConceded, a.wickets,
                        a.legalBalls == 0 ? 0.0 : round2((a.runsConceded * 6.0) / a.legalBalls)
                ))
                .toList();

        double runRate = legalBalls == 0 ? 0.0 : round2((runs * 6.0) / legalBalls);

        return new InningsScore(
                innings, battingTeam, bowlingTeam,
                runs, wickets, legalBalls, formatOvers(legalBalls),
                runRate, extras, batters, bowlers, last12, fow
        );
    }

    public static String formatOvers(int legalBalls) {
        return (legalBalls / 6) + "." + (legalBalls % 6);
    }

    public static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private List<String> parseHighlights(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return List.of(json);
        }
    }

    private static class BatterAcc {
        final String name;
        int runs = 0, balls = 0, fours = 0, sixes = 0;
        boolean out = false;
        String dismissal = "not out";
        BatterAcc(String name) { this.name = name; }
    }

    private static class BowlerAcc {
        final String name;
        int legalBalls = 0, runsConceded = 0, wickets = 0;
        BowlerAcc(String name) { this.name = name; }
    }
}
