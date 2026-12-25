package com.krikbuzz.dto;

import java.time.Instant;
import java.util.List;

public class MatchDtos {
    public record BatterStat(
            String name,
            int runs,
            int balls,
            int fours,
            int sixes,
            double strikeRate,
            boolean out,
            String dismissal
    ) {}

    public record BowlerStat(
            String name,
            int legalBalls,
            String overs,
            int runsConceded,
            int wickets,
            double economy
    ) {}

    public record InningsScore(
            int innings,
            String battingTeam,
            String bowlingTeam,
            int runs,
            int wickets,
            int legalBalls,
            String overs,
            double runRate,
            int extras,
            List<BatterStat> batters,
            List<BowlerStat> bowlers,
            List<String> recentBalls,
            List<String> fallOfWickets
    ) {}

    public record ScorecardDto(
            String matchId,
            String title,
            String teamA,
            String teamAShort,
            String teamB,
            String teamBShort,
            String venue,
            String status,
            int oversLimit,
            int currentInnings,
            int currentOverNum,
            int nextPredictableOver,
            int lastSeq,
            int cycleNumber,
            boolean simulatorPaused,
            Integer target,
            Integer runsNeeded,
            Integer ballsRemaining,
            Double requiredRunRate,
            String resultText,
            InningsScore innings1,
            InningsScore innings2,
            String striker,
            String nonStriker,
            String currentBowler,
            int partnershipRuns,
            int partnershipBalls,
            List<InningsSummaryDto> summaries
    ) {}

    public record BallDto(
            int seq,
            String matchId,
            int cycleNumber,
            int innings,
            int overNum,
            int ballInOver,
            String overLabel,
            String battingTeam,
            String bowlingTeam,
            String batter,
            String nonStriker,
            String bowler,
            int runsBat,
            int runsExtra,
            int totalRuns,
            boolean legalBall,
            String extraType,
            boolean wicket,
            String wicketType,
            String dismissedPlayer,
            String badge,
            String commentary,
            boolean aiGenerated,
            Instant timestamp
    ) {}

    public record BallsResponse(List<BallDto> balls) {}

    public record InningsSummaryDto(
            int innings,
            String battingTeam,
            String headline,
            List<String> highlights,
            Instant createdAt
    ) {}
}
