package com.krikbuzz.controller;

import com.krikbuzz.dto.PredictionDtos.CreatePredictionRequest;
import com.krikbuzz.dto.PredictionDtos.LeaderboardResponse;
import com.krikbuzz.dto.PredictionDtos.PredictionDto;
import com.krikbuzz.security.JwtService;
import com.krikbuzz.service.PredictionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/matches/{id}")
public class PredictionController {
    private final PredictionService predictionService;

    public PredictionController(PredictionService predictionService) {
        this.predictionService = predictionService;
    }

    @PostMapping("/predictions")
    @ResponseStatus(HttpStatus.CREATED)
    public PredictionDto placePrediction(
            @PathVariable String id,
            @AuthenticationPrincipal JwtService.AuthPrincipal user,
            @Valid @RequestBody CreatePredictionRequest request) {
        return predictionService.placePrediction(id, user, request);
    }

    @GetMapping("/predictions/me")
    public List<PredictionDto> myPredictions(
            @PathVariable String id,
            @AuthenticationPrincipal JwtService.AuthPrincipal user) {
        return predictionService.getUserPredictions(id, user.id());
    }

    @GetMapping("/leaderboard")
    public LeaderboardResponse leaderboard(
            @PathVariable String id,
            @RequestParam(defaultValue = "cycle") String scope) {
        return predictionService.getLeaderboard(id, scope);
    }
}
