import { Component, OnInit, ChangeDetectionStrategy } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { Table } from 'primeng/table';
import { delay, finalize, first } from 'rxjs';
import { RoleEnums, StateEnums, StateLabel, StateLabelsMap } from '../../../constants';
import { DangerZoneOperation } from '../../../components/danger-zone/danger-zone.component';
import { ImportsModule } from '../../../imports';
import { DetailPageBase } from '../../_shared/detail-page.base';
import { focusFragment } from '../../_shared/focus-fragment';
import { CalendarEventSeries, CalendarEventSeriesPreview, CalendarEventSeriesRequest, CalendarEvents, EventConvocation, EventCost, EventPreparationView, FinancialEventSummary, EventPresentUser, RecurrenceWeekDay, Users } from '../../../module';
import { DateConverterPipe } from '../../../pipe';
import {
    CalendarEventSeriesService,
    CalendarEventsService,
    ConfirmService,
    EventConvocationsService,
    EventPreparationService,
    FinanceService,
    KeycloakService,
    TenantFeatureService,
    ToastService,
    UsersService,
    withErrorSummary
} from '../../../service';
import { convocationTag, ConvocationTag } from '../convocation-tag';
import { ConvocationUnit, EventConvocationComponent } from './convocation/event-convocation.component';
import { PreparationConfigurationComponent } from './preparation/preparation-configuration.component';
import { PreparationConfirmationComponent } from './preparation/preparation-confirmation.component';
import { PreparationMaterialsComponent } from './preparation/preparation-materials.component';
import { PreparationProgramComponent } from './preparation/preparation-program.component';
import { PreparationSummaryComponent } from './preparation/preparation-summary.component';

interface UserPresenceRow {
    id: number;
    name: string;
    lastName: string;
    present: boolean;
    arrivalTime?: Date;
    note?: string;
    /** Fra i convocati di un evento con convocazione selettiva. */
    invited: boolean;
}

@Component({
    selector: 'app-calendar-event-detail',
    imports: [ImportsModule, EventConvocationComponent, PreparationSummaryComponent, PreparationConfigurationComponent, PreparationConfirmationComponent, PreparationProgramComponent, PreparationMaterialsComponent],
    templateUrl: './detail.component.html',
    styleUrl: './detail.component.scss',
    changeDetection: ChangeDetectionStrategy.Eager,
    providers: [CalendarEventsService, CalendarEventSeriesService]
})
export class DetailComponent extends DetailPageBase implements OnInit {
    private static readonly PREPARATION_UNIT = 'preparazione';
    private static readonly PROGRAM_UNIT = 'programma';
    private static readonly MATERIALS_UNIT = 'materiali';
    /** The units of the preparation, as the exit guard lists them. */
    protected readonly preparationUnits = { configuration: DetailComponent.PREPARATION_UNIT, program: DetailComponent.PROGRAM_UNIT, materials: DetailComponent.MATERIALS_UNIT };
    protected isSavingPresence = false;

    /** Seconda unità salvabile della pagina, con il proprio pulsante «Salva presenze». */
    get isDirtyPresence(): boolean {
        return this.isUnitDirty(DetailComponent.PRESENCE_UNIT);
    }

    set isDirtyPresence(value: boolean) {
        this.setUnitDirty(DetailComponent.PRESENCE_UNIT, value);
    }

    private static readonly PRESENCE_UNIT = 'presenze';

    protected get dangerZoneOperations(): DangerZoneOperation[] {
        const deleteEvent: DangerZoneOperation = {
            id: 'event',
            title: 'Elimina evento',
            consequence: 'Questo evento e tutti i dati associati verranno eliminati definitivamente.',
            label: 'Elimina evento'
        };

        if (!this.event.seriesId) return [deleteEvent];

        return [
            deleteEvent,
            {
                id: 'series',
                title: 'Elimina serie futura',
                consequence: 'Le occorrenze future verranno eliminate conservando lo storico passato.',
                label: 'Elimina serie futura'
            }
        ];
    }

    protected event: CalendarEvents = new CalendarEvents();
    /** The states an item can take: a fixed list, chosen from a select. */
    protected readonly states: StateLabel[] = StateLabelsMap;
    protected readonly RolesEnum: typeof RoleEnums = RoleEnums;

