import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, EventEmitter, Input, OnChanges, OnInit, Output, SimpleChanges } from '@angular/core';
import { finalize, first, Observable } from 'rxjs';
import { ConvocationEditorComponent } from '../../../../components/convocation-editor/convocation-editor.component';
import { ConvocationDraft, draftOf, draftProblem, emptyDraft, MemberOption, personName, rulesOf, StaffingDraftRow, staffingDraft, staffingOf, staffingProblem, staffingSummary } from '../../../../components/convocation-editor/convocation-draft';
import { ConvocationReferenceService } from '../../../../components/convocation-editor/convocation-reference.service';
import { StaffingEditorComponent } from '../../../../components/staffing-editor/staffing-editor.component';
import { StateEnums } from '../../../../constants';
import { ImportsModule } from '../../../../imports';
import { ConvocationInvitee, ConvocationPerson, ConvocationRequest, EnsembleInstrument, EventConvocation, SeriesConvocation } from '../../../../module';
import { ConfirmService, EventConvocationsService, ToastService, withHandledErrors } from '../../../../service';

/** Le due unità salvabili dei riquadri, con il nome che mostra l'avviso di uscita. */
export type ConvocationUnit = 'convocazione' | 'organico';

const VERSION_CONFLICT = ['calendar.convocation.versionConflict'] as const;

/**
 * Convocazione e organico richiesto di un evento, per i gestori. I due riquadri si salvano per conto proprio e
 * ciascuno ricorda la versione su cui è iniziata la modifica: se un'altra persona ha cambiato gli stessi dati, il
 * server respinge il salvataggio e la pagina propone di ricaricare.
 */
@Component({
    selector: 'app-event-convocation',
    imports: [ImportsModule, ConvocationEditorComponent, StaffingEditorComponent],
    changeDetection: ChangeDetectionStrategy.Eager,
    templateUrl: './event-convocation.component.html',
    // L'ultima sezione perde il proprio margine perché chiude l'host: il ritmo con la sezione seguente sta qui.
    host: { class: 'block mb-8' }
})
export class EventConvocationComponent implements OnInit, OnChanges {
    @Input({ required: true }) eventId!: number;
    @Input({ required: true }) convocation!: EventConvocation;
    /** Lo stato salvato dell'evento, non quello ancora da salvare nel modulo. */
    @Input() state?: StateEnums;
    /** L'evento è cominciato: l'elenco dei convocati mostra anche le presenze. */
    @Input() started = false;
    @Input() seriesId?: number;
    /** Le altre eccezioni della serie, che non ricevono le modifiche. */
    @Input() otherExceptions = 0;
    /** La convocazione dopo un comando di questi riquadri. */
    @Output() readonly changed = new EventEmitter<EventConvocation>();
    /** Serve una nuova lettura: dopo una modifica della serie o un conflitto. */
    @Output() readonly reload = new EventEmitter<void>();
    @Output() readonly dirtyChange = new EventEmitter<{ unit: ConvocationUnit; dirty: boolean }>();

    protected draft: ConvocationDraft = emptyDraft();
    protected staffing: StaffingDraftRow[] = [];
    protected criteriaDirty = false;
    protected staffingDirty = false;
    /** Il comando in corso, per mostrare l'attesa sul suo pulsante. */
    protected running?: string;
    protected instruments: EnsembleInstrument[] = [];
    protected members: MemberOption[] = [];
    protected announcement = '';
    protected readonly personName = personName;

    private criteriaVersion = 0;
    private staffingVersion = 0;
    private savedCriteria = '';
    private savedStaffing = '';
    private seriesConvocation?: SeriesConvocation;
    private published?: EventConvocation;

    constructor(
        private readonly convocationsService: EventConvocationsService,
        private readonly referenceService: ConvocationReferenceService,
        private readonly confirmService: ConfirmService,
        private readonly toastService: ToastService
    ) {}

