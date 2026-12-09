package com.returna.oraclepossim.dto.posevent;

import java.util.List;

public record PosEventBatchResponse(String evidence, List<PosEventReceiptResponse> events) {
}