    protected newCostDescription: string = '';
    protected newCostAmount: number | null = null;
    protected economicSummary?: FinancialEventSummary;
    protected readonly financeEnabled;
    /** The shares of the participants: the button opens the simulation of this event. */
    protected readonly eventPayoutsEnabled;
    protected readonly inventoryEnabled;
    protected readonly eventPreparationEnabled;
    protected readonly webPushRemindersEnabled;
    protected readonly eventConvocationsEnabled;
    /** Convocazione e organico, letti soltanto dai gestori. */
    protected convocation?: EventConvocation;
    protected convocationLoadFailed = false;
    /** Stato e inizio salvati: il modulo può averne di diversi ancora da salvare. */
    protected savedState?: StateEnums;
    protected started = false;
    private convocationFragmentFocused = false;
    protected preparation?: EventPreparationView;
    protected preparationLoadFailed = false;
    /** Text of the polite live region: what the last save or confirmation of the preparation did. */
    protected preparationAnnouncement = '';
    private preparationFragmentFocused = false;

    protected presenceRows: UserPresenceRow[] = [];
    protected currentUserId?: number;
    protected series?: CalendarEventSeries;
    protected seriesUntilDate?: Date;
    protected seriesPreview?: CalendarEventSeriesPreview;
    protected isPreviewingSeries = false;
    protected applyAvailabilityToFuture = false;

    /** Promemoria personale: undefined usa quello dell'evento, 0 lo disattiva. */
    protected personalReminderMinutes?: number;
    protected savingReminder = false;
    private savedPersonalReminderMinutes?: number;
    protected readonly reminderUnit = 'promemoria';
    protected readonly weekDayOptions: { code: RecurrenceWeekDay; label: string }[] = [
        { code: 'MO', label: 'Lun' },
        { code: 'TU', label: 'Mar' },
        { code: 'WE', label: 'Mer' },
        { code: 'TH', label: 'Gio' },
        { code: 'FR', label: 'Ven' },
        { code: 'SA', label: 'Sab' },
        { code: 'SU', label: 'Dom' }
    ];
    protected readonly frequencyOptions = [
        { value: 'DAILY', label: 'Giornaliera' },
        { value: 'WEEKLY', label: 'Settimanale' },
        { value: 'MONTHLY', label: 'Mensile' },
        { value: 'YEARLY', label: 'Annuale' }
    ];

    constructor(
        private readonly calendarEventsService: CalendarEventsService,
        private readonly calendarEventSeriesService: CalendarEventSeriesService,
        private readonly financeService: FinanceService,
        private readonly usersService: UsersService,
        private readonly keycloakService: KeycloakService,
        private readonly toastService: ToastService,
        private readonly activatedRoute: ActivatedRoute,
        private readonly router: Router,
        private readonly confirmService: ConfirmService,
        private readonly eventPreparationService: EventPreparationService,
        private readonly eventConvocationsService: EventConvocationsService,
        private readonly dateConverterPipe: DateConverterPipe,
        tenantFeatureService: TenantFeatureService
    ) {
        super();
        this.financeEnabled = tenantFeatureService.financeEnabled;
        this.eventPayoutsEnabled = tenantFeatureService.eventPayoutsEnabled;
        this.inventoryEnabled = tenantFeatureService.inventoryEnabled;
        this.eventPreparationEnabled = tenantFeatureService.eventPreparationEnabled;
        this.webPushRemindersEnabled = tenantFeatureService.webPushRemindersEnabled;
        this.eventConvocationsEnabled = tenantFeatureService.eventConvocationsEnabled;
    }

    ngOnInit(): void {
        this.activatedRoute.params.pipe(first()).subscribe((params) => {
            this.loadElement(params['id']);
        });
        this.usersService
            .getOwn()
            .pipe(first())
            .subscribe((user) => (this.currentUserId = user.id));
    }

    protected get isAdmin(): boolean {
        return this.keycloakService.isTenantManager;
    }

    protected get isUser(): boolean {
        return this.keycloakService.isUser;
    }

    protected get isArchivist(): boolean {
        return this.keycloakService.currentUserRole === RoleEnums.ARCHIVIST;
    }

    protected get isTreasurer(): boolean {
        return this.keycloakService.currentUserRole === RoleEnums.TREASURER;
    }

    protected get canManageProgram(): boolean {
        return this.isAdmin || this.isArchivist;
    }

    protected get isDirtyPreparation(): boolean {
        return this.isUnitDirty(DetailComponent.PREPARATION_UNIT);
    }
    protected get isDirtyProgram(): boolean {
        return this.isUnitDirty(DetailComponent.PROGRAM_UNIT);
    }
    protected get isDirtyMaterials(): boolean {
        return this.isUnitDirty(DetailComponent.MATERIALS_UNIT);
    }

    protected get currentRole(): RoleEnums {
        return this.keycloakService.currentUserRole;
    }

