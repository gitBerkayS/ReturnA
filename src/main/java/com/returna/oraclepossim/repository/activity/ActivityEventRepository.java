package com.returna.oraclepossim.repository.activity;

import com.returna.oraclepossim.model.activity.ActivityEvent;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ActivityEventRepository extends JpaRepository<ActivityEvent, Long>,
        JpaSpecificationExecutor<ActivityEvent> {

    boolean existsByDedupKey(String dedupKey);

    List<ActivityEvent> findByCustomerIdOrderByOccurredAtDescIdDesc(Long customerId, Pageable pageable);

    long countByCustomerId(Long customerId);

    List<ActivityEvent> findByCorrelationId(String correlationId);

    List<ActivityEvent> findByReturnTransactionIdIn(Collection<Long> returnTransactionIds);

    List<ActivityEvent> findByReturnTransactionIdOrderByOccurredAtAscIdAsc(Long returnTransactionId);

    List<ActivityEvent> findByEmployeeIdInOrReturnEmployeeIdIn(Collection<Long> employeeIds,
                                                               Collection<Long> returnEmployeeIds);

    Optional<ActivityEvent> findFirstByReturnTransactionIdAndTypeOrderByIdDesc(
            Long returnTransactionId, ActivityEventType type);

    default List<ActivityEvent> findWithin(Long employeeId, Long customerId, Long returnId, Long originalSaleId,
                                           ActivityEventType type, ActivityOutcome outcome, Instant fromInclusive,
                                           Instant toInclusive) {
        return findAll(within(employeeId, customerId, returnId, originalSaleId, type, outcome, fromInclusive, toInclusive),
                Sort.by(Sort.Order.asc("occurredAt"), Sort.Order.asc("id")));
    }

    private static Specification<ActivityEvent> within(Long employeeId, Long customerId, Long returnId,
                                                       Long originalSaleId, ActivityEventType type,
                                                       ActivityOutcome outcome, Instant fromInclusive,
                                                       Instant toInclusive) {
        return (root, query, criteria) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (employeeId != null) {
                predicates.add(criteria.or(
                        criteria.equal(root.get("employee").get("id"), employeeId),
                        criteria.equal(root.get("returnEmployee").get("id"), employeeId)));
            }
            if (customerId != null) {
                predicates.add(criteria.equal(root.get("customer").get("id"), customerId));
            }
            if (returnId != null) {
                predicates.add(criteria.equal(root.get("returnTransaction").get("id"), returnId));
            }
            if (originalSaleId != null) {
                predicates.add(criteria.equal(root.get("originalSale").get("id"), originalSaleId));
            }
            if (type != null) {
                predicates.add(criteria.equal(root.get("type"), type));
            }
            if (outcome != null) {
                predicates.add(criteria.equal(root.get("outcome"), outcome));
            }
            predicates.add(criteria.greaterThanOrEqualTo(root.get("occurredAt"), fromInclusive));
            predicates.add(criteria.lessThanOrEqualTo(root.get("occurredAt"), toInclusive));
            return criteria.and(predicates.toArray(Predicate[]::new));
        };
    }
}
