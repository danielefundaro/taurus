package com.fundaro.zodiac.taurus.service.finance;

import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentLinkDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanTotalsDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionDTO;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeCalculator.Status;
import com.fundaro.zodiac.taurus.service.impl.FinanceReportService.ReportContent;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * L'esportazione delle posizioni: intestazione, colonne della specifica, celle neutralizzate contro le formule e notifica
 * a ogni file prodotto.
 */
class MembershipFeeReportServiceTest {

    private final JwtAuthenticationToken token = authentication();
    private MembershipFeeService feeService;
    private MembershipFeeReportService reportService;
    private PlanDTO plan;

    @BeforeEach
    void setUp() {
        feeService = mock(MembershipFeeService.class);
        reportService = new MembershipFeeReportService(feeService);
        plan = new PlanDTO(
            7L,
            2026,
            "Quota associativa 2026",
            null,
            LocalDate.of(2026, 3, 31),
            1L,
            "Quote associative",
            "EUR",
            List.of(),
            new PlanTotalsDTO(2, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE, 0, 0, 0, 1, 1, 1),
            0
        );
        PositionDTO paid = position(
            1L,
            "Anna Bianchi",
            "30.00",
            "30.00",
            Status.PAID,
            false,
            "=HYPERLINK(\"http://x\")",
            List.of(new PaymentLinkDTO(10L, 100L, LocalDate.of(2026, 2, 3), "Cassa", new BigDecimal("30.00")))
        );
        PositionDTO unpaid = position(2L, "@Carlo Verdi", "30.00", "0", Status.UNPAID, true, null, List.of());
        when(feeService.reportData(anyLong(), any())).thenReturn(new MembershipFeeService.ReportData(plan, List.of(paid, unpaid)));
        when(feeService.zoneId()).thenReturn(ZoneId.of("Europe/Rome"));
    }

    @Test
    void writesTheCsvWithHeaderColumnsAndNeutralizedCells() {
        ReportContent report = reportService.export(7L, "csv", token);

        String csv = new String(report.bytes(), StandardCharsets.UTF_8);
        assertThat(report.fileName()).isEqualTo("quote-2026-quota-associativa-2026.csv");
        assertThat(report.mimeType()).startsWith("text/csv");
        assertThat(csv).startsWith("﻿Quote associative;\"Quota associativa 2026\"");
        assertThat(csv).contains("Tenant;\"tenant-a\"").contains("Scadenza;\"31/03/2026\"").contains("Richiesto da;\"Maria Neri\"");
        assertThat(csv).contains("\"Socio\";\"Tariffa\";\"Dovuto\";\"Versato\";\"Residuo\";\"Stato\";\"Scaduta\";\"Scadenza\";\"Movimenti collegati\";\"Note\"");
        assertThat(csv).contains("\"Anna Bianchi\";\"Ordinaria\";30,00;30,00;0,00;\"Versata\";\"No\";\"31/03/2026\";\"03/02/2026 Cassa 30,00\";\"'=HYPERLINK(\"\"http://x\"\")\"");
        assertThat(csv).contains("\"'@Carlo Verdi\";\"Ordinaria\";30,00;0,00;30,00;\"Da versare\";\"Sì\"");
        verify(feeService).notifyReportExported(eq(plan), eq("csv"), eq(token));
    }

    @Test
    void writesTheXlsxWithNumbersAndNeutralizedText() throws Exception {
        ReportContent report = reportService.export(7L, "XLSX", token);

        assertThat(report.fileName()).endsWith(".xlsx");
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(report.bytes()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertThat(sheet.getSheetName()).isEqualTo("Quote 2026");
            assertThat(sheet.getRow(4).getCell(0).getStringCellValue()).isEqualTo("Socio");
            assertThat(sheet.getRow(5).getCell(2).getNumericCellValue()).isEqualTo(30.0);
            assertThat(sheet.getRow(5).getCell(9).getStringCellValue()).startsWith("'=");
            assertThat(sheet.getRow(6).getCell(0).getStringCellValue()).isEqualTo("'@Carlo Verdi");
        }
        verify(feeService).notifyReportExported(eq(plan), eq("xlsx"), eq(token));
    }

    @Test
    void refusesOtherFormatsWithoutNotice() {
        assertThatThrownBy(() -> reportService.export(7L, "pdf", token))
            .isInstanceOf(RequestAlertException.class)
            .hasFieldOrPropertyWithValue("errorKey", "finance.report.unsupportedFormat");
        verify(feeService, never()).reportData(anyLong(), any());
        verify(feeService, never()).notifyReportExported(any(), any(), any());
    }

    private static PositionDTO position(
        Long id,
        String name,
        String due,
        String paid,
        Status status,
        boolean overdue,
        String notes,
        List<PaymentLinkDTO> payments
    ) {
        BigDecimal dueAmount = new BigDecimal(due);
        BigDecimal paidAmount = new BigDecimal(paid);
        return new PositionDTO(
            id,
            7L,
            id,
            name,
            true,
            1L,
            "Ordinaria",
            dueAmount,
            false,
            false,
            dueAmount,
            paidAmount,
            dueAmount.subtract(paidAmount),
            status,
            overdue,
            notes,
            payments,
            0
        );
    }

    private static JwtAuthenticationToken authentication() {
        Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "none")
            .subject("user-1")
            .claim("tenant", "tenant-a")
            .claim("given_name", "Maria")
            .claim("family_name", "Neri")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();
        return new JwtAuthenticationToken(jwt);
    }
}
