package com.returna.oraclepossim.service.behaviour;

import com.returna.oraclepossim.model.behaviour.BehaviourEvaluation;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.service.exposure.ExposureClock;
import com.returna.oraclepossim.service.exposure.FinancialLockOrder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

/**
 * Calculates and stores a behavioural recommendation without changing the return.
 * The read runs in its own transaction after the refund commits, and it takes the
 * financial lock order so two evaluations of the same customer or employee cannot
 * miss a return that has already committed. A failure is logged and discarded.
 *
 * <p>Authoritative enforcement does not call this method. Calling it while the settlement
 * transaction still holds the customer, employee, sale, or return lock would try to take
 * those locks again. When a transaction is open, the write waits until after that transaction
 * commits and the locks are free.
 */
@Service
public class BehaviourShadowService {

    private static final Logger log = LoggerFactory.getLogger(BehaviourShadowService.class);

    private final BehaviourFactsAssembler assembler;
    private final BehaviourMath math;
    private final BehaviourEvaluationRepository evaluations;
    private final ExposureClock clock;
    private final FinancialLockOrder locks;
    private final TransactionTemplate independent;

    public BehaviourShadowService(BehaviourFactsAssembler assembler, BehaviourMath math,
                                  BehaviourEvaluationRepository evaluations, ExposureClock clock,
                                  FinancialLockOrder locks, PlatformTransactionManager transactionManager) {
        this.assembler = assembler;
        this.math = math;
        this.evaluations = evaluations;
        this.clock = clock;
        this.locks = locks;
        this.independent = new TransactionTemplate(transactionManager);
        this.independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void record(Long returnId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evaluateIndependently(returnId);
                }
            });
            return;
        }
        evaluateIndependently(returnId);
    }

    private void evaluateIndependently(Long returnId) {
        try {
            independent.executeWithoutResult(status -> write(returnId));
        } catch (RuntimeException ex) {
            log.warn("Behavioural shadow evaluation was not stored for return {}", returnId, ex);
        }
    }

    private void write(Long returnId) {
        RetailTransaction current = locks.lockReturn(returnId);
        Instant evaluatedAt = clock.instant();
        BehaviourInput input = assembler.assemble(current, evaluatedAt, clock.zone());
        BehaviourResult result = math.evaluate(input);
        evaluations.saveAndFlush(new BehaviourEvaluation(current, result));
    }
}