    ngOnInit(): void {
        this.referenceService
            .load()
            .pipe(first())
            .subscribe((reference) => {
                this.instruments = reference.instruments;
                this.members = reference.members;
            });
    }

    ngOnChanges(changes: SimpleChanges): void {
        // La pagina restituisce la convocazione appena salvata da qui: non c'è altro da leggere.
        if (changes['convocation'] && this.convocation === this.published) return;
        if (changes['convocation']) this.accept(this.convocation);
        if (this.seriesId && (changes['convocation'] || changes['seriesId'])) this.loadSeries(this.seriesId);
    }

    /**
     * Mostra i dati letti senza scartare una modifica in corso. La versione avanza soltanto se i dati che si stanno
     * modificando sono ancora quelli di partenza: altrimenti il salvataggio deve incontrare il conflitto.
     */
    private accept(view: EventConvocation): void {
        const draft = draftOf(view.mode, view.rules);
        const criteria = JSON.stringify(draft);
        if (!this.criteriaDirty || criteria === this.savedCriteria) {
            this.criteriaVersion = view.version;
            this.savedCriteria = criteria;
        }
        if (!this.criteriaDirty) this.draft = draft;

        const rows = staffingDraft(view.staffing);
        const staffing = JSON.stringify(staffingOf(rows));
        if (!this.staffingDirty || staffing === this.savedStaffing) {
            this.staffingVersion = view.version;
            this.savedStaffing = staffing;
        }
        if (!this.staffingDirty) this.staffing = rows;
    }

    private loadSeries(seriesId: number): void {
        this.convocationsService
            .getSeries(seriesId)
            .pipe(first())
            .subscribe((series) => (this.seriesConvocation = series));
    }

    // ---- Presentazione ---------------------------------------------------------------------------------------------

    protected get selective(): boolean {
        return this.convocation.mode === 'SELECTED';
    }

    protected get criteriaProblem(): string | undefined {
        return draftProblem(this.draft);
    }

    protected get staffingInvalid(): boolean {
        return !!staffingProblem(this.staffing);
    }

    protected get canSaveSeries(): boolean {
        return !!this.seriesConvocation && !this.running;
    }

    protected get inviteesLabel(): string {
        const invitees = this.convocation.invitees;
        const count = (answer: ConvocationInvitee['answer']) => invitees.filter((invitee) => (invitee.answer ?? null) === answer).length;
        const people = invitees.length === 1 ? '1 convocato' : `${invitees.length} convocati`;
        const available = count('AVAILABLE');
        const unavailable = count('UNAVAILABLE');
        return `${people}: ${available} ${available === 1 ? 'disponibile' : 'disponibili'}, ${unavailable} non ${unavailable === 1 ? 'disponibile' : 'disponibili'}, ${count(null)} senza risposta.`;
    }

    /** «2 soci corrispondono ai criteri ma non sono convocati», con i nomi. */
    protected get mismatch(): string {
        const parts: string[] = [];
        const entering = this.convocation.matchingNotInvited;
        const leaving = this.convocation.invitedNotMatching;
        if (entering.length) parts.push(`${entering.length === 1 ? '1 persona corrisponde ai criteri ma non è convocata' : `${entering.length} persone corrispondono ai criteri ma non sono convocate`}: ${this.names(entering)}.`);
        if (leaving.length) parts.push(`${leaving.length === 1 ? '1 persona è convocata ma non corrisponde più ai criteri' : `${leaving.length} persone sono convocate ma non corrispondono più ai criteri`}: ${this.names(leaving)}.`);
        return parts.join(' ');
    }

    private names(people: ConvocationPerson[]): string {
        const shown = people.slice(0, 5).map(personName).join(', ');
        return people.length > 5 ? `${shown} e altre ${people.length - 5}` : shown;
    }

    protected get staffingState(): string {
        return staffingSummary(this.convocation.staffing);
    }

