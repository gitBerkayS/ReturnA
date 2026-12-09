package com.returna.oraclepossim.repository.restriction;

import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OperationalRestrictionRepository extends JpaRepository<OperationalRestriction, Long> {

    Optional<OperationalRestriction> findByScopeTypeAndSubjectId(RestrictionScope scopeType, Long subjectId);
}
