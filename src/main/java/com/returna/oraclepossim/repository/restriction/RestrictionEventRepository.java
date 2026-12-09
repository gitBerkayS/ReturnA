package com.returna.oraclepossim.repository.restriction;

import com.returna.oraclepossim.model.restriction.RestrictionEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RestrictionEventRepository extends JpaRepository<RestrictionEvent, Long> {

    List<RestrictionEvent> findByRestrictionIdOrderByIdAsc(Long restrictionId);
}
