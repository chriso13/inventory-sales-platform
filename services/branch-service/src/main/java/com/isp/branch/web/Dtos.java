package com.isp.branch.web;

import com.isp.branch.domain.Branch;
import com.isp.branch.domain.Business;
import com.isp.branch.domain.BusinessMode;
import com.isp.branch.domain.ExchangeRate;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    public record BusinessDto(String name, BusinessMode mode, boolean multiBranch, String defaultCurrency) {
        public static BusinessDto from(Business b) {
            return new BusinessDto(b.getName(), b.getMode(), b.isMultiBranch(), b.getDefaultCurrency());
        }
    }

    public record BusinessRequest(@NotBlank @Size(max = 150) String name, @NotNull BusinessMode mode,
                                  boolean multiBranch,
                                  @NotBlank @Pattern(regexp = "[A-Za-z]{3}") String defaultCurrency) { }

    public record BranchDto(UUID id, String code, String name, String address, String phone, String currency,
                            boolean main, boolean active) {
        public static BranchDto from(Branch b) {
            return new BranchDto(b.getId(), b.getCode(), b.getName(), b.getAddress(), b.getPhone(), b.getCurrency(),
                    b.isMain(), b.isActive());
        }
    }

    public record BranchRequest(@NotBlank @Size(max = 20) String code, @NotBlank @Size(max = 120) String name,
                                @Size(max = 300) String address, @Size(max = 30) String phone,
                                @NotBlank @Pattern(regexp = "[A-Za-z]{3}") String currency, Boolean active) { }

    public record RateDto(UUID id, String fromCurrency, String toCurrency, BigDecimal rate, LocalDate effectiveDate) {
        public static RateDto from(ExchangeRate r) {
            return new RateDto(r.getId(), r.getFromCurrency(), r.getToCurrency(), r.getRate(), r.getEffectiveDate());
        }
    }

    public record RateRequest(@NotBlank @Pattern(regexp = "[A-Za-z]{3}") String fromCurrency,
                              @NotBlank @Pattern(regexp = "[A-Za-z]{3}") String toCurrency,
                              @NotNull @DecimalMin(value = "0.00000001") BigDecimal rate,
                              @NotNull LocalDate effectiveDate) { }

    public record ConversionDto(String from, String to, LocalDate date, BigDecimal rate, boolean inverse) { }

    /** What the frontend needs once after sign-in: hides branch pickers when there is one branch. */
    public record ContextDto(BusinessDto business, boolean showBranches, List<BranchDto> branches) { }
}