    /** Members and external users read the personal view: only the parts of their instruments. */
    protected get personalPreparation(): boolean {
        return this.isUser || this.keycloakService.isUserExternal;
    }

    protected get preparationFollowUp(): boolean {
        return this.preparation?.evaluation?.phase === 'FOLLOW_UP';
    }

    /** «Convocato · Clarinetto» o «Non convocato», per chi legge. */
    protected get ownConvocation(): ConvocationTag | undefined {
        return convocationTag(this.event, this.personalPreparation);
    }

    /** Le altre eccezioni della serie: questo evento, se ne è una, riceve comunque la modifica che parte da qui. */
    protected get otherSeriesExceptions(): number {
        return Math.max(0, (this.series?.exceptionCount ?? 0) - (this.event.seriesException ? 1 : 0));
    }

    protected setConvocationUnitDirty(change: { unit: ConvocationUnit; dirty: boolean }): void {
        this.setUnitDirty(change.unit, change.dirty);
    }

    protected onConvocationChanged(convocation: EventConvocation): void {
        this.convocation = convocation;
        this.markInvitees();
        this.refreshEventAudience();
    }

    protected reloadConvocation(): void {
        this.loadConvocation();
        this.refreshEventAudience();
    }

    protected loadConvocation(): void {
        if (!this.isAdmin || !this.eventConvocationsEnabled()) return;
        this.convocationLoadFailed = false;
        this.eventConvocationsService
            .get(this.event.id)
            .pipe(first())
            .subscribe({
                next: (convocation) => {
                    this.convocation = convocation;
                    this.markInvitees();
                    // La dashboard e le notifiche possono aprire uno dei due riquadri, una volta disegnati.
                    if (this.convocationFragmentFocused) return;
                    this.convocationFragmentFocused = true;
                    const fragment = this.activatedRoute.snapshot?.fragment;
                    if (fragment === 'convocation' || fragment === 'staffing') focusFragment(fragment);
                },
                error: () => (this.convocationLoadFailed = true)
            });
    }

    /**
     * La convocazione cambia anche l'evento e la sua serie: l'occorrenza diventa un'eccezione e chi legge può essere
     * fra i convocati. Si aggiornano soltanto questi dati, così il modulo conserva ciò che non è ancora salvato.
     */
    private refreshEventAudience(): void {
        this.calendarEventsService
            .getById(this.event.id)
            .pipe(first())
            .subscribe((saved) => {
                this.event.seriesException = saved.seriesException;
                this.event.convocationMode = saved.convocationMode;
                this.event.expectedToRespond = saved.expectedToRespond;
                this.event.convoked = saved.convoked;
                this.event.convocationInstrumentId = saved.convocationInstrumentId;
                this.event.convocationInstrumentName = saved.convocationInstrumentName;
            });
        if (this.event.seriesId) {
            this.calendarEventSeriesService
                .get(this.event.seriesId)
                .pipe(first())
                .subscribe((saved) => {
                    if (!this.series) return;
                    this.series.entityVersion = saved.entityVersion;
                    this.series.exceptionCount = saved.exceptionCount;
                });
        }
        if (this.eventPreparationEnabled()) this.loadPreparation();
    }

    /** Each area of the preparation is its own unit: the exit guard lists it while it has changes. */
    protected setPreparationUnitDirty(unit: string, dirty: boolean): void {
        this.setUnitDirty(unit, dirty);
    }

    /** A save or a confirmation returns the whole view: every area shows the recalculated state. */
    protected onPreparationChanged(view: EventPreparationView, heading: string, detail: string): void {
        this.preparation = view;
        this.preparationAnnouncement = `${heading}. ${detail}`;
        this.toastService.success(heading, detail);
    }

    /** Another request saved first: the preparation is read again and the units without changes show it at once. */
    protected reloadPreparation(): void {
        this.loadPreparation();
        this.preparationAnnouncement = 'Preparazione ricaricata con i dati aggiornati.';
    }

    protected get recurrenceLabel(): string {
        if (!this.series) return '';
        const labels: Record<string, [string, string]> = {
            DAILY: ['giorno', 'giorni'],
            WEEKLY: ['settimana', 'settimane'],
            MONTHLY: ['mese', 'mesi'],
            YEARLY: ['anno', 'anni']
        };
        const interval = this.series.recurrence.interval;
        const frequencyLabels = labels[this.series.recurrence.frequency];
        const cadence = interval === 1 ? `ogni ${frequencyLabels[0]}` : `ogni ${interval} ${frequencyLabels[1]}`;
        const end = this.series.recurrence.end.type === 'COUNT' ? `${this.series.recurrence.end.count} occorrenze` : `fino al ${this.series.recurrence.end.until}`;
        return `${cadence}, ${end} · ${this.series.timeZone}`;
    }

