import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, OnDestroy, OnInit } from '@angular/core';
import { DialogService } from 'primeng/dynamicdialog';
import { first, Subscription } from 'rxjs';
import { AttendanceChartComponent } from '../../../components/attendance-chart/attendance-chart.component';
import { AttendancePeriodComponent, attendancePeriod } from '../../../components/attendance-period/attendance-period.component';
import { AttendanceTableComponent } from '../../../components/attendance-table/attendance-table.component';
import { AttendanceMemberDialogComponent, AttendanceMemberDialogData } from '../../../dialogs/attendance-member-dialog/attendance-member-dialog.component';
import { ImportsModule } from '../../../imports';
import {
    ATTENDANCE_EVENT_TYPE_LABELS,
    attendanceCoverageText,
    AttendanceEventType,
    AttendanceFilters,
    AttendanceGroup,
    AttendanceOverview,
    AttendanceQuery,
    AttendanceRow,
    attendanceRowLabel,
    AttendanceUncoveredEvent,
    EnsembleInstrument
} from '../../../module';
import { ApiErrorService, AttendanceStatisticsService, InstrumentsService, withErrorSummary, withHandledErrors, withSilentErrors } from '../../../service';

const FIRST_PAGE: AttendanceQuery = { page: 0, size: 25, sort: 'name,asc' };

/**
 * Le statistiche delle presenze per chi gestisce l'associazione (docs/attendance-statistics-spec.md): risposte, presenze
 * e affidabilità per socio, strumento e tipo di evento, con la copertura dei registri sempre in vista.
 */
@Component({
    selector: 'app-attendance-statistics',
    standalone: true,
    imports: [ImportsModule, AttendancePeriodComponent, AttendanceTableComponent, AttendanceChartComponent],
    templateUrl: './attendance-statistics.component.html',
    styleUrl: './attendance-statistics.component.scss',
    changeDetection: ChangeDetectionStrategy.Eager,
    providers: [DialogService]
})
export class AttendanceStatisticsComponent implements OnInit, OnDestroy {
    protected filters: AttendanceFilters = { ...attendancePeriod('YEAR'), instrumentId: null, eventType: null };
    protected group: AttendanceGroup = 'MEMBER';
    protected query: AttendanceQuery = FIRST_PAGE;
    protected overview?: AttendanceOverview;
    protected loading = false;
    protected loadError?: string;
    protected exporting = false;
    protected instruments: EnsembleInstrument[] = [];
    /** Gli eventi senza registro, letti soltanto quando si apre l'elenco. */
    protected uncovered?: AttendanceUncoveredEvent[];
    protected uncoveredOpen = false;
    protected readonly tabs: readonly AttendanceGroup[] = ['MEMBER', 'INSTRUMENT', 'EVENT_TYPE'];
    protected readonly eventTypes = (Object.keys(ATTENDANCE_EVENT_TYPE_LABELS) as AttendanceEventType[]).map((value) => ({ value, label: ATTENDANCE_EVENT_TYPE_LABELS[value] }));
    private request?: Subscription;
    private uncoveredRequest?: Subscription;

    constructor(
        private readonly statisticsService: AttendanceStatisticsService,
        private readonly instrumentsService: InstrumentsService,
        private readonly apiErrorService: ApiErrorService,
        private readonly dialogService: DialogService
    ) {}

    ngOnInit(): void {
        this.load();
        // Senza l'elenco degli strumenti manca solo il filtro: le statistiche si leggono lo stesso.
        this.instrumentsService
            .ensembleReference(withSilentErrors())
            .pipe(first())
            .subscribe({ next: (instruments) => (this.instruments = instruments), error: () => undefined });
    }

    ngOnDestroy(): void {
        this.request?.unsubscribe();
        this.uncoveredRequest?.unsubscribe();
    }

    protected get coverageText(): string {
        return this.overview ? attendanceCoverageText(this.overview.coverage) : '';
    }

    /** Le righe della scheda aperta: mentre si carica un altro raggruppamento quelle di prima non valgono. */
    protected get rows(): AttendanceRow[] {
        return this.overview?.groupBy === this.group ? this.overview.rows : [];
    }

    protected changeFilters(changes: Partial<AttendanceFilters>): void {
        this.filters = { ...this.filters, ...changes };
        this.query = { ...this.query, page: 0 };
        this.uncovered = undefined;
        if (this.uncoveredOpen) this.loadUncovered();
        this.load();
    }

    protected changeGroup(group: AttendanceGroup): void {
        this.group = group;
        this.query = FIRST_PAGE;
        this.load();
    }

    protected changeQuery(query: AttendanceQuery): void {
        this.query = query;
        this.load();
    }

    /** L'ultima richiesta vince: cambiare filtro mentre si carica annulla quella di prima. */
    protected load(): void {
        this.request?.unsubscribe();
        this.loading = true;
        this.loadError = undefined;
        this.request = this.statisticsService.getOverview(this.filters, this.group, this.query, withHandledErrors(['*'])).subscribe({
            next: (overview) => {
                this.overview = overview;
                this.loading = false;
            },
            error: (error: HttpErrorResponse) => {
                this.overview = undefined;
                this.loading = false;
                this.loadError = this.apiErrorService.resolve(error).detail;
            }
        });
    }

    protected toggleUncovered(): void {
        this.uncoveredOpen = !this.uncoveredOpen;
        if (this.uncoveredOpen && !this.uncovered) this.loadUncovered();
    }

    private loadUncovered(): void {
        this.uncoveredRequest?.unsubscribe();
        this.uncoveredRequest = this.statisticsService.getUncoveredEvents(this.filters, withErrorSummary('Elenco non disponibile')).subscribe({
            next: (events) => (this.uncovered = events),
            error: () => (this.uncoveredOpen = false)
        });
    }

    protected openMember(row: AttendanceRow): void {
        if (!row.id) return;
        this.dialogService.open(AttendanceMemberDialogComponent, {
            inputValues: { userId: row.id, name: attendanceRowLabel(row), filters: this.filters } satisfies AttendanceMemberDialogData,
            closable: false,
            modal: true,
            showHeader: false,
            width: '56rem',
            breakpoints: { '960px': '90vw', '640px': '96vw' }
        });
    }

    /** Il file contiene tutte le righe della scheda aperta, con i filtri e l'ordinamento correnti. */
    protected export(format: 'csv' | 'xlsx'): void {
        const { from, to } = this.filters;
        this.exporting = true;
        this.statisticsService
            .export(this.filters, this.group, this.query.sort, format, withErrorSummary('Esportazione non riuscita'))
            .pipe(first())
            .subscribe({
                next: (blob) => {
                    this.exporting = false;
                    const url = URL.createObjectURL(blob);
                    const anchor = document.createElement('a');
                    anchor.href = url;
                    anchor.download = `statistiche-presenze-${from}-${to}.${format}`;
                    anchor.click();
                    URL.revokeObjectURL(url);
                },
                error: () => (this.exporting = false)
            });
    }
}
