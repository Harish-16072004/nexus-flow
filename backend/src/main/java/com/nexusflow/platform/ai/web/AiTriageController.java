package com.nexusflow.platform.ai.web;

import com.nexusflow.platform.ai.service.OperationalTriageRagService;
import com.nexusflow.platform.security.WarehouseContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/ai")
public class AiTriageController {

    public record TriageRequest(String question) {}

    private final OperationalTriageRagService ragService;

    public AiTriageController(OperationalTriageRagService ragService) {
        this.ragService = ragService;
    }

    @PostMapping("/triage")
    @PreAuthorize("hasAnyRole('OPS_ANALYST','WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    public OperationalTriageRagService.AiTriageResponse triage(@RequestBody TriageRequest request) {
        return ragService.triage(WarehouseContext.requireWarehouseId(), request.question());
    }
}
