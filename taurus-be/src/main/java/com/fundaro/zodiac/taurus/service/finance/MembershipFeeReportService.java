package com.fundaro.zodiac.taurus.service.finance;

import com.fundaro.zodiac.taurus.security.SecurityUtils;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentLinkDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionDTO;
import com.fundaro.zodiac.taurus.service.export.SpreadsheetCells;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeCalculator.Status;
import com.fundaro.zodiac.taurus.service.impl.FinanceReportService.ReportContent;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * The positions of a membership fee plan as CSV or XLSX (docs/membership-fees-spec.md): name, rate, due, paid, remaining,
 * state, due date and the linked movements with date and account. The header names tenant, plan, date and author, like
 * the reports of the finance; the text cells are neutralized against formula injection.
 */
@Service
@Transactional(readOnly = true)
public class MembershipFeeReportService {

    static final List<String> HEADERS = List.of(
        "Socio",
        "Tariffa",
        "Dovuto",
        "Versato",
        "Residuo",
        "Stato",
        "Scaduta",
        "Scadenza",
        "Movimenti collegati",
        "Note"
    );
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final MembershipFeeService feeService;

    public MembershipFeeReportService(MembershipFeeService feeService) {
        this.feeService = feeService;
    }

    public ReportContent export(long planId, String format, AbstractAuthenticationToken token) {
        String normalized = format == null || format.isBlank() ? "csv" : format.toLowerCase(Locale.ROOT);
        if (!normalized.equals("csv") && !normalized.equals("xlsx"))
            throw new RequestAlertException(HttpStatus.BAD_REQUEST, "Formato di esportazione non supportato", "finance", "finance.report.unsupportedFormat");
        MembershipFeeService.ReportData data = feeService.reportData(planId, token);
        Header header = new Header(
            Objects.requireNonNullElse(SecurityUtils.getTenantIdFromAuthentication(token), ""),
            data.plan(),
            ZonedDateTime.now(feeService.zoneId()),
            MembershipFeeService.requester(token)
        );
        List<Object[]> rows = data.positions().stream().map(position -> row(data.plan(), position)).toList();
        String baseName = "quote-" + data.plan().year() + "-" + slug(data.plan().name());
        ReportContent content = normalized.equals("csv")
            ? new ReportContent(baseName + ".csv", "text/csv;charset=UTF-8", csv(header, rows))
            : new ReportContent(baseName + ".xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsx(header, rows));
        feeService.notifyReportExported(data.plan(), normalized, token);
        return content;
    }

    private static Object[] row(PlanDTO plan, PositionDTO position) {
        String movements = position.payments().stream().map(MembershipFeeReportService::movement).collect(Collectors.joining("; "));
        return new Object[] {
            position.userName(),
            position.rateName(),
            position.due(),
            position.paid(),
            position.remaining(),
            label(position.status()),
            position.overdue() ? "Sì" : "No",
            plan.dueDate(),
            movements,
            position.notes()
        };
    }

    private static String movement(PaymentLinkDTO payment) {
        return DATE.format(payment.bookingDate()) + " " + Objects.requireNonNullElse(payment.accountName(), "") + " "
            + decimal(payment.amount());
    }

    static String label(Status status) {
        return switch (status) {
            case EXEMPT -> "Esente";
            case OVERPAID -> "Versata in eccesso";
            case PAID -> "Versata";
            case PARTIALLY_PAID -> "Parziale";
            case UNPAID -> "Da versare";
        };
    }

    private static byte[] csv(Header header, List<Object[]> rows) {
        StringBuilder content = new StringBuilder("\uFEFF");
        content.append("Quote associative;").append(csvValue(header.plan().name())).append('\n');
        content.append("Tenant;").append(csvValue(header.tenant())).append('\n');
        content.append("Esercizio;").append(header.plan().year()).append('\n');
        content.append("Scadenza;").append(csvValue(DATE.format(header.plan().dueDate()))).append('\n');
        content.append("Generato il;").append(csvValue(TIMESTAMP.format(header.generatedAt()))).append('\n');
        content.append("Richiesto da;").append(csvValue(header.requestedBy())).append('\n');
        content.append('\n');
        content.append(String.join(";", HEADERS.stream().map(MembershipFeeReportService::csvValue).toList())).append('\n');
        for (Object[] row : rows) {
            List<String> cells = new ArrayList<>();
            for (Object cell : row) cells.add(cell instanceof BigDecimal amount ? decimal(amount) : csvValue(text(cell)));
            content.append(String.join(";", cells)).append('\n');
        }
        return content.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] xlsx(Header header, List<Object[]> rows) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Font bold = workbook.createFont();
            bold.setBold(true);
            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(bold);
            DataFormat dataFormat = workbook.createDataFormat();
            CellStyle moneyStyle = workbook.createCellStyle();
            moneyStyle.setDataFormat(dataFormat.getFormat("#,##0.00"));

            Sheet sheet = workbook.createSheet("Quote " + header.plan().year());
            Row title = sheet.createRow(0);
            title.createCell(0).setCellValue(SpreadsheetCells.neutralize(header.plan().name() + " - " + header.tenant()));
            title.getCell(0).setCellStyle(headerStyle);
            sheet.createRow(1).createCell(0).setCellValue("Esercizio " + header.plan().year() + ", scadenza " + DATE.format(header.plan().dueDate()));
            sheet
                .createRow(2)
                .createCell(0)
                .setCellValue(SpreadsheetCells.neutralize("Generato il " + TIMESTAMP.format(header.generatedAt()) + " da " + header.requestedBy()));
            Row headings = sheet.createRow(4);
            for (int index = 0; index < HEADERS.size(); index++) {
                headings.createCell(index).setCellValue(HEADERS.get(index));
                headings.getCell(index).setCellStyle(headerStyle);
            }
            int rowIndex = 5;
            for (Object[] values : rows) {
                Row row = sheet.createRow(rowIndex++);
                for (int index = 0; index < values.length; index++) {
                    if (values[index] instanceof BigDecimal amount) {
                        row.createCell(index).setCellValue(amount.doubleValue());
                        row.getCell(index).setCellStyle(moneyStyle);
                    } else {
                        row.createCell(index).setCellValue(SpreadsheetCells.neutralize(text(values[index])));
                    }
                }
            }
            for (int index = 0; index < HEADERS.size(); index++) sheet.autoSizeColumn(index);
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new RequestAlertException(HttpStatus.INTERNAL_SERVER_ERROR, "Impossibile generare il file XLSX", "finance", "finance.report.generationFailed");
        }
    }

    private static String text(Object value) {
        if (value == null) return "";
        if (value instanceof LocalDate date) return DATE.format(date);
        return value.toString();
    }

    private static String decimal(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    /** A quoted CSV cell: formulas neutralized, quotes doubled, line breaks turned into spaces. */
    static String csvValue(String value) {
        if (value == null) return "";
        String safe = SpreadsheetCells.neutralize(value);
        return '"' + safe.replace("\"", "\"\"").replace("\r", " ").replace("\n", " ") + '"';
    }

    private static String slug(String value) {
        String ascii = Normalizer.normalize(Objects.requireNonNullElse(value, ""), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String slug = ascii.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (slug.length() > 40) slug = slug.substring(0, 40).replaceAll("-$", "");
        return slug.isEmpty() ? "piano" : slug;
    }

    private record Header(String tenant, PlanDTO plan, ZonedDateTime generatedAt, String requestedBy) {
    }

}
