package com.returna.oraclepossim.repository.review;

import com.returna.oraclepossim.model.review.ManagerReview;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ManagerReviewRepository extends JpaRepository<ManagerReview, Long> {

    Optional<ManagerReview> findByReturnTransactionId(Long returnTransactionId);

    List<ManagerReview> findByReturnTransactionIdIn(Collection<Long> returnTransactionIds);
}