    protected confirmDelete(): void {
        this.confirmService.confirmDestructive({
            title: this.event.seriesId ? 'Elimina occorrenza' : 'Elimina evento',
            consequence: this.event.seriesId ? 'Soltanto questa occorrenza verrà eliminata; le altre date della serie non saranno modificate.' : 'L’evento verrà eliminato definitivamente.',
            actionLabel: 'Elimina',
            accept: () => {
                this.clearDirtyUnits();
                this.calendarEventsService
                    .delete(this.event.id)
                    .pipe(first())
                    .subscribe({
                        next: () => {
                            this.toastService.success('Evento eliminato', 'L’evento non è più visibile nel calendario.');
                            this.router.navigate(['/calendar']);
                        }
                    });
            }
        });
    }

    protected save(): void {
        this.saving = true;
        this.calendarEventsService
            .update(this.event.id, this.event)
            .pipe(
                delay(1000),
                first(),
                finalize(() => (this.saving = false))
            )
            .subscribe({
                next: (updated: CalendarEvents) => {
                    this.isDirty = false;
                    this.toastService.success('Evento aggiornato', 'Le modifiche sono state salvate.');
                    if (this.isDirtyPresence) {
                        this.toastService.info('Presenze non salvate', 'Le presenze modificate restano da salvare con «Salva presenze».');
                    }
                    this.loadElement(updated.id);
                }
            });
    }

    protected saveSeriesFuture(): void {
        if (!this.series || this.seriesRuleInvalid) return;
        const exceptions = this.series.exceptionCount ?? 0;
        // Le eccezioni non ricevono le modifiche al template: chi salva deve saperlo prima.
        if (exceptions > 0) {
            this.confirmService.confirmReversible({
                title: 'Alcune occorrenze non verranno aggiornate',
                consequence:
                    exceptions === 1
                        ? 'Una occorrenza della serie è segnata come eccezione e resterà come è: le modifiche al template non la toccano.'
                        : `${exceptions} occorrenze della serie sono segnate come eccezioni e resteranno come sono: le modifiche al template non le toccano.`,
                actionLabel: 'Salva comunque',
                accept: () => this.persistSeriesFuture()
            });
            return;
        }
        this.persistSeriesFuture();
    }

    private persistSeriesFuture(): void {
        if (!this.series) return;
        const request = this.buildSeriesRequest();
        this.saving = true;
        this.calendarEventSeriesService
            .update(this.series.id, request)
            .pipe(
                first(),
                finalize(() => (this.saving = false))
            )
            .subscribe({
                next: (updated) => {
                    this.series = updated;
                    this.isDirty = false;
                    this.toastService.success('Serie aggiornata', this.seriesUpdateSummary(updated));
                    this.loadElement(this.event.id);
                }
            });
    }

    /** Che cosa ha fatto il salvataggio della serie, eccezioni e occorrenze passate comprese. */
    private seriesUpdateSummary(updated: CalendarEventSeries): string {
        const parts = [`${updated.updatedCount ?? 0} eventi aggiornati da questa occorrenza in poi`];
        if (updated.createdCount) parts.push(`${updated.createdCount} creati`);
        if (updated.deletedCount) parts.push(`${updated.deletedCount} rimossi`);
        if (updated.keptExceptionCount) parts.push(`${updated.keptExceptionCount} lasciati come eccezioni`);
        if (updated.skippedPastCount) parts.push(`${updated.skippedPastCount} già passati e non riscritti`);
        if (updated.outsideRuleExceptionCount) parts.push(`${updated.outsideRuleExceptionCount} eccezioni restano fuori dalla nuova regola`);

        return `${parts.join(', ')}.`;
    }

    protected onSeriesDefinitionChange(): void {
        this.isDirty = true;
        this.seriesPreview = undefined;
    }

    protected onEventScheduleChange(): void {
        this.isDirty = true;
        this.seriesPreview = undefined;
    }

    protected isSeriesWeekDaySelected(day: RecurrenceWeekDay): boolean {
        return this.series?.recurrence.weekDays.includes(day) ?? false;
    }

    protected toggleSeriesWeekDay(day: RecurrenceWeekDay, selected: boolean): void {
        if (!this.series) return;
        const days = this.series.recurrence.weekDays;
        this.series.recurrence.weekDays = selected ? [...new Set([...days, day])] : days.filter((value) => value !== day);
        this.onSeriesDefinitionChange();
    }