    protected get staffingComplete(): boolean {
        return this.staffingState === 'Organico completo';
    }

    protected answerLabel(invitee: ConvocationInvitee): string {
        return invitee.answer === 'AVAILABLE' ? 'Disponibile' : invitee.answer === 'UNAVAILABLE' ? 'Non disponibile' : 'Senza risposta';
    }

    protected answerSeverity(invitee: ConvocationInvitee): 'success' | 'danger' | 'secondary' {
        return invitee.answer === 'AVAILABLE' ? 'success' : invitee.answer === 'UNAVAILABLE' ? 'danger' : 'secondary';
    }

    // ---- Modifiche -------------------------------------------------------------------------------------------------

    protected changeDraft(draft: ConvocationDraft): void {
        this.draft = draft;
        this.setDirty('convocazione', true);
    }

    protected changeStaffing(rows: StaffingDraftRow[]): void {
        this.staffing = rows;
        this.setDirty('organico', true);
    }

    /** Riporta il riquadro ai dati salvati. */
    protected discard(unit: ConvocationUnit): void {
        this.setDirty(unit, false);
        this.accept(this.convocation);
    }

    protected saveCriteria(): void {
        if (this.criteriaProblem) return;
        this.save('convocazione', { version: this.criteriaVersion, mode: this.draft.mode, rules: rulesOf(this.draft) });
    }

    protected saveStaffing(): void {
        if (this.staffingInvalid) return;
        this.save('organico', { version: this.staffingVersion, mode: this.convocation.mode, staffing: staffingOf(this.staffing) });
    }

    private save(unit: ConvocationUnit, request: ConvocationRequest): void {
        this.run(unit, this.convocationsService.replace(this.eventId, request, withHandledErrors(VERSION_CONFLICT)), {
            next: (view) => {
                this.setDirty(unit, false);
                this.publish(view, unit === 'organico' ? 'Organico salvato' : 'Convocazione salvata', unit === 'organico' ? staffingSummary(view.staffing) + '.' : this.savedDetail(view));
            },
            error: (error) => this.onConflict(error, unit)
        });
    }

    private savedDetail(view: EventConvocation): string {
        if (view.mode === 'ALL') return 'L’evento si rivolge a tutta l’associazione.';
        return view.invitees.length === 1 ? '1 persona convocata.' : `${view.invitees.length} persone convocate.`;
    }

    /** Estende le modifiche del riquadro alla serie da questo evento in poi; le eccezioni restano come sono. */
    protected saveSeries(unit: ConvocationUnit): void {
        if (!this.seriesId || !this.seriesConvocation || (unit === 'convocazione' ? !!this.criteriaProblem : this.staffingInvalid)) return;
        if (this.otherExceptions > 0) {
            this.confirmService.confirmReversible({
                title: 'Alcune occorrenze non verranno aggiornate',
                consequence:
                    this.otherExceptions === 1
                        ? 'Una occorrenza della serie è segnata come eccezione e conserverà la propria convocazione e il proprio organico.'
                        : `${this.otherExceptions} occorrenze della serie sono segnate come eccezioni e conserveranno la propria convocazione e il proprio organico.`,
                actionLabel: 'Salva comunque',
                accept: () => this.persistSeries(unit)
            });
            return;
        }
        this.persistSeries(unit);
    }

    /** La serie riceve la convocazione vista su questo evento: il riquadro modificato e, dell'altro, i dati salvati. */
    private persistSeries(unit: ConvocationUnit): void {
        const criteria = unit === 'convocazione' ? this.draft : draftOf(this.convocation.mode, this.convocation.rules);
        const staffing = unit === 'organico' ? this.staffing : staffingDraft(this.convocation.staffing);
        const request = { version: this.seriesConvocation!.version, mode: criteria.mode, rules: rulesOf(criteria), staffing: staffingOf(staffing), sourceOccurrenceId: this.eventId };
        this.run(`serie-${unit}`, this.convocationsService.replaceSeries(this.seriesId!, request, withHandledErrors(VERSION_CONFLICT)), {
            next: (series) => {
                this.seriesConvocation = series;
                this.setDirty(unit, false);
                this.announce('Serie aggiornata', this.seriesDetail(series));
                this.reload.emit();
            },
            error: (error) => this.onConflict(error, unit)
        });
    }

