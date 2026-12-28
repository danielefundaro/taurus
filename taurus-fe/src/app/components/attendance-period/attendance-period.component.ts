import { ChangeDetectionStrategy, Component, EventEmitter, Input, Output } from '@angular/core';
import { ImportsModule } from '../../imports';
import { AttendancePeriod } from '../../module';
import { parseIsoDate, toIsoDate } from '../../service';

export type AttendancePeriodShortcut = 'QUARTER' | 'YEAR' | 'CALENDAR_YEAR';

const SHORTCUTS: { label: string; value: AttendancePeriodShortcut }[] = [
    { label: 'Ultimi 3 mesi', value: 'QUARTER' },
    { label: 'Ultimi 12 mesi', value: 'YEAR' },
    { label: 'Anno solare', value: 'CALENDAR_YEAR' }
];

/** Il periodo di una scorciatoia, estremi compresi: l'anno solare è quello in corso, e il backend conta solo gli eventi conclusi. */
export function attendancePeriod(shortcut: AttendancePeriodShortcut, today = new Date()): AttendancePeriod {
    const year = today.getFullYear();
    if (shortcut === 'CALENDAR_YEAR') return { from: `${year}-01-01`, to: `${year}-12-31` };
    const months = shortcut === 'QUARTER' ? 3 : 12;
    // I mesi si contano da domani, perché oggi è compreso; se quel giorno manca nel mese di arrivo si parte dal primo
    // del successivo, così il periodo non supera mai la durata che il backend accetta.
    const tomorrow = new Date(year, today.getMonth(), today.getDate() + 1);
    const start = new Date(tomorrow.getFullYear(), tomorrow.getMonth() - months, tomorrow.getDate());
    if (start.getDate() !== tomorrow.getDate()) start.setDate(1);
    return { from: toIsoDate(start), to: toIsoDate(today) };
}

/** Il periodo delle statistiche: le scorciatoie e le due date, che si possono cambiare anche a mano. */
@Component({
    selector: 'app-attendance-period',
    standalone: true,
    imports: [ImportsModule],
    templateUrl: './attendance-period.component.html',
    styleUrl: './attendance-period.component.scss',
    changeDetection: ChangeDetectionStrategy.Eager
})
export class AttendancePeriodComponent {
    @Output() readonly periodChange = new EventEmitter<AttendancePeriod>();
    /** Distingue gli identificativi dei campi quando la pagina ha più periodi. */
    @Input() idPrefix = 'attendance';
    protected readonly shortcuts = SHORTCUTS;
    protected from: Date | null = null;
    protected to: Date | null = null;
    protected selected: AttendancePeriodShortcut | null = null;

    @Input({ required: true }) set period(period: AttendancePeriod) {
        this.from = parseIsoDate(period.from) ?? null;
        this.to = parseIsoDate(period.to) ?? null;
        this.selected = SHORTCUTS.find(({ value }) => isSame(attendancePeriod(value), period))?.value ?? null;
    }

    protected get problem(): string | undefined {
        if (!this.from || !this.to) return 'Indica una data di inizio e una di fine.';
        return this.from > this.to ? 'La data di inizio deve precedere quella di fine.' : undefined;
    }

    protected choose(shortcut: AttendancePeriodShortcut): void {
        this.periodChange.emit(attendancePeriod(shortcut));
    }

    /** Un periodo incompleto o rovesciato non parte: resta il messaggio accanto alle date. */
    protected changeDates(): void {
        this.selected = null;
        if (this.problem || !this.from || !this.to) return;
        this.periodChange.emit({ from: toIsoDate(this.from), to: toIsoDate(this.to) });
    }
}

function isSame(first: AttendancePeriod, second: AttendancePeriod): boolean {
    return first.from === second.from && first.to === second.to;
}
