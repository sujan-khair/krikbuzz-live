package com.krikbuzz.service;

import com.krikbuzz.dto.MatchDtos.BallDto;
import com.krikbuzz.dto.MatchDtos.ScorecardDto;
import com.krikbuzz.model.BallEvent;
import com.krikbuzz.model.InningsSummary;
import com.krikbuzz.model.Match;
import com.krikbuzz.repository.BallEventRepository;
import com.krikbuzz.repository.InningsSummaryRepository;
import com.krikbuzz.repository.MatchRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class MatchService {
    private final MatchRepository matchRepository;
    private final BallEventRepository ballEventRepository;
    private final InningsSummaryRepository inningsSummaryRepository;
    private final ScorecardService scorecardService;

    public MatchService(MatchRepository matchRepository,
                        BallEventRepository ballEventRepository,
                        InningsSummaryRepository inningsSummaryRepository,
                        ScorecardService scorecardService) {
        this.matchRepository = matchRepository;
        this.ballEventRepository = ballEventRepository;
        this.inningsSummaryRepository = inningsSummaryRepository;
        this.scorecardService = scorecardService;
    }

    public List<ScorecardDto> listMatches() {
        return matchRepository.findAll().stream().map(this::toScorecard).toList();
    }

    public ScorecardDto getScorecard(String matchId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found: " + matchId));
        return toScorecard(match);
    }

    public List<BallDto> getBallsSince(String matchId, int sinceSeq) {
        if (!matchRepository.existsById(matchId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found: " + matchId);
        }
        return ballEventRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, sinceSeq)
                .stream().map(MatchService::toBallDto).toList();
    }

    public List<BallEvent> getCurrentCycleBalls(Match match) {
        return ballEventRepository.findByMatchIdAndCycleNumberOrderBySeqAsc(match.getId(), match.getCycleNumber());
    }

    private ScorecardDto toScorecard(Match match) {
        List<BallEvent> cycleBalls = getCurrentCycleBalls(match);
        List<InningsSummary> summaries = inningsSummaryRepository
                .findByMatchIdAndCycleNumberOrderByInningsAsc(match.getId(), match.getCycleNumber());
        return scorecardService.buildScorecard(match, cycleBalls, summaries);
    }

    public static BallDto toBallDto(BallEvent b) {
        return new BallDto(
                b.getSeq(), b.getMatchId(), b.getCycleNumber(), b.getInnings(),
                b.getOverNum(), b.getBallInOver(), b.getOverLabel(),
                b.getBattingTeam(), b.getBowlingTeam(),
                b.getBatter(), b.getNonStriker(), b.getBowler(),
                b.getRunsBat(), b.getRunsExtra(), b.getTotalRuns(),
                b.isLegalBall(), b.getExtraType(),
                b.isWicket(), b.getWicketType(), b.getDismissedPlayer(),
                b.getBadge(), b.getCommentary(), b.isAiGenerated(), b.getTimestamp()
        );
    }
}
