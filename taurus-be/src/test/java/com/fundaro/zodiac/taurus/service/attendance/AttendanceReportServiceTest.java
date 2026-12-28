package com.fundaro.zodiac.taurus.service.attendance;

import com.fundaro.zodiac.taurus.domain.Instruments;
import com.fundaro.zodiac.taurus.repository.InstrumentsRepository;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Coverage;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.EventType;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.GroupBy;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Indicators;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Overview;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Row;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.StatisticsRequest;
import com.fundaro.zodiac.taurus.service.impl.FinanceReportService.ReportContent;
import com.fundaro.zodiac.taurus.service.impl.NotificationOutboxPublisher;
import com.fundaro.zodiac.taurus.service.notification.NotificationAudience;
import com.fundaro.zodiac.taurus.service.notification.NotificationCommand;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Il file esportato: intestazione, copertura, conteggi accanto ai tassi, celle neutralizzate e avviso agli amministratori. */
class AttendanceReportServiceTest {
    private static final StatisticsRequest REQUEST = new StatisticsRequest("2027-01-01", "2027-12-31", "MEMBER", 7L, "rehearsal");

    private final AttendanceStatisticsService statistics = mock(AttendanceStatisticsService.class);
    private final InstrumentsRepository instruments = mock(InstrumentsRepository.class);
    private final NotificationOutboxPublisher notifications = mock(NotificationOutboxPublisher.class);
    private final AttendanceReportService reports = new AttendanceReportService(statistics, instruments, notifications);
    private final JwtAuthenticationToken token = new JwtAuthenticationToken(
        Jwt.withTokenValue("token").header("alg", "none").subject("maria").claim("tenant", "banda").claim("given_name", "Maria").claim("family_name", "Neri").build(),
        List.of(new SimpleGrantedAuthority(AuthoritiesConstants.BOARD)), "maria");

    @BeforeEach
    void prepareTheData() {
        Instruments clarinet = new Instruments();
        clarinet.setName("Clarinetto");
        when(instruments.findByIdAndDeletedFalse(7L)).thenReturn(Optional.of(clarinet));
        when(statistics.zoneId()).thenReturn(ZoneId.of("Europe/Rome"));
        answer(GroupBy.MEMBER, new Coverage(40, 28, 12),
            new Row(1L, "=HYPERLINK(\"http://x\") Bianchi", null, new Indicators(10, 7, rate("0.7"), 6, 4, rate("0.6667"), false, 5, 2, 1, rate("0.6"), 1)),
            new Row(2L, "Carlo Verdi", null, new Indicators(1, 0, rate("0"), 0, 0, null, false, 0, 0, 0, null, 0)));
    }

    @Test
    void writesTheCsvWithTheContextTheCountsAndTheRates() {
        ReportContent report = reports.export(REQUEST, Sort.unsorted(), null, token);

        assertThat(report.fileName()).isEqualTo("statistiche-presenze-2027-01-01-2027-12-31.csv");
        assertThat(report.mimeType()).startsWith("text/csv");
        assertThat(new String(report.bytes(), StandardCharsets.UTF_8)).startsWith("\uFEFFStatistiche delle presenze;")
            .contains("Tenant;\"banda\"", "Periodo;\"dal 01/01/2027 al 31/12/2027\"", "Raggruppamento;\"Socio\"", "Filtri;\"strumento Clarinetto, tipo di evento Prova\"",
                "Copertura;\"12 eventi su 40 non hanno presenze registrate: sono esclusi dai tassi di presenza.\"", "Generato il;", "Richiesto da;\"Maria Neri\"",
                "\"Socio\";\"Eventi attesi\";\"Risposte\";\"Tasso di risposta\"")
            .contains("\"'=HYPERLINK(\"\"http://x\"\") Bianchi\";10;7;70,0%;6;4;66,7%;5;2;60,0%;1;1;\"\"\n")
            .contains("\"Carlo Verdi\";1;0;0,0%;0;0;\"—\";0;0;\"—\";0;0;\"\"\n");
    }

