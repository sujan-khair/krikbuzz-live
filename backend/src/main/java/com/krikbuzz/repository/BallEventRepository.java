package com.krikbuzz.repository;

import com.krikbuzz.model.BallEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface BallEventRepository extends JpaRepository<BallEvent, Long> {
    List<BallEvent> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, int sinceSeq);

    List<BallEvent> findByMatchIdOrderBySeqAsc(String matchId);

    List<BallEvent> findByMatchIdAndCycleNumberOrderBySeqAsc(String matchId, int cycleNumber);

    List<BallEvent> findByMatchIdAndCycleNumberAndInningsOrderBySeqAsc(String matchId, int cycleNumber, int innings);

    List<BallEvent> findByMatchIdAndCycleNumberAndInningsAndOverNumOrderBySeqAsc(
            String matchId, int cycleNumber, int innings, int overNum);

    boolean existsByMatchIdAndCycleNumberAndInningsAndOverNum(
            String matchId, int cycleNumber, int innings, int overNum);

    @Query("SELECT COALESCE(MAX(b.seq), 0) FROM BallEvent b WHERE b.matchId = :matchId")
    int findMaxSeqByMatchId(@Param("matchId") String matchId);

    Optional<BallEvent> findTopByMatchIdOrderBySeqDesc(String matchId);
}
