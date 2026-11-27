import { ChangeDetectionStrategy, Component, EventEmitter, Input, Output } from '@angular/core';
import { ImportsModule } from '../../imports';
import { EnsembleInstrument, StaffingCoverage } from '../../module';
import { MAX_REQUIRED_COUNT, MAX_STAFFING_ROWS, StaffingDraftRow, staffingProblem, uncovered } from '../convocation-editor/convocation-draft';

/** L'organico richiesto, una riga per strumento, con la copertura delle righe già salvate. */
@Component({
    selector: 'app-staffing-editor',
    imports: [ImportsModule],
    changeDetection: ChangeDetectionStrategy.Eager,
    templateUrl: './staffing-editor.component.html'
})
export class StaffingEditorComponent {
    @Input({ required: true }) rows: StaffingDraftRow[] = [];
    @Input() instruments: EnsembleInstrument[] = [];
    /** La copertura calcolata dal server; assente per un evento ancora da creare. */
    @Input() coverage?: StaffingCoverage[];
    @Output() readonly rowsChange = new EventEmitter<StaffingDraftRow[]>();

    protected selectedInstrumentId?: number;
    protected requiredCount = 1;
    protected readonly maxRequired = MAX_REQUIRED_COUNT;

    protected get selectable(): EnsembleInstrument[] {
        return this.instruments.filter((instrument) => !this.rows.some((row) => row.instrumentId === instrument.id));
    }

    protected get full(): boolean {
        return this.rows.length >= MAX_STAFFING_ROWS;
    }

    protected get problem(): string | undefined {
        return staffingProblem(this.rows);
    }

    /** Dall'inizio dell'evento il confronto è con chi era presente. */
    protected get started(): boolean {
        return !!this.coverage?.some((row) => row.present !== undefined && row.present !== null);
    }

    protected coverageOf(row: StaffingDraftRow): StaffingCoverage | undefined {
        const saved = this.coverage?.find((value) => value.instrumentId === row.instrumentId);
        return saved && { ...saved, required: row.requiredCount ?? 0 };
    }

    protected stateLabel(coverage: StaffingCoverage): string {
        const missing = uncovered(coverage);
        return missing === 0 ? 'Coperto' : missing === 1 ? 'Manca 1' : `Mancano ${missing}`;
    }

    protected isCovered(coverage: StaffingCoverage): boolean {
        return uncovered(coverage) === 0;
    }

    protected add(): void {
        const instrument = this.instruments.find((value) => value.id === this.selectedInstrumentId);
        if (!instrument || this.full || !this.requiredCount) return;
        this.rowsChange.emit([...this.rows, { instrumentId: instrument.id, instrumentName: instrument.name, requiredCount: this.requiredCount }]);
        this.selectedInstrumentId = undefined;
        this.requiredCount = 1;
    }

    protected changeCount(row: StaffingDraftRow, requiredCount: number): void {
        this.rowsChange.emit(this.rows.map((value) => (value.instrumentId === row.instrumentId ? { ...value, requiredCount } : value)));
    }

    protected remove(row: StaffingDraftRow): void {
        this.rowsChange.emit(this.rows.filter((value) => value.instrumentId !== row.instrumentId));
    }
}
