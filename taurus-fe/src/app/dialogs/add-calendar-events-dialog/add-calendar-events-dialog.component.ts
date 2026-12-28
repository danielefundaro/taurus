import { Component, ChangeDetectionStrategy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ButtonModule } from 'primeng/button';
import { DatePickerModule } from 'primeng/datepicker';
import { FluidModule } from 'primeng/fluid';
import { InputNumberModule } from 'primeng/inputnumber';
import { InputTextModule } from 'primeng/inputtext';
import { SelectModule } from 'primeng/select';
import { DynamicDialogConfig, DynamicDialogRef } from 'primeng/dynamicdialog';
import { CalendarEventDialogResult, CalendarEventSeriesPreview, CalendarEventSeriesRequest, CalendarEvents, EnsembleInstrument, RecurrenceEndType, RecurrenceFrequency, RecurrenceWeekDay } from '../../module';
import { CalendarEventSeriesService, TenantFeatureService } from '../../service';
import { first } from 'rxjs';
import { ConvocationEditorComponent } from '../../components/convocation-editor/convocation-editor.component';
import { ConvocationDraft, creationRequest, draftProblem, emptyDraft, MemberOption, StaffingDraftRow, staffingProblem } from '../../components/convocation-editor/convocation-draft';
import { ConvocationReferenceService } from '../../components/convocation-editor/convocation-reference.service';
import { DialogShellComponent } from '../../components/dialog-shell/dialog-shell.component';
import { FormFieldComponent } from '../../components/form-field/form-field.component';
import { StaffingEditorComponent } from '../../components/staffing-editor/staffing-editor.component';

@Component({
    selector: 'app-add-calendar-events-dialog',
    imports: [ButtonModule, InputTextModule, InputNumberModule, SelectModule, DatePickerModule, FluidModule, FormsModule, CommonModule, DialogShellComponent, FormFieldComponent, ConvocationEditorComponent, StaffingEditorComponent],
    changeDetection: ChangeDetectionStrategy.Eager,
    templateUrl: './add-calendar-events-dialog.component.html'
})
export class AddCalendarEventsDialogComponent implements OnInit {
    protected event: CalendarEvents;
    protected recurring = false;
    protected frequency: RecurrenceFrequency = 'WEEKLY';
    protected interval = 1;
    protected weekDays: RecurrenceWeekDay[] = [];
    protected endType: RecurrenceEndType = 'COUNT';
    protected occurrenceCount = 10;
    protected untilDate?: Date;
    protected previewResult?: CalendarEventSeriesPreview;
    protected isPreviewing = false;
    /** Una chiave per dialog: il secondo invio dopo un timeout ritrova la serie invece di crearne un'altra. */
    private readonly idempotencyKey = AddCalendarEventsDialogComponent.newKey();
    protected readonly financeEnabled;
    protected readonly eventConvocationsEnabled;
    /** Gli stessi riquadri del dettaglio: valgono per l'evento o per tutte le occorrenze della serie. */
    protected convocation: ConvocationDraft = emptyDraft();
    protected staffing: StaffingDraftRow[] = [];
    protected instruments: EnsembleInstrument[] = [];
    protected members: MemberOption[] = [];
    protected readonly frequencyOptions: { value: RecurrenceFrequency; label: string }[] = [
        { value: 'DAILY', label: 'Giornaliera' },
        { value: 'WEEKLY', label: 'Settimanale' },
        { value: 'MONTHLY', label: 'Mensile' },
        { value: 'YEARLY', label: 'Annuale' }
    ];
    protected readonly weekDayOptions: { code: RecurrenceWeekDay; label: string }[] = [
        { code: 'MO', label: 'Lun' },
        { code: 'TU', label: 'Mar' },
        { code: 'WE', label: 'Mer' },
        { code: 'TH', label: 'Gio' },
        { code: 'FR', label: 'Ven' },
        { code: 'SA', label: 'Sab' },
        { code: 'SU', label: 'Dom' }
    ];

    constructor(
        private readonly dialogRef: DynamicDialogRef<AddCalendarEventsDialogComponent>,
        private readonly config: DynamicDialogConfig,
        private readonly seriesService: CalendarEventSeriesService,
        tenantFeatureService: TenantFeatureService,
        private readonly convocationReferenceService: ConvocationReferenceService
    ) {
        this.financeEnabled = tenantFeatureService.financeEnabled;
        this.eventConvocationsEnabled = tenantFeatureService.eventConvocationsEnabled;
        this.event = new CalendarEvents();
        if (config.data?.startDate) {
            this.event.startDate = new Date(config.data.startDate);
        }
        this.syncInitialWeekDay();
    }

    ngOnInit(): void {
        if (!this.eventConvocationsEnabled()) return;
        this.convocationReferenceService
            .load()
            .pipe(first())
            .subscribe((reference) => {
                this.instruments = reference.instruments;
                this.members = reference.members;
            });
    }

    protected get convocationInvalid(): boolean {
        return !!draftProblem(this.convocation) || !!staffingProblem(this.staffing);
    }

    protected cancel(): void {
        this.dialogRef.close();
    }

    protected save(): void {
        if (!this.event.name?.trim() || !this.event.startDate || this.recurrenceInvalid || this.convocationInvalid) return;
        if (!this.financeEnabled()) {
            this.event.fee = undefined;
            this.event.costs = [];
        }
        this.event.convocation = this.eventConvocationsEnabled() ? creationRequest(this.convocation, this.staffing) : undefined;
        const result: CalendarEventDialogResult = this.recurring ? { series: this.buildSeriesRequest() } : { event: this.event };
        this.dialogRef.close(result);
    }

