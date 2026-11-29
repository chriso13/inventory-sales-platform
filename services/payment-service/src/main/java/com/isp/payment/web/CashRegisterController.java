package com.isp.payment.web;

import com.isp.common.security.BranchScope;
import com.isp.common.security.Permissions;
import com.isp.payment.domain.RegisterShift;
import com.isp.payment.domain.ShiftStatus;
import com.isp.payment.service.CashRegisterService;
import com.isp.payment.service.CashRegisterService.Actor;
import com.isp.payment.web.RegisterDtos.CloseRequest;
import com.isp.payment.web.RegisterDtos.MovementRequest;
import com.isp.payment.web.RegisterDtos.OpenShiftRequest;
import com.isp.payment.web.RegisterDtos.RegisterDto;
import com.isp.payment.web.RegisterDtos.RegisterRequest;
import com.isp.payment.web.RegisterDtos.ReviewRequest;
import com.isp.payment.web.RegisterDtos.SettingsDto;
import com.isp.payment.web.RegisterDtos.SettingsRequest;
import com.isp.payment.web.RegisterDtos.ShiftDto;
import com.isp.payment.web.RegisterDtos.ShiftSummaryDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/registers")
@Tag(name = "Cash register")
public class CashRegisterController {

    private final CashRegisterService service;

    public CashRegisterController(CashRegisterService service) {
        this.service = service;
    }

    // ---------------------------------------------------------------- registers and settings
    @GetMapping
    @PreAuthorize("hasAnyAuthority('" + Permissions.REGISTER_OPERATE + "','" + Permissions.REGISTER_VIEW + "')")
    @Operation(summary = "Registers of your branch (head office in All branches: every branch)")
    public List<RegisterDto> registers(@AuthenticationPrincipal Jwt jwt) {
        return service.registers(BranchScope.of(jwt).filter()).stream().map(RegisterDto::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + Permissions.REGISTER_MANAGE + "')")
    public RegisterDto create(@Valid @RequestBody RegisterRequest r, Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        return RegisterDto.from(service.createRegister(r.name(), actor(auth, jwt)));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Permissions.REGISTER_MANAGE + "')")
    @Operation(summary = "Rename a register or switch it on or off")
    public RegisterDto update(@PathVariable UUID id, @Valid @RequestBody RegisterRequest r, Authentication auth,
                              @AuthenticationPrincipal Jwt jwt) {
        return RegisterDto.from(service.updateRegister(id, r.name(), r.active(), actor(auth, jwt)));
    }

    @GetMapping("/settings")
    @PreAuthorize("hasAnyAuthority('" + Permissions.REGISTER_OPERATE + "','" + Permissions.REGISTER_VIEW + "')")
    public SettingsDto settings() {
        return SettingsDto.from(service.settings());
    }

    @PutMapping("/settings")
    @PreAuthorize("hasAuthority('" + Permissions.REGISTER_MANAGE + "')")
    @Operation(summary = "Require an open shift for cash, and the variance that needs a manager's review")
    public SettingsDto updateSettings(@Valid @RequestBody SettingsRequest r) {
        return SettingsDto.from(service.updateSettings(r.requireShiftForCash(), r.varianceTolerance()));
    }

    // ---------------------------------------------------------------- shifts
    @GetMapping("/shifts")
    @PreAuthorize("hasAuthority('" + Permissions.REGISTER_VIEW + "')")
    @Operation(summary = "Shifts of your branch (head office in All branches: every branch)")
    public Page<ShiftSummaryDto> shifts(@RequestParam(required = false) ShiftStatus status,
                                        @RequestParam(defaultValue = "false") boolean needsReview,
                                        @PageableDefault(size = 20, sort = "openedAt", direction = Sort.Direction.DESC)
                                        Pageable pageable, @AuthenticationPrincipal Jwt jwt) {
        return service.search(BranchScope.of(jwt).filter(), status, needsReview, pageable)
                .map(ShiftSummaryDto::from);
    }

    @GetMapping("/shifts/current")
    @PreAuthorize("hasAuthority('" + Permissions.REGISTER_OPERATE + "')")
    @Operation(summary = "Your open shift (204 when you have none)")
    public ResponseEntity<ShiftDto> current(Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        return service.current(jwt.getSubject()).map(s -> ResponseEntity.ok(dto(s, auth)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/shifts/{id}")
    @PreAuthorize("hasAnyAuthority('" + Permissions.REGISTER_OPERATE + "','" + Permissions.REGISTER_VIEW + "')")
    public ShiftDto get(@PathVariable UUID id, Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        RegisterShift s = service.get(id, BranchScope.of(jwt).filter());
        // a cashier can only open their own shift; viewing every shift needs REGISTER_VIEW
        if (!has(auth, Permissions.REGISTER_VIEW) && !s.getOpenedBy().equals(jwt.getSubject())) {
            throw new com.isp.common.web.BusinessException(HttpStatus.NOT_FOUND, "error.shift_not_found");
        }
        return dto(s, auth);
    }

    @PostMapping("/shifts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + Permissions.REGISTER_OPERATE + "')")
    @Operation(summary = "Open your shift on a register with the cash already in the drawer")
    public ShiftDto open(@Valid @RequestBody OpenShiftRequest r, Authentication auth, @AuthenticationPrincipal Jwt jwt) {
        return dto(service.open(r.registerId(), r.openingFloat(), actor(auth, jwt)), auth);
    }

    @PostMapping("/shifts/{id}/movements")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + Permissions.REGISTER_OPERATE + "')")
    @Operation(summary = "Paid-in (cash added) or paid-out (cash taken, e.g. a bank drop) with a reason")
    public ShiftDto movement(@PathVariable UUID id, @Valid @RequestBody MovementRequest r, Authentication auth,
                             @AuthenticationPrincipal Jwt jwt) {
        service.addMovement(id, r.type(), r.amount(), r.reason(), actor(auth, jwt));
        return dto(service.get(id, BranchScope.of(jwt).filter()), auth);
    }

    @PostMapping("/shifts/{id}/close")
    @PreAuthorize("hasAuthority('" + Permissions.REGISTER_OPERATE + "')")
    @Operation(summary = "Close the shift with the counted cash; the variance is worked out here")
    public ShiftDto close(@PathVariable UUID id, @Valid @RequestBody CloseRequest r, Authentication auth,
                          @AuthenticationPrincipal Jwt jwt) {
        return dto(service.close(id, r.countedCash(), r.notes(), actor(auth, jwt)), auth);
    }

    @PostMapping("/shifts/{id}/review")
    @PreAuthorize("hasAuthority('" + Permissions.REGISTER_MANAGE + "')")
    @Operation(summary = "A manager signs off a shift whose variance was over the tolerance")
    public ShiftDto review(@PathVariable UUID id, @RequestBody(required = false) ReviewRequest r, Authentication auth,
                           @AuthenticationPrincipal Jwt jwt) {
        return dto(service.review(id, r == null ? null : r.note(), actor(auth, jwt)), auth);
    }

    // ---------------------------------------------------------------- helpers
    private ShiftDto dto(RegisterShift s, Authentication auth) {
        return ShiftDto.from(s, service.totals(s), service.movementsOf(s.getId()), has(auth, Permissions.REGISTER_MANAGE));
    }

    private static Actor actor(Authentication auth, Jwt jwt) {
        String name = jwt.getClaimAsString("name");
        return new Actor(jwt.getSubject(), name != null ? name : jwt.getClaimAsString("username"),
                BranchScope.of(jwt).branchId(), has(auth, Permissions.REGISTER_MANAGE));
    }

    private static boolean has(Authentication auth, String permission) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(permission));
    }
}
