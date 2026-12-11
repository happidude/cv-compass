package com.cvcompass.backend.ingestion.controller;

import com.cvcompass.backend.ingestion.dto.OcrBatchRerun;
import com.cvcompass.backend.ingestion.dto.OcrRerun;
import com.cvcompass.backend.ingestion.service.OcrRerunService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class OcrRerunController {
    private final OcrRerunService service;

    public OcrRerunController(OcrRerunService service) {
        this.service = service;
    }

    @PostMapping("/documents/{id}/ocr-reruns")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public OcrRerun document(@PathVariable long id) {
        return service.rerun(id);
    }

    @PostMapping("/batches/{batchId}/ocr-reruns")
    public OcrBatchRerun batch(@PathVariable long batchId) {
        return service.rerunBatch(batchId);
    }
}
