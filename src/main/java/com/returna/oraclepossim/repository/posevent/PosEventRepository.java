package com.returna.oraclepossim.repository.posevent;

import com.returna.oraclepossim.model.posevent.PosEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

public interface PosEventRepository extends JpaRepository<PosEvent, Long>, JpaSpecificationExecutor<PosEvent> {

    Optional<PosEvent> findByEventId(String eventId);
}