    protected previewSeriesUpdate(): void {
        if (!this.series || this.seriesRuleInvalid) return;
        this.isPreviewingSeries = true;
        this.calendarEventSeriesService
            .preview(this.buildSeriesRequest())
            .pipe(
                first(),
                finalize(() => (this.isPreviewingSeries = false))
            )
            .subscribe({
                next: (result) => (this.seriesPreview = result)
            });
    }

    /** I mesi che la nuova regola salta perché il giorno scelto non esiste, in parole. */
    protected get seriesSkippedMonthsLabel(): string {
        const skipped = this.seriesPreview?.skippedMonths ?? [];
        if (skipped.length === 0) return '';
        const months = ['gennaio', 'febbraio', 'marzo', 'aprile', 'maggio', 'giugno', 'luglio', 'agosto', 'settembre', 'ottobre', 'novembre', 'dicembre'];
        const names = skipped.map((value) => {
            const [year, month] = value.split('-');
            return `${months[Number(month) - 1]} ${year}`;
        });
        const day = this.event.startDate ? new Date(this.event.startDate).getDate() : undefined;
        const reason = day ? `perché il giorno ${day} non esiste` : 'perché il giorno scelto non esiste';
        return `${names.length === 1 ? 'Un mese saltato' : `${names.length} mesi saltati`} ${reason}: ${names.join(', ')}.`;
    }

    protected get seriesRuleInvalid(): boolean {
        if (!this.series) return false;
        const rule = this.series.recurrence;
        if (!this.event.startDate || !rule.interval || rule.interval < 1) return true;
        if (rule.frequency === 'WEEKLY' && rule.weekDays.length === 0) return true;
        if (rule.end.type === 'COUNT') {
            return !rule.end.count || rule.end.count < 1 || rule.end.count > 500;
        }
        return !this.seriesUntilDate;
    }

    protected restoreOccurrence(): void {
        if (!this.event.seriesId) return;
        this.calendarEventSeriesService
            .restoreOccurrence(this.event.seriesId, this.event.id)
            .pipe(first())
            .subscribe({
                next: (updated) => {
                    this.series = updated;
                    this.toastService.success('Occorrenza ripristinata', 'Sono stati applicati i valori della serie.');
                    this.loadElement(this.event.id);
                }
            });
    }

    protected confirmDeleteSeries(): void {
        if (!this.event.seriesId) return;
        this.confirmService.confirmDestructive({
            title: 'Elimina eventi futuri',
            consequence: 'Tutte le occorrenze future della serie verranno eliminate; gli eventi passati resteranno nello storico.',
            actionLabel: 'Elimina eventi futuri',
            accept: () =>
                this.calendarEventSeriesService
                    .deleteFuture(this.event.seriesId!)
                    .pipe(first())
                    .subscribe({
                        next: (result) => {
                            this.isDirty = false;
                            this.toastService.success('Eventi futuri eliminati', `${result.deletedCount ?? 0} eventi non sono più visibili.`);
                            this.router.navigate(['/calendar']);
                        }
                    })
        });
    }

    protected get currentUserAvailability(): boolean | null {
        const id = this.currentUserId;
        if (!id) return null;
        if (this.event.availableUsers?.some((u) => u.index === id)) return true;
        if (this.event.unavailableUsers?.some((u) => u.index === id)) return false;
        return null;
    }

    protected get reminderDirty(): boolean {
        return (this.personalReminderMinutes ?? null) !== (this.savedPersonalReminderMinutes ?? null);
    }

    protected onReminderChange(): void {
        this.setUnitDirty(this.reminderUnit, this.reminderDirty);
    }

    protected clearPersonalReminder(): void {
        this.personalReminderMinutes = undefined;
        this.onReminderChange();
    }

    protected saveReminder(): void {
        if (!this.event?.id) return;
        this.savingReminder = true;
        this.calendarEventsService
            .setReminder(this.event.id, this.personalReminderMinutes, withErrorSummary('Salvataggio non riuscito'))
            .pipe(first())
            .subscribe({
                next: () => {
                    this.savedPersonalReminderMinutes = this.personalReminderMinutes;
                    this.savingReminder = false;
                    this.setUnitDirty(this.reminderUnit, false);
                    this.toastService.success('Promemoria aggiornato', this.personalReminderMinutes === 0 ? 'Non riceverai promemoria per questo evento.' : 'Il promemoria vale solo per te.');
                },
                error: () => (this.savingReminder = false)
            });
    }

