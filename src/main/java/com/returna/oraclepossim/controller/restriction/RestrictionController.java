package com.returna.oraclepossim.controller.restriction;

import com.returna.oraclepossim.dto.restriction.RestrictionDecisionRequest;
import com.returna.oraclepossim.dto.restriction.RestrictionStatusResponse;
import com.returna.oraclepossim.service.restriction.RestrictionAuthorizationService;
import com.returna.oraclepossim.service.restriction.RestrictionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/restrictions")
public class RestrictionController {

    private final RestrictionService restrictions;
    private final RestrictionAuthorizationService authorizations;

    public RestrictionController(RestrictionService restrictions, RestrictionAuthorizationService authorizations) {
        this.restrictions = restrictions;
        this.authorizations = authorizations;
    }

    @GetMapping
    public RestrictionStatusResponse status(@RequestParam(name = "scope", required = false) String scope,
                                            @RequestParam(name = "subjectId", required = false) Long subjectId) {
        return restrictions.status(scope, subjectId);
    }

    @GetMapping("/{restrictionId}")
    public RestrictionStatusResponse authorization(@PathVariable Long restrictionId) {
        return restrictions.status(restrictionId);
    }

    @PostMapping("/{restrictionId}/decisions")
    public RestrictionStatusResponse decide(@PathVariable Long restrictionId,
                                            @RequestBody RestrictionDecisionRequest request) {
        return authorizations.decide(restrictionId, request);
    }
}
