package com.returna.oraclepossim.repository.behaviour;

import com.returna.oraclepossim.model.behaviour.BehaviourEvaluation;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BehaviourEvaluationRepository extends JpaRepository<BehaviourEvaluation, Long> {

    @EntityGraph(attributePaths = "contributions")
    List<BehaviourEvaluation> findByReturnTransactionIdOrderByIdAsc(Long returnTransactionId);
}
