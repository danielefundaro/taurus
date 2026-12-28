package com.fundaro.zodiac.taurus.service.attendance;

import com.fundaro.zodiac.taurus.domain.Instruments;
import com.fundaro.zodiac.taurus.domain.notification.NotificationSeverity;
import com.fundaro.zodiac.taurus.domain.notification.NotificationSource;
import com.fundaro.zodiac.taurus.repository.InstrumentsRepository;
import com.fundaro.zodiac.taurus.security.RoleGroups;
import com.fundaro.zodiac.taurus.security.SecurityUtils;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Coverage;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.EventType;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.GroupBy;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Indicators;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Overview;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.StatisticsRequest;
import com.fundaro.zodiac.taurus.service.export.SpreadsheetCells;
import com.fundaro.zodiac.taurus.service.impl.FinanceReportService.ReportContent;
import com.fundaro.zodiac.taurus.service.impl.NotificationOutboxPublisher;
import com.fundaro.zodiac.taurus.service.notification.NotificationAudience;
import com.fundaro.zodiac.taurus.service.notification.NotificationCommand;
import com.fundaro.zodiac.taurus.service.notification.NotificationEventKey;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The statistics of a period as CSV or XLSX: every row of the grouping, with the counts next to the rates they explain.
 * The header names tenant, period, filters, coverage, date and author. The file carries personal data out of Taurus, so
 * every export tells the administrators.
 */
@Service
public class AttendanceReportService {
    static final String AGGREGATE_TYPE = "ATTENDANCE_STATISTICS";
    /** Shown for a rate without a denominator: a zero would read as a judgement. */
    private static final String NO_RATE = "—";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final List<String> INDICATORS = List.of("Eventi attesi", "Risposte", "Tasso di risposta", "Eventi con registro", "Presenze", "Tasso di presenza",
        "Disponibile, eventi con registro", "Disponibile e assente", "Affidabilità", "Presente senza disponibilità", "Presenze non attese", "Nota");

    private final AttendanceStatisticsService statistics;
    private final InstrumentsRepository instruments;
    private final NotificationOutboxPublisher notifications;

    public AttendanceReportService(AttendanceStatisticsService statistics, InstrumentsRepository instruments, NotificationOutboxPublisher notifications) {
        this.statistics = statistics;
        this.instruments = instruments;
        this.notifications = notifications;
    }

