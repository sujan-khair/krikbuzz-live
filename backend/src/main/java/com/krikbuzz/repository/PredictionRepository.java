package com.krikbuzz.repository;

import com.krikbuzz.model.Prediction;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface PredictionRepository extends JpaRepository<Prediction, Long> {
    Optional<Prediction> findByMatchIdAndUserIdAndCycleNumberAndInningsAndOverNum(
            String matchId, Long userId, int cycleNumber, int innings, int overNum);

    List<Prediction> findByMatchIdAndCycleNumberAndInningsAndOverNumAndScoredFalse(
            String matchId, int cycleNumber, int innings, int overNum);

    List<Prediction> findByMatchIdOrderByCreatedAtDesc(String matchId);

    List<Prediction> findByMatchIdAndCycleNumberOrderByCreatedAtDesc(String matchId, int cycleNumber);

    List<Prediction> findByMatchIdAndUserIdOrderByCreatedAtDesc(String matchId, Long userId);
}