    private loadPersonalReminder(): void {
        if (!this.event?.id || this.currentUserAvailability !== true) {
            this.personalReminderMinutes = undefined;
            this.savedPersonalReminderMinutes = undefined;
            this.setUnitDirty(this.reminderUnit, false);
            return;
        }
        this.calendarEventsService
            .getReminder(this.event.id)
            .pipe(first())
            .subscribe({
                next: (minutes) => {
                    this.personalReminderMinutes = minutes ?? undefined;
                    this.savedPersonalReminderMinutes = this.personalReminderMinutes;
                    this.setUnitDirty(this.reminderUnit, false);
                },
                error: () => undefined
            });
    }

    protected setAvailability(available: boolean): void {
        if (this.applyAvailabilityToFuture && this.event.seriesId) {
            this.confirmService.confirmReversible({
                title: available ? 'Conferma la disponibilità sulla serie' : 'Registra la non disponibilità sulla serie',
                consequence: `${this.futureOccurrencesLabel()} e le risposte già date verranno sovrascritte.`,
                actionLabel: 'Applica alla serie',
                accept: () => this.applySeriesAvailability(available)
            });
            return;
        }
        this.calendarEventsService
            .setAvailability(this.event.id, available)
            .pipe(delay(500), first())
            .subscribe({
                next: (updated: CalendarEvents) => {
                    const msg = available ? 'Disponibilità confermata' : 'Non disponibile registrato';
                    this.toastService.success('Disponibilità aggiornata', msg);
                    this.updateEventDates(updated);
                    this.loadPersonalReminder();
                    this.loadConvocation();
                    if (this.eventPreparationEnabled()) this.loadPreparation();
                }
            });
    }

    /** Applica la risposta a tutte le occorrenze future della serie. */
    private applySeriesAvailability(available: boolean): void {
        if (!this.event.seriesId) return;
        this.calendarEventsService
            .setSeriesAvailability(this.event.seriesId, available)
            .pipe(first())
            .subscribe({
                next: (result) => {
                    const msg = available ? 'Disponibilità confermata' : 'Non disponibilità registrata';
                    this.toastService.success('Disponibilità aggiornata', `${msg} per ${result.affectedOccurrences} eventi futuri.`);
                    this.loadElement(this.event.id);
                }
            });
    }

    /** Azzera la risposta su tutte le occorrenze future della serie. */
    private cancelSeriesAvailability(): void {
        if (!this.event.seriesId) return;
        this.calendarEventsService
            .cancelSeriesAvailability(this.event.seriesId)
            .pipe(first())
            .subscribe({
                next: (result) => {
                    this.toastService.success('Disponibilità annullata', `La risposta è stata rimossa per ${result.affectedOccurrences} eventi futuri.`);
                    this.loadElement(this.event.id);
                }
            });
    }

    /**
     * Quante occorrenze toccherà l'operazione. Il numero esatto lo conosce il backend, che conta le
     * sole future: qui si dice il limite superiore noto, per non promettere un numero sbagliato.
     */
    private futureOccurrencesLabel(): string {
        const total = this.series?.occurrenceCount;

        return total ? `La risposta verrà applicata alle occorrenze future della serie, fino a ${total}` : 'La risposta verrà applicata a tutte le occorrenze future della serie';
    }

    protected loadPreparation(): void {
        this.preparationLoadFailed = false;
        this.eventPreparationService
            .get(this.event.id, this.keycloakService.currentUserRole)
            .pipe(first())
            .subscribe({
                next: (view) => {
                    this.preparation = view;
                    // A link from a notification or the dashboard opens a section of the preparation, once drawn.
                    if (this.preparationFragmentFocused) return;
                    this.preparationFragmentFocused = true;
                    focusFragment(this.activatedRoute.snapshot.fragment);
                },
                error: () => (this.preparationLoadFailed = true)
            });
    }

    protected cancelAvailability(): void {
        if (this.applyAvailabilityToFuture && this.event.seriesId) {
            this.confirmService.confirmReversible({
                title: 'Annulla la risposta sulla serie',
                consequence: `${this.futureOccurrencesLabel()}: le risposte già date verranno rimosse.`,
                actionLabel: 'Annulla sulla serie',
                accept: () => this.cancelSeriesAvailability()
            });
            return;
        }
        this.calendarEventsService
            .cancelAvailability(this.event.id)
            .pipe(delay(500), first())
            .subscribe({
                next: (updated: CalendarEvents) => {
                    this.toastService.success('Disponibilità annullata', 'La risposta per questo evento è stata rimossa.');
                    this.updateEventDates(updated);
                    this.loadPersonalReminder();
                    this.loadConvocation();
                    if (this.eventPreparationEnabled()) this.loadPreparation();
                }
            });
    }

    protected onPresenceToggle(row: UserPresenceRow): void {
        if (row.present && !row.arrivalTime) {
            row.arrivalTime = new Date();
        }
        this.isDirtyPresence = true;
    }

