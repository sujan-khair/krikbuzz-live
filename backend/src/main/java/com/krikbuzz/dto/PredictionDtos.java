package com.krikbuzz.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;

public class PredictionDtos {
    public record CreatePredictionRequest(
            @NotNull @Min(1) Integer innings,
            @NotNull @Min(1) Integer over,
            @NotBlank @Pattern(regexp = "^(0-5|6-10|11\\+)$", message = "bucket must be 0-5, 6-10, or 11+") String bucket
    ) {}

    public record PredictionDto(
            Long id,
            String matchId,
            Long userId,
            String userName,
            int innings,
            int over,
            String bucket,
            boolean scored,
            Integer actualRuns,
            String actualBucket,
            int pointsAwarded,
            Instant createdAt
    ) {}

    public record LeaderboardEntry(
            int rank,
            Long userId,
            String userName,
            int totalPoints,
            int totalPredictions,
            int exactHits,
            int adjacentHits,
            double accuracyPct
    ) {}

    public record LeaderboardResponse(
            String matchId,
            List<LeaderboardEntry> leaderboard
    ) {}
}
