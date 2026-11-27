import { booleanAttribute, ChangeDetectionStrategy, Component, DestroyRef, EventEmitter, inject, Input, OnChanges, OnInit, Output } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ChipModule } from 'primeng/chip';
import { catchError, debounceTime, distinctUntilChanged, map, of, Subject, switchMap, tap } from 'rxjs';
import { StateEnums } from '../../constants';
import { ImportsModule } from '../../imports';
import { ConvocationMode, ConvocationPreview, EnsembleInstrument } from '../../module';
import { EventConvocationsService, withHandledErrors } from '../../service';
import { ConvocationDraft, draftProblem, emptyDraft, FamilyShortcut, familyShortcuts, MemberOption, personName, rulesOf } from './convocation-draft';

/**
 * Chi convocare: tutta l'associazione, oppure strumenti e persone con le loro esclusioni. Mostra quante persone
 * corrispondono ai criteri prima che vengano salvati; a salvare è chi lo ospita, il dettaglio o il dialogo dell'evento.
 */
@Component({
    selector: 'app-convocation-editor',
    imports: [ImportsModule, ChipModule],
    changeDetection: ChangeDetectionStrategy.Eager,
    templateUrl: './convocation-editor.component.html'
})
export class ConvocationEditorComponent implements OnInit, OnChanges {
    @Input({ required: true }) draft: ConvocationDraft = emptyDraft();
    @Input() instruments: EnsembleInstrument[] = [];
    @Input() members: MemberOption[] = [];
    /** Lo stato dell'evento decide chi lo vede, e quindi chi si può convocare. */
    @Input() state?: StateEnums;
    /** Una colonna sola, per i dialoghi. */
    @Input({ transform: booleanAttribute }) stacked = false;
    @Output() readonly draftChange = new EventEmitter<ConvocationDraft>();

    protected families: FamilyShortcut[] = [];
    protected preview?: ConvocationPreview;
    protected previewing = false;
    protected readonly personName = personName;
    protected readonly modes: { label: string; value: ConvocationMode }[] = [
        { label: 'Tutta l’associazione', value: 'ALL' },
        { label: 'Convocazione selettiva', value: 'SELECTED' }
    ];

    private readonly previews = new Subject<void>();
    private readonly destroyRef = inject(DestroyRef);

    constructor(private readonly convocationsService: EventConvocationsService) {}

    ngOnInit(): void {
        this.previews
            .pipe(
                map(() => (this.draft.mode === 'SELECTED' && !draftProblem(this.draft) ? JSON.stringify({ state: this.state, rules: rulesOf(this.draft) }) : undefined)),
                distinctUntilChanged(),
                tap((request) => {
                    this.previewing = !!request;
                    if (!request) this.preview = undefined;
                }),
                debounceTime(400),
                switchMap((request) => (request ? this.convocationsService.preview(JSON.parse(request), withHandledErrors(['calendar.convocation.*'])).pipe(catchError(() => of(undefined))) : of(undefined))),
                takeUntilDestroyed(this.destroyRef)
            )
            .subscribe((result) => {
                this.previewing = false;
                this.preview = result;
            });
        this.previews.next();
    }

    ngOnChanges(): void {
        this.families = familyShortcuts(this.instruments);
        this.previews.next();
    }

    protected get problem(): string | undefined {
        return draftProblem(this.draft);
    }

    protected get previewLabel(): string {
        const count = this.preview?.count ?? 0;
        if (count === 0) return 'Nessuna persona corrisponde ai criteri.';
        return count === 1 ? '1 persona corrisponde ai criteri.' : `${count} persone corrispondono ai criteri.`;
    }

    protected get incompatibleLabel(): string {
        const names = (this.preview?.incompatible ?? []).map(personName);
        if (names.length === 0) return '';
        return `${names.join(', ')}: ${names.length === 1 ? 'non vedrebbe' : 'non vedrebbero'} l’evento in questo stato. Togli ${names.length === 1 ? 'la persona' : 'le persone'} dai criteri o rendi pubblico l’evento.`;
    }

    protected change(changes: Partial<ConvocationDraft>): void {
        this.draftChange.emit({ ...this.draft, ...changes });
    }

    /**
     * Un clic su una voce dell'elenco, che resta aperto, lascia la pagina senza focus: senza riportarlo al campo, Esc
     * arriverebbe al dialogo che ospita il riquadro e chiederebbe di scartare il modulo, invece di chiudere l'elenco.
     */
    protected keepFocus(select: { focus(): void }): void {
        if (document.activeElement === document.body) select.focus();
    }

    protected familySelected(shortcut: FamilyShortcut): boolean {
        return shortcut.instrumentIds.every((id) => this.draft.instrumentIds.includes(id));
    }

    /** Aggiunge tutti gli strumenti della famiglia, oppure li toglie se ci sono già tutti. */
    protected toggleFamily(shortcut: FamilyShortcut): void {
        const others = this.draft.instrumentIds.filter((id) => !shortcut.instrumentIds.includes(id));
        this.change({ instrumentIds: this.familySelected(shortcut) ? others : [...others, ...shortcut.instrumentIds] });
    }

    /** Gli strumenti scelti nell'ordine dell'organico, come nell'elenco; chi non c'è più sta in fondo. */
    protected get orderedInstrumentIds(): number[] {
        const position = (id: number) => {
            const index = this.instruments.findIndex((instrument) => instrument.id === id);
            return index < 0 ? this.instruments.length : index;
        };
        return [...this.draft.instrumentIds].sort((a, b) => position(a) - position(b));
    }

    protected instrumentLabel(id: number): string {
        return this.instruments.find((instrument) => instrument.id === id)?.name ?? 'Strumento non più disponibile';
    }

    protected memberLabel(id: number): string {
        return this.members.find((member) => member.id === id)?.label ?? 'Persona non più attiva';
    }

    protected removeChoice(key: 'instrumentIds' | 'userIds' | 'excludedUserIds', id: number): void {
        this.change({ [key]: this.draft[key].filter((value) => value !== id) });
    }
}
