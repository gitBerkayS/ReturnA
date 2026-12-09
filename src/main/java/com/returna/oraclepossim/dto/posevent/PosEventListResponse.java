package com.returna.oraclepossim.dto.posevent;

import java.util.List;

public record PosEventListResponse(List<PosEventView> events, boolean truncated) {
}
