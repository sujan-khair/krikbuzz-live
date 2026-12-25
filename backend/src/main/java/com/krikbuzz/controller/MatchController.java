package com.krikbuzz.controller;

import com.krikbuzz.dto.MatchDtos.BallsResponse;
import com.krikbuzz.dto.MatchDtos.ScorecardDto;
import com.krikbuzz.service.MatchService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/matches")
public class MatchController {
    private final MatchService matchService;

    public MatchController(MatchService matchService) {
        this.matchService = matchService;
    }

    @GetMapping
    public List<ScorecardDto> listMatches() {
        return matchService.listMatches();
    }

    @GetMapping("/{id}")
    public ScorecardDto getMatch(@PathVariable String id) {
        return matchService.getScorecard(id);
    }

    @GetMapping("/{id}/balls")
    public BallsResponse getBalls(
            @PathVariable String id,
            @RequestParam(defaultValue = "0") int since) {
        return new BallsResponse(matchService.getBallsSince(id, Math.max(0, since)));
    }
}