    protected onRecurrenceChange(): void {
        this.previewResult = undefined;
        this.syncInitialWeekDay();
    }

    protected onStartDateChange(): void {
        this.previewResult = undefined;
        this.syncInitialWeekDay();
    }

    protected isWeekDaySelected(day: RecurrenceWeekDay): boolean {
        return this.weekDays.includes(day);
    }

    protected toggleWeekDay(day: RecurrenceWeekDay, selected: boolean): void {
        this.weekDays = selected ? [...new Set([...this.weekDays, day])] : this.weekDays.filter((value) => value !== day);
        this.previewResult = undefined;
    }

    protected preview(): void {
        this.isPreviewing = true;
        this.seriesService
            .preview(this.buildSeriesRequest())
            .pipe(first())
            .subscribe({
                next: (result) => {
                    this.previewResult = result;
                    this.isPreviewing = false;
                },
                error: () => (this.isPreviewing = false)
            });
    }

    protected get recurrenceInvalid(): boolean {
        if (!this.recurring) return false;
        if (!this.interval || this.interval < 1) return true;
        if (this.frequency === 'WEEKLY' && this.weekDays.length === 0) return true;
        if (this.endType === 'COUNT') return !this.occurrenceCount || this.occurrenceCount < 1 || this.occurrenceCount > 500;
        return !this.untilDate;
    }

    /**
     * La regola in parole, come la leggerà chi crea la serie: frequenza, giorni e termine.
     */
    protected get recurrenceSummary(): string {
        if (!this.recurring || !this.event.startDate) return '';
        const start = new Date(this.event.startDate);
        const every = this.interval > 1 ? `Ogni ${this.interval} ` : 'Ogni ';
        let rule: string;
        switch (this.frequency) {
            case 'DAILY':
                rule = `${every}${this.interval > 1 ? 'giorni' : 'giorno'}`;
                break;
            case 'WEEKLY': {
                const days = this.weekDayOptions.filter((day) => this.weekDays.includes(day.code)).map((day) => day.label);
                rule = `${every}${this.interval > 1 ? 'settimane' : 'settimana'}${days.length ? ' il ' + days.join(', ') : ''}`;
                break;
            }
            case 'MONTHLY':
                rule = `${every}${this.interval > 1 ? 'mesi' : 'mese'} il giorno ${start.getDate()}`;
                break;
            default:
                rule = `${every}${this.interval > 1 ? 'anni' : 'anno'} il ${start.getDate()} ${AddCalendarEventsDialogComponent.MONTHS[start.getMonth()]}`;
        }
        const end = this.endType === 'COUNT' ? `per ${this.occurrenceCount} ${this.occurrenceCount === 1 ? 'occorrenza' : 'occorrenze'}` : this.untilDate ? `fino al ${this.untilDate.toLocaleDateString('it-IT')}` : '';
        const time = start.toLocaleTimeString('it-IT', { hour: '2-digit', minute: '2-digit' });
        return `${rule}, alle ${time}${end ? ', ' + end : ''}.`;
    }

    /** I mesi che la regola salta perché il giorno scelto non esiste, in parole. */
    protected get skippedMonthsLabel(): string {
        const skipped = this.previewResult?.skippedMonths ?? [];
        if (skipped.length === 0) return '';
        const names = skipped.map((value) => {
            const [year, month] = value.split('-');
            return `${AddCalendarEventsDialogComponent.MONTHS[Number(month) - 1]} ${year}`;
        });
        const day = this.event.startDate ? new Date(this.event.startDate).getDate() : undefined;
        const reason = day ? `perché il giorno ${day} non esiste` : 'perché il giorno scelto non esiste';
        return `${names.length === 1 ? 'Un mese saltato' : `${names.length} mesi saltati`} ${reason}: ${names.join(', ')}.`;
    }

    private buildSeriesRequest(): CalendarEventSeriesRequest {
        return {
            idempotencyKey: this.idempotencyKey,
            template: this.event,
            recurrence: {
                frequency: this.frequency,
                interval: this.interval,
                weekDays: this.frequency === 'WEEKLY' ? this.weekDays : [],
                end: this.endType === 'COUNT' ? { type: 'COUNT', count: this.occurrenceCount } : { type: 'UNTIL', until: this.formatLocalDate(this.untilDate!) }
            }
        };
    }

    private syncInitialWeekDay(): void {
        if (!this.event.startDate || this.frequency !== 'WEEKLY') return;
        const codes: RecurrenceWeekDay[] = ['SU', 'MO', 'TU', 'WE', 'TH', 'FR', 'SA'];
        const startDay = codes[new Date(this.event.startDate).getDay()];
        if (!this.weekDays.includes(startDay)) this.weekDays = [...this.weekDays, startDay];
    }

    private static readonly MONTHS = ['gennaio', 'febbraio', 'marzo', 'aprile', 'maggio', 'giugno', 'luglio', 'agosto', 'settembre', 'ottobre', 'novembre', 'dicembre'];

    /** `randomUUID` manca nei contesti non sicuri e nei test: in quel caso basta una chiave casuale. */
    private static newKey(): string {
        const generator = globalThis.crypto;
        if (generator && typeof generator.randomUUID === 'function') return generator.randomUUID();
        return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}`;
    }

    private formatLocalDate(value: Date): string {
        const year = value.getFullYear();
        const month = String(value.getMonth() + 1).padStart(2, '0');
        const day = String(value.getDate()).padStart(2, '0');
        return `${year}-${month}-${day}`;
    }
}
