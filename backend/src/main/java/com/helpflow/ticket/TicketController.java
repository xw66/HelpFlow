package com.helpflow.ticket;

import com.helpflow.auth.Actor;
import com.helpflow.ai.ConversationService;
import com.helpflow.common.ApiResponse;
import com.helpflow.knowledge.KnowledgeRecords.Answer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.helpflow.ticket.TicketRecords.*;

@RestController
@RequestMapping("/api/tickets")
class TicketController {
    private final TicketService tickets;
    private final TicketAdvisor advisor;
    private final ConversationService conversations;

    TicketController(TicketService tickets, TicketAdvisor advisor, ConversationService conversations) {
        this.tickets = tickets;
        this.advisor = advisor;
        this.conversations = conversations;
    }

    @GetMapping
    ApiResponse<Page> list(@AuthenticationPrincipal Actor actor,
                           @RequestParam(required = false) TicketState status,
                           @RequestParam(required = false) TicketPriority priority,
                           @RequestParam(defaultValue = "") @Size(max = 100) String q,
                           @RequestParam(defaultValue = "false") boolean archived,
                           @RequestParam(defaultValue = "false") boolean overdue,
                           @RequestParam(defaultValue = "1") @Min(1) int page,
                           @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return new ApiResponse<>(tickets.list(actor, status, priority, q.strip(), archived, overdue, page, size));
    }

    @GetMapping("/overview")
    ApiResponse<Overview> overview(@AuthenticationPrincipal Actor actor) {
        return new ApiResponse<>(tickets.overview(actor));
    }

    @GetMapping("/candidates")
    ApiResponse<List<Candidate>> candidates(@AuthenticationPrincipal Actor actor) {
        return new ApiResponse<>(tickets.candidates(actor));
    }

    @GetMapping("/customers")
    ApiResponse<List<Customer>> customers(@AuthenticationPrincipal Actor actor,
                                          @RequestParam(defaultValue = "") @Size(max = 80) String q,
                                          @RequestParam(required = false) @Positive Long includeUserId) {
        return new ApiResponse<>(tickets.customers(actor, q.strip(), includeUserId));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Ticket> create(@AuthenticationPrincipal Actor actor, @RequestHeader("Idempotency-Key") UUID key,
                               @RequestHeader(value = "Assistant-Draft-Id", required = false) @Positive Long draft,
                               @Valid @RequestBody Create request) {
        return new ApiResponse<>(draft == null ? tickets.create(actor, request, key)
                : conversations.confirmTicket(actor, draft, request, key));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Ticket> createWithFiles(@AuthenticationPrincipal Actor actor, @RequestHeader("Idempotency-Key") UUID key,
                                       @RequestHeader(value = "Assistant-Draft-Id", required = false) @Positive Long draft,
                                       @Valid @RequestPart("request") Create request,
                                       @RequestPart(value = "files", required = false) List<MultipartFile> files) throws IOException {
        actor.require(com.helpflow.user.Permission.TICKET_USE);
        var uploads = TicketUpload.read(files);
        return new ApiResponse<>(draft == null ? tickets.create(actor, request, key, uploads)
                : conversations.confirmTicket(actor, draft, request, key, uploads));
    }

    @GetMapping("/{id}")
    ApiResponse<Detail> detail(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                               @RequestParam(defaultValue = "1") @Min(1) int activityPage) {
        return new ApiResponse<>(tickets.detail(actor, id, activityPage));
    }

    @PutMapping("/{id}")
    ApiResponse<Ticket> edit(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                             @Valid @RequestBody Edit request) {
        return new ApiResponse<>(tickets.edit(actor, id, request));
    }

    @PostMapping("/{id}/assign")
    ApiResponse<Ticket> assign(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                               @Valid @RequestBody Assignment request) {
        return new ApiResponse<>(tickets.assign(actor, id, request.assigneeId()));
    }

    @PostMapping("/{id}/status")
    ApiResponse<Ticket> status(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                               @Valid @RequestBody Transition request) {
        return new ApiResponse<>(tickets.transition(actor, id, request.status()));
    }

    @PostMapping(path = "/{id}/comments", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    void comment(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                 @Valid @RequestBody CommentInput request) {
        tickets.comment(actor, id, request.content(), List.of());
    }

    @PostMapping(path = "/{id}/comments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    void commentWithFiles(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                          @Valid @RequestPart("request") CommentInput request,
                          @RequestPart(value = "files", required = false) List<MultipartFile> files) throws IOException {
        tickets.accessibleTicket(actor, id);
        tickets.comment(actor, id, request.content(), TicketUpload.read(files));
    }

    @GetMapping("/{id}/attachments/{fileId}")
    ResponseEntity<byte[]> attachment(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                                      @PathVariable @Positive long fileId) {
        var file = tickets.attachment(actor, id, fileId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(file.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.name(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox")
                .body(file.content());
    }

    @GetMapping("/{id}/collaboration")
    ApiResponse<Collaboration> collaboration(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id) {
        return new ApiResponse<>(tickets.collaboration(actor, id));
    }

    @PostMapping("/{id}/rating")
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Rating> rate(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                             @Valid @RequestBody RateInput request) {
        return new ApiResponse<>(tickets.rate(actor, id, request.stars(), request.feedback().strip()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void archive(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id) {
        tickets.archive(actor, id);
    }

    @PutMapping("/{id}/takeover")
    ApiResponse<Ticket> takeover(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                                  @Valid @RequestBody Takeover request) {
        return new ApiResponse<>(tickets.takeover(actor, id, request.enabled()));
    }

    @GetMapping("/{id}/advice")
    ApiResponse<TicketAdviceMapper.Advice> advice(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id) {
        return new ApiResponse<>(advisor.view(actor, id));
    }

    @PostMapping("/{id}/advice/adopt")
    ApiResponse<Ticket> adoptAdvice(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id) {
        return new ApiResponse<>(advisor.adopt(actor, id));
    }

    @PostMapping("/{id}/reply-draft")
    ApiResponse<Answer> draft(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id) {
        return new ApiResponse<>(advisor.draft(actor, id));
    }

    record Assignment(@Positive Long assigneeId) {}
    record Transition(@NotNull TicketState status) {}
    record CommentInput(@NotNull @Size(max = 4000) String content) {}
    record RateInput(@NotNull @Min(1) @Max(5) Integer stars, @NotNull @Size(max = 500) String feedback) {}
    record Takeover(@NotNull Boolean enabled) {}
}