    protected savePresentUsers(): void {
        const presentUsers: EventPresentUser[] = this.presenceRows
            .filter((r) => r.present)
            .map((r) => {
                const entry = new EventPresentUser();
                entry.index = r.id;
                entry.name = r.name;
                entry.lastName = r.lastName;
                entry.arrivalTime = r.arrivalTime;
                entry.note = r.note;
                return entry;
            });

        this.isSavingPresence = true;
        this.calendarEventsService
            .setPresentUsers(this.event.id, presentUsers)
            .pipe(
                first(),
                finalize(() => (this.isSavingPresence = false))
            )
            .subscribe({
                next: (updated: CalendarEvents) => {
                    this.isDirtyPresence = false;
                    this.toastService.success('Presenze salvate', 'L’elenco dei partecipanti è stato aggiornato.');
                    this.updateEventDates(updated);
                    this.loadConvocation();
                }
            });
    }

    protected onGlobalFilter(table: Table, event: Event): void {
        table.filterGlobal((event.target as HTMLInputElement).value, 'contains');
    }

    protected addCost(): void {
        if (!this.newCostDescription) return;
        this.event.costs ??= [];
        const cost = new EventCost();
        cost.description = this.newCostDescription;
        cost.amount = this.newCostAmount ?? undefined;
        this.event.costs.push(cost);
        this.isDirty = true;
        this.newCostDescription = '';
        this.newCostAmount = null;
    }

    protected confirmRemoveCost(index: number): void {
        this.confirmService.confirmDestructive({
            title: 'Rimuovi costo',
            consequence: 'Il costo verrà rimosso dall’evento.',
            actionLabel: 'Rimuovi',
            accept: () => this.removeCost(index)
        });
    }

    protected removeCost(index: number): void {
        this.event.costs?.splice(index, 1);
        this.isDirty = true;
    }

    protected get totalCosts(): number {
        return (this.event.costs ?? []).reduce((sum, c) => sum + (c.amount ?? 0), 0);
    }

    private updateEventDates(updated: CalendarEvents): void {
        this.event = updated;
        this.event.startDate = this.dateConverterPipe.transform(this.event.startDate);
        this.event.endDate = this.dateConverterPipe.transform(this.event.endDate);
        this.rememberSavedEvent();
        if (this.isAdmin) {
            this.buildPresenceRows();
        }
    }

    private rememberSavedEvent(): void {
        this.savedState = this.event.state;
        this.started = !!this.event.startDate && new Date(this.event.startDate).getTime() <= Date.now();
    }

    private loadElement(id: number | string): void {
        this.loading = true;
        if (this.isTreasurer) {
            this.loadTreasurerElement(Number(id));
            return;
        }
        this.calendarEventsService
            .getById(Number(id))
            .pipe(
                first(),
                finalize(() => (this.loading = false))
            )
            .subscribe({
                next: (ev: CalendarEvents) => {
                    this.event = ev;
                    this.isDirty = false;
                    this.event.startDate = this.dateConverterPipe.transform(this.event.startDate);
                    this.event.endDate = this.dateConverterPipe.transform(this.event.endDate);
                    this.rememberSavedEvent();
                    this.loadPersonalReminder();
                    this.loadConvocation();
                    if (this.eventPreparationEnabled()) this.loadPreparation();
                    if (this.event.seriesId && this.isAdmin) {
                        this.loadSeries(this.event.seriesId);
                    } else {
                        this.series = undefined;
                    }
                    if (this.isAdmin) {
                        this.loadAllUsers();
                    }
                    if (this.isAdmin && this.financeEnabled()) {
                        this.financeService
                            .getEvent(this.event.id)
                            .pipe(first())
                            .subscribe((summary) => (this.economicSummary = summary));
                    }
                }
            });
    }

    private loadTreasurerElement(id: number): void {
        this.financeService
            .getEvent(id)
            .pipe(
                first(),
                finalize(() => (this.loading = false))
            )
            .subscribe((summary) => {
                const event = new CalendarEvents();
                event.id = summary.eventId;
                event.name = summary.eventName;
                event.fee = summary.expectedFee;
                event.costs = summary.expectedCostItems.map((cost) => ({ ...cost }) as EventCost);
                this.event = event;
                this.economicSummary = summary;
                this.isDirty = false;
                if (this.eventPreparationEnabled()) this.loadPreparation();
            });
    }

