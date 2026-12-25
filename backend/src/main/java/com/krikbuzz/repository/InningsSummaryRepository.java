package com.krikbuzz.repository;

import com.krikbuzz.model.InningsSummary;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InningsSummaryRepository extends JpaRepository<InningsSummary, Long> {
    List<InningsSummary> findByMatchIdAndCycleNumberOrderByInningsAsc(String matchId, int cycleNumber);
    Optional<InningsSummary> findByMatchIdAndCycleNumberAndInnings(String matchId, int cycleNumber, int innings);
}