    @Transactional
    public ReportContent export(StatisticsRequest request, Sort sort, String format, AbstractAuthenticationToken token) {
        String wanted = format == null || format.isBlank() ? "csv" : format.trim().toLowerCase(Locale.ROOT);
        if (!wanted.equals("csv") && !wanted.equals("xlsx"))
            throw new RequestAlertException(HttpStatus.BAD_REQUEST, "Unsupported export format", "attendanceStatistics", "calendar.statisticsFormat.invalid");
        Overview data = statistics.report(request, sort);
        List<List<String>> header = header(data, request, token);
        String name = "statistiche-presenze-" + data.from() + "-" + data.to();
        ReportContent content = wanted.equals("csv")
            ? new ReportContent(name + ".csv", "text/csv;charset=UTF-8", csv(header, data))
            : new ReportContent(name + ".xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsx(header, data));
        notifyAdministrators(data, token);
        return content;
    }

    private List<List<String>> header(Overview data, StatisticsRequest request, AbstractAuthenticationToken token) {
        return List.of(
            List.of("Statistiche delle presenze", ""),
            List.of("Tenant", Objects.requireNonNullElse(SecurityUtils.getTenantIdFromAuthentication(token), "")),
            List.of("Periodo", "dal " + DATE.format(data.from()) + " al " + DATE.format(data.to())),
            List.of("Raggruppamento", grouping(data.groupBy())),
            List.of("Filtri", filters(request)),
            List.of("Copertura", coverage(data.coverage())),
            List.of("Generato il", TIMESTAMP.format(ZonedDateTime.now(statistics.zoneId()))),
            List.of("Richiesto da", displayName(token))
        );
    }

    private String filters(StatisticsRequest request) {
        String instrument = request.instrumentId() == null ? null
            : "strumento " + instruments.findByIdAndDeletedFalse(request.instrumentId()).map(Instruments::getName).orElse("non più in catalogo");
        String type = request.eventType() == null || request.eventType().isBlank() ? null
            : "tipo di evento " + label(EventType.valueOf(request.eventType().trim().toUpperCase(Locale.ROOT)));
        String filters = Stream.of(instrument, type).filter(Objects::nonNull).collect(Collectors.joining(", "));
        return filters.isEmpty() ? "nessuno" : filters;
    }

    static String coverage(Coverage coverage) {
        if (coverage.events() == 0) return "Nessun evento concluso nel periodo.";
        if (coverage.unregistered() == 0) return "Tutti gli eventi conclusi hanno le presenze registrate (" + coverage.events() + ").";
        boolean one = coverage.unregistered() == 1;
        return coverage.unregistered() + (one ? " evento su " : " eventi su ") + coverage.events()
            + (one ? " non ha presenze registrate: è escluso dai tassi di presenza." : " non hanno presenze registrate: sono esclusi dai tassi di presenza.");
    }

    private static String grouping(GroupBy group) {
        return switch (group) {
            case MEMBER -> "Socio";
            case INSTRUMENT -> "Strumento";
            case EVENT_TYPE -> "Tipo di evento";
        };
    }

    private static String label(EventType type) {
        return switch (type) {
            case PERFORMANCE -> "Esibizione o concerto";
            case REHEARSAL -> "Prova";
            case OTHER -> "Altro evento";
            case UNSPECIFIED -> "Non indicato";
        };
    }

    private static String label(GroupBy group, com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Row row) {
        return switch (group) {
            case MEMBER -> Objects.requireNonNullElse(row.label(), "");
            case INSTRUMENT -> Objects.requireNonNullElse(row.label(), "Senza strumento");
            case EVENT_TYPE -> label(row.eventType());
        };
    }

    /** The cells after the name, in the order of {@link #INDICATORS}: counts are integers, rates decimals or null, the note is text. */
    private static Object[] cells(Indicators value) {
        return new Object[] {
            value.expected(), value.answers(), rate(value.responseRate()), value.registeredEvents(), value.presences(), rate(value.attendanceRate()), value.available(),
            value.availableAbsent(), rate(value.reliability()), value.presentWithoutAvailability(), value.unexpectedPresences(), value.fewEvents() ? "Dato poco significativo" : ""
        };
    }

    private static Object rate(BigDecimal value) {
        return value == null ? NO_RATE : value;
    }

    private static byte[] csv(List<List<String>> header, Overview data) {
        StringBuilder content = new StringBuilder("\uFEFF");
        for (List<String> line : header) content.append(line.getFirst()).append(';').append(line.getLast().isEmpty() ? "" : SpreadsheetCells.csv(line.getLast())).append('\n');
        content.append('\n').append(Stream.concat(Stream.of(grouping(data.groupBy())), INDICATORS.stream()).map(SpreadsheetCells::csv).collect(Collectors.joining(";"))).append('\n');
        for (var row : data.rows()) {
            content.append(SpreadsheetCells.csv(label(data.groupBy(), row)));
            for (Object cell : cells(row.indicators())) content.append(';').append(switch (cell) {
                case Integer count -> count.toString();
                case BigDecimal rate -> rate.movePointRight(2).setScale(1, RoundingMode.HALF_UP).toPlainString().replace('.', ',') + "%";
                default -> SpreadsheetCells.csv(cell.toString());
            });
            content.append('\n');
        }
        return content.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] xlsx(List<List<String>> header, Overview data) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Font bold = workbook.createFont();
            bold.setBold(true);
            CellStyle title = workbook.createCellStyle();
            title.setFont(bold);
            CellStyle percentage = workbook.createCellStyle();
            percentage.setDataFormat(workbook.createDataFormat().getFormat("0.0%"));

            Sheet sheet = workbook.createSheet("Statistiche presenze");
            int index = 0;
            for (List<String> line : header) {
                Row row = sheet.createRow(index++);
                row.createCell(0).setCellValue(line.getFirst());
                row.getCell(0).setCellStyle(title);
                row.createCell(1).setCellValue(SpreadsheetCells.neutralize(line.getLast()));
            }
            Row headings = sheet.createRow(++index);
            headings.createCell(0).setCellValue(grouping(data.groupBy()));
            for (int column = 0; column < INDICATORS.size(); column++) headings.createCell(column + 1).setCellValue(INDICATORS.get(column));
            headings.forEach(cell -> cell.setCellStyle(title));
            for (var values : data.rows()) {
                Row row = sheet.createRow(++index);
                row.createCell(0).setCellValue(SpreadsheetCells.neutralize(label(data.groupBy(), values)));
                int column = 1;
                for (Object cell : cells(values.indicators())) {
                    switch (cell) {
                        case Integer count -> row.createCell(column).setCellValue(count);
                        case BigDecimal rate -> {
                            row.createCell(column).setCellValue(rate.doubleValue());
                            row.getCell(column).setCellStyle(percentage);
                        }
                        default -> row.createCell(column).setCellValue(cell.toString());
                    }
                    column++;
                }
            }
            sheet.setColumnWidth(0, 32 * 256);
            for (int column = 1; column <= INDICATORS.size(); column++) sheet.setColumnWidth(column, 20 * 256);
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException("Unable to write the attendance statistics", exception);
        }
    }

    private void notifyAdministrators(Overview data, AbstractAuthenticationToken token) {
        String author = displayName(token);
        notifications.enqueue(new NotificationCommand(
            NotificationEventKey.random("calendar", "attendance-statistics", "report-exported"),
            NotificationSource.CALENDAR,
            AGGREGATE_TYPE,
            null,
            "REPORT_EXPORTED",
            "Calendario: statistiche delle presenze esportate",
            "“" + author + "” ha esportato le statistiche dal " + DATE.format(data.from()) + " al " + DATE.format(data.to()) + ".",
            NotificationSeverity.INFO,
            "/calendar/statistics",
            Objects.requireNonNullElse(SecurityUtils.getUserIdFromAuthentication(token), "system"),
            author,
            RoleGroups.TENANT_ADMIN_ROLES.stream().map(NotificationAudience::role).collect(Collectors.toSet()),
            null
        ));
    }

    private static String displayName(AbstractAuthenticationToken token) {
        String name = Stream.of(SecurityUtils.getFirstNameFromAuthentication(token), SecurityUtils.getLastNameFromAuthentication(token))
            .filter(Objects::nonNull).map(String::trim).filter(part -> !part.isEmpty()).collect(Collectors.joining(" "));
        return name.isEmpty() ? "Un utente" : name;
    }
}