    private loadSeries(seriesId: number): void {
        this.calendarEventSeriesService
            .get(seriesId)
            .pipe(first())
            .subscribe({
                next: (series) => {
                    series.template.startDate = this.dateConverterPipe.transform(series.template.startDate);
                    series.template.endDate = this.dateConverterPipe.transform(series.template.endDate);
                    this.series = series;
                    this.seriesUntilDate = series.recurrence.end.until ? new Date(`${series.recurrence.end.until}T00:00:00`) : undefined;
                    this.seriesPreview = undefined;
                }
            });
    }

    private buildSeriesRequest(): CalendarEventSeriesRequest {
        const series = this.series!;
        const propagatedDates = this.propagatedSeriesDates(series);
        const recurrence = {
            ...series.recurrence,
            weekDays: series.recurrence.frequency === 'WEEKLY' ? series.recurrence.weekDays : [],
            end: series.recurrence.end.type === 'COUNT' ? { type: 'COUNT' as const, count: series.recurrence.end.count } : { type: 'UNTIL' as const, until: this.formatLocalDate(this.seriesUntilDate!) }
        };
        return {
            entityVersion: series.entityVersion,
            sourceOccurrenceId: this.event.id,
            template: {
                ...series.template,
                name: this.event.name,
                description: this.event.description,
                state: this.event.state,
                startDate: propagatedDates.startDate,
                endDate: propagatedDates.endDate,
                location: this.event.location,
                fee: this.event.fee,
                reminderMinutes: this.event.reminderMinutes,
                costs: this.event.costs
            } as CalendarEvents,
            recurrence
        };
    }

    private propagatedSeriesDates(series: CalendarEventSeries): { startDate?: Date; endDate?: Date } {
        if (!this.event.startDate) return {};

        const eventStart = new Date(this.event.startDate);
        const originalOccurrenceStart = this.event.originalStartDate ? new Date(this.event.originalStartDate) : undefined;
        const seriesStart = series.template.startDate ? new Date(series.template.startDate) : undefined;

        if (!originalOccurrenceStart || !seriesStart) {
            return { startDate: eventStart, endDate: this.event.endDate };
        }

        const occurrenceShift = eventStart.getTime() - originalOccurrenceStart.getTime();
        const propagatedStart = new Date(seriesStart.getTime() + occurrenceShift);
        const duration = this.event.endDate ? new Date(this.event.endDate).getTime() - eventStart.getTime() : undefined;

        return {
            startDate: propagatedStart,
            endDate: duration === undefined ? undefined : new Date(propagatedStart.getTime() + duration)
        };
    }

    private formatLocalDate(value: Date): string {
        const year = value.getFullYear();
        const month = String(value.getMonth() + 1).padStart(2, '0');
        const day = String(value.getDate()).padStart(2, '0');
        return `${year}-${month}-${day}`;
    }

    private loadAllUsers(): void {
        this.usersService
            .getAll({ size: 1000, sort: ['name,asc'] } as any)
            .pipe(first())
            .subscribe({
                next: (page) => {
                    this.buildPresenceRows(page.content ?? []);
                }
            });
    }

    /**
     * Ricostruisce le righe dalle presenze del server. Non tocca nulla finché
     * la sezione presenze ha modifiche non salvate: un ricaricamento causato
     * da un'altra unità non può scartare le presenze in corso di modifica.
     */
    private buildPresenceRows(users?: Users[]): void {
        if (this.isDirtyPresence) return;

        const source =
            users ??
            this.presenceRows.map(
                (r) =>
                    ({
                        id: r.id,
                        name: r.name,
                        lastName: r.lastName
                    }) as any
            );

        this.presenceRows = source.map((u: Users) => {
            const existing = this.event.presentUsers?.find((p) => p.index === u.id);
            return {
                id: u.id,
                name: u.name ?? '',
                lastName: u.lastName ?? '',
                present: !!existing,
                arrivalTime: existing?.arrivalTime ? this.dateConverterPipe.transform(existing.arrivalTime as any) : undefined,
                note: existing?.note,
                invited: false
            } as UserPresenceRow;
        });
        this.markInvitees();
    }

    protected get selectiveConvocation(): boolean {
        return this.convocation?.mode === 'SELECTED';
    }

    /** I convocati vengono per primi; l'ordine non cambia mentre qualcuno sta registrando le presenze. */
    private markInvitees(): void {
        const invited = new Set(this.selectiveConvocation ? this.convocation!.invitees.map((invitee) => invitee.userId) : []);
        this.presenceRows.forEach((row) => (row.invited = invited.has(row.id)));
        if (this.isDirtyPresence) return;
        this.presenceRows = [...this.presenceRows.filter((row) => row.invited), ...this.presenceRows.filter((row) => !row.invited)];
    }
}