    @Test
    void writesTheXlsxWithNumbersThatCanBeSummed() throws Exception {
        ReportContent report = reports.export(REQUEST, Sort.unsorted(), "XLSX", token);

        assertThat(report.fileName()).endsWith(".xlsx");
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(report.bytes()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertThat(sheet.getRow(5).getCell(1).getStringCellValue()).startsWith("12 eventi su 40");
            assertThat(sheet.getRow(9).getCell(0).getStringCellValue()).isEqualTo("Socio");
            assertThat(sheet.getRow(10).getCell(0).getStringCellValue()).startsWith("'=");
            assertThat(sheet.getRow(10).getCell(1).getNumericCellValue()).isEqualTo(10);
            assertThat(sheet.getRow(10).getCell(3).getNumericCellValue()).isEqualTo(0.7);
            assertThat(sheet.getRow(10).getCell(3).getCellStyle().getDataFormatString()).isEqualTo("0.0%");
            assertThat(sheet.getRow(11).getCell(6).getStringCellValue()).isEqualTo("—");
        }
    }

    @Test
    void namesTheOtherGroupingsInItalian() {
        Indicators few = new Indicators(4, 4, rate("1"), 2, 1, rate("0.5"), true, 0, 0, 1, null, 0);
        answer(GroupBy.INSTRUMENT, new Coverage(1, 0, 1), new Row(7L, "Clarinetto", null, few), new Row(null, null, null, few));
        assertThat(csv(new StatisticsRequest("2027-01-01", "2027-12-31", "INSTRUMENT", 99L, null))).contains("Raggruppamento;\"Strumento\"",
            "Filtri;\"strumento non più in catalogo\"", "1 evento su 1 non ha presenze registrate: è escluso dai tassi di presenza.", "\"Senza strumento\";4;4;100,0%",
            "\"Dato poco significativo\"");

        answer(GroupBy.EVENT_TYPE, new Coverage(3, 3, 0), new Row(null, null, EventType.PERFORMANCE, few), new Row(null, null, EventType.REHEARSAL, few),
            new Row(null, null, EventType.OTHER, few), new Row(null, null, EventType.UNSPECIFIED, few));
        assertThat(csv(new StatisticsRequest("2027-01-01", "2027-12-31", "EVENT_TYPE", null, null))).contains("Raggruppamento;\"Tipo di evento\"", "Filtri;\"nessuno\"",
            "Tutti gli eventi conclusi hanno le presenze registrate (3).", "\"Esibizione o concerto\";", "\"Prova\";", "\"Altro evento\";", "\"Non indicato\";");

        answer(GroupBy.MEMBER, new Coverage(0, 0, 0));
        assertThat(csv(REQUEST)).contains("Nessun evento concluso nel periodo.");
    }

    @Test
    void tellsTheAdministratorsWhoExportedWhat() {
        reports.export(REQUEST, Sort.unsorted(), "csv", token);

        ArgumentCaptor<NotificationCommand> sent = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notifications).enqueue(sent.capture());
        assertThat(sent.getValue()).satisfies(notice -> {
            assertThat(notice.title()).isEqualTo("Calendario: statistiche delle presenze esportate");
            assertThat(notice.message()).isEqualTo("“Maria Neri” ha esportato le statistiche dal 01/01/2027 al 31/12/2027.");
            assertThat(notice.aggregateType()).isEqualTo("ATTENDANCE_STATISTICS");
            assertThat(notice.actorId()).isEqualTo("maria");
            assertThat(notice.audiences()).extracting(NotificationAudience::value).containsExactlyInAnyOrder("ROLE_ADMIN", "ROLE_SUPER_ADMIN");
        });
    }

    @Test
    void refusesOtherFormatsBeforeReadingAnything() {
        assertThatThrownBy(() -> reports.export(REQUEST, Sort.unsorted(), "pdf", token))
            .isInstanceOf(RequestAlertException.class).hasFieldOrPropertyWithValue("errorKey", "calendar.statisticsFormat.invalid");
        verifyNoInteractions(statistics, notifications);
    }

    private String csv(StatisticsRequest request) {
        return new String(reports.export(request, Sort.unsorted(), "csv", token).bytes(), StandardCharsets.UTF_8);
    }

    private void answer(GroupBy group, Coverage coverage, Row... rows) {
        when(statistics.report(any(), any())).thenReturn(new Overview(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31), group, true, coverage,
            new Indicators(0, 0, null, 0, 0, null, false, 0, 0, 0, null, 0), List.of(rows), 0, rows.length, rows.length));
    }

    private static BigDecimal rate(String value) {
        return new BigDecimal(value);
    }
}
