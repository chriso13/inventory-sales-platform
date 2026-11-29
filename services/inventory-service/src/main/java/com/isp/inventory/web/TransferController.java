package com.isp.inventory.web;

import com.isp.common.security.BranchScope;
import com.isp.inventory.domain.StockTransfer;
import com.isp.inventory.domain.TransferLine;
import com.isp.inventory.domain.TransferStatus;
import com.isp.inventory.service.TransferService;
import com.isp.messaging.events.Contracts.StockLine;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/inventory/transfers")
@Tag(name = "Stock transfers")
public class TransferController {

    public record LineRequest(@NotNull UUID productId, @Min(1) @Max(1_000_000) int quantity) { }
    public record CreateRequest(@NotNull UUID toBranchId, @Size(max = 300) String notes,
                                @NotEmpty @Size(max = 200) List<@Valid LineRequest> items) { }
    public record ReceivedLine(@NotNull UUID productId, @Min(0) @Max(1_000_000) int receivedQuantity) { }
    /** items may be omitted: everything that was sent is taken as received. */
    public record ReceiveRequest(List<@Valid ReceivedLine> items) { }
    public record RejectRequest(@Size(max = 300) String reason) { }

    public record LineDto(UUID productId, String sku, String productName, int quantity, Integer receivedQuantity,
                          BigDecimal unitCost) {
        static LineDto from(TransferLine l) {
            return new LineDto(l.getProductId(), l.getSku(), l.getProductName(), l.getQuantity(),
                    l.getReceivedQuantity(), l.getUnitCost());
        }
    }

    public record TransferDto(UUID id, String number, UUID fromBranchId, UUID toBranchId, TransferStatus status,
                              String notes, String rejectReason, String requestedBy, Instant requestedAt,
                              String approvedBy, Instant approvedAt, String receivedBy, Instant receivedAt,
                              List<LineDto> lines) {
        static TransferDto from(StockTransfer t) {
            return new TransferDto(t.getId(), t.getNumber(), t.getFromBranchId(), t.getToBranchId(), t.getStatus(),
                    t.getNotes(), t.getRejectReason(), t.getRequestedBy(), t.getRequestedAt(), t.getApprovedBy(),
                    t.getApprovedAt(), t.getReceivedBy(), t.getReceivedAt(),
                    t.getLines().stream().map(LineDto::from).toList());
        }
    }

    private final TransferService service;

    public TransferController(TransferService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    @Operation(summary = "Transfers leaving or arriving in the working branch (head office: all)")
    public Page<TransferDto> list(@RequestParam(required = false) TransferStatus status,
                                  @PageableDefault(size = 20, sort = "requestedAt", direction = Sort.Direction.DESC) Pageable pageable,
                                  @AuthenticationPrincipal Jwt jwt) {
        return service.search(BranchScope.of(jwt).filter(), status, pageable).map(TransferDto::from);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    public TransferDto get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return TransferDto.from(service.get(id, BranchScope.of(jwt).filter()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('TRANSFER_REQUEST')")
    @Operation(summary = "Request a transfer from the working branch to another branch")
    public TransferDto create(@Valid @RequestBody CreateRequest r, @AuthenticationPrincipal Jwt jwt) {
        List<StockLine> lines = r.items().stream().map(i -> new StockLine(i.productId(), i.quantity())).toList();
        return TransferDto.from(service.request(BranchScope.of(jwt).require(), r.toBranchId(), r.notes(), lines,
                user(jwt)));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('TRANSFER_APPROVE')")
    @Operation(summary = "Sending branch approves: the stock leaves the sender and is in transit")
    public TransferDto approve(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return TransferDto.from(service.approve(id, BranchScope.of(jwt).require(), user(jwt)));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('TRANSFER_APPROVE')")
    public TransferDto reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest r, @AuthenticationPrincipal Jwt jwt) {
        return TransferDto.from(service.reject(id, BranchScope.of(jwt).require(), r.reason(), user(jwt)));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('TRANSFER_REQUEST')")
    @Operation(summary = "Cancel a transfer that is not approved yet")
    public TransferDto cancel(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return TransferDto.from(service.cancel(id, BranchScope.of(jwt).require()));
    }

    @PostMapping("/{id}/receive")
    @PreAuthorize("hasAuthority('TRANSFER_RECEIVE')")
    @Operation(summary = "Receiving branch confirms; send the received quantities when they differ from what was sent")
    public TransferDto receive(@PathVariable UUID id, @Valid @RequestBody(required = false) ReceiveRequest r,
                               @AuthenticationPrincipal Jwt jwt) {
        Map<UUID, Integer> received = null;
        if (r != null && r.items() != null) {
            received = new HashMap<>();
            for (ReceivedLine l : r.items()) {
                received.put(l.productId(), l.receivedQuantity());
            }
        }
        return TransferDto.from(service.receive(id, BranchScope.of(jwt).require(), received, user(jwt)));
    }

    private static String user(Jwt jwt) {
        String u = jwt.getClaimAsString("username");
        return u != null ? u : jwt.getSubject();
    }
}
