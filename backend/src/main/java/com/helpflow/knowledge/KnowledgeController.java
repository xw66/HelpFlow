package com.helpflow.knowledge;

import com.helpflow.auth.Actor;
import com.helpflow.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

import static com.helpflow.knowledge.KnowledgeRecords.*;

@RestController
@RequestMapping("/api/knowledge")
class KnowledgeController {
    private final KnowledgeDocuments documents;
    private final RagService rag;

    KnowledgeController(KnowledgeDocuments documents, RagService rag) {
        this.documents = documents;
        this.rag = rag;
    }

    @GetMapping("/documents")
    ApiResponse<DocumentPage> list(@AuthenticationPrincipal Actor actor,
                                   @RequestParam(required = false) Status status,
                                   @RequestParam(defaultValue = "1") @Min(1) int page,
                                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return new ApiResponse<>(documents.list(actor, status, page, size));
    }

    @GetMapping("/documents/{id}")
    ApiResponse<DocumentDetail> detail(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                                       @RequestParam(defaultValue = "1") @Min(1) int page) {
        return new ApiResponse<>(documents.detail(actor, id, page));
    }

    @PostMapping(path = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Document> upload(@AuthenticationPrincipal Actor actor, @RequestPart MultipartFile file,
                                 @RequestParam(defaultValue = "STAFF") Visibility visibility) throws IOException {
        return new ApiResponse<>(documents.upload(actor, file, visibility));
    }

    @PostMapping(path = "/documents/{id}/versions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApiResponse<Document> replace(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                                  @RequestPart MultipartFile file) throws IOException {
        return new ApiResponse<>(documents.replace(actor, id, file));
    }

    @PostMapping("/documents/{id}/reindex")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApiResponse<Document> reindex(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id) {
        return new ApiResponse<>(documents.reindex(actor, id));
    }

    @PostMapping("/documents/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void retry(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id) {
        documents.retry(actor, id);
    }

    @DeleteMapping("/documents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id) {
        documents.delete(actor, id);
    }

    @GetMapping("/search")
    ApiResponse<SearchResult> search(@AuthenticationPrincipal Actor actor, @RequestParam @NotBlank @Size(max = 1000) String q,
                                     @RequestParam(defaultValue = "5") @Min(1) @Max(10) int limit) {
        return new ApiResponse<>(rag.search(actor, q.strip(), limit));
    }

    @PostMapping("/answer")
    ApiResponse<Answer> answer(@AuthenticationPrincipal Actor actor, @Valid @RequestBody Question input) {
        return new ApiResponse<>(rag.answer(actor, input.question().strip()));
    }

    record Question(@NotBlank @Size(max = 1000) String question) {}
}