    private seriesDetail(series: SeriesConvocation): string {
        const updated = series.updatedCount ?? 0;
        const kept = series.keptExceptionCount ?? 0;
        const parts = [updated === 1 ? '1 evento aggiornato' : `${updated} eventi aggiornati`];
        if (kept) parts.push(kept === 1 ? '1 lasciato come eccezione' : `${kept} lasciati come eccezioni`);
        return `${parts.join(', ')}.`;
    }

    protected refresh(): void {
        this.run('refresh', this.convocationsService.refresh(this.eventId), { next: (view) => this.publish(view, 'Convocati aggiornati', this.savedDetail(view)) });
    }

    protected invite(person: ConvocationPerson): void {
        this.run(`invite-${person.userId}`, this.convocationsService.invite(this.eventId, person.userId), { next: (view) => this.publish(view, 'Persona convocata', `${personName(person)} ha ricevuto la convocazione.`) });
    }

    /** `null` restituisce la scelta ai criteri. */
    protected changeInstrument(invitee: ConvocationInvitee, instrumentId: number | null): void {
        if (instrumentId !== null && instrumentId === invitee.instrumentId) return;
        this.run(`instrument-${invitee.userId}`, this.convocationsService.changeInstrument(this.eventId, invitee.userId, instrumentId), {
            next: (view) => {
                const changed = view.invitees.find((value) => value.userId === invitee.userId);
                this.publish(view, 'Strumento aggiornato', `${personName(invitee)}: ${changed?.instrumentName ?? 'nessuno strumento'}.`);
            },
            // La riga mostra la scelta respinta: la si ridisegna dai dati salvati.
            error: () => (this.convocation = { ...this.convocation, invitees: this.convocation.invitees.map((value) => ({ ...value })) })
        });
    }

    private run<T>(command: string, request: Observable<T>, handlers: { next: (value: T) => void; error?: (error: unknown) => void }): void {
        if (this.running) return;
        this.running = command;
        request
            .pipe(
                first(),
                finalize(() => (this.running = undefined))
            )
            .subscribe({ next: handlers.next, error: (error: unknown) => handlers.error?.(error) });
    }

    private publish(view: EventConvocation, heading: string, detail: string): void {
        this.convocation = view;
        this.published = view;
        this.accept(view);
        this.announce(heading, detail);
        this.changed.emit(view);
    }

    private announce(heading: string, detail: string): void {
        this.announcement = `${heading}. ${detail}`;
        this.toastService.success(heading, detail);
    }

    private onConflict(error: unknown, unit: ConvocationUnit): void {
        if (!(error instanceof HttpErrorResponse) || error.status !== 409) return;
        this.confirmService.confirmReversible({
            title: 'Convocazione modificata da un’altra persona',
            consequence: `Ricarica la convocazione per vedere i dati aggiornati: le modifiche fatte qui ${unit === 'organico' ? 'all’organico' : 'ai criteri'} andranno perse.`,
            actionLabel: 'Ricarica',
            accept: () => {
                this.setDirty(unit, false);
                this.reload.emit();
            }
        });
    }

    private setDirty(unit: ConvocationUnit, dirty: boolean): void {
        const current = unit === 'convocazione' ? this.criteriaDirty : this.staffingDirty;
        if (unit === 'convocazione') this.criteriaDirty = dirty;
        else this.staffingDirty = dirty;
        if (current !== dirty) this.dirtyChange.emit({ unit, dirty });
    }
}
