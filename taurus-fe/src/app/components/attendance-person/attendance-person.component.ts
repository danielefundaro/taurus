import { ChangeDetectionStrategy, Component, EventEmitter, Input, Output } from '@angular/core';
import { ImportsModule } from '../../imports';
import { ATTENDANCE_EVENT_TYPE_LABELS, AttendancePersonEvent, AttendancePersonStatistics, formatRate } from '../../module';

interface Presence {
    label: string;
    severity: 'success' | 'secondary' | 'warn';
}

/**
 * Le statistiche di una persona: gli indicatori con i loro conteggi e un evento per riga. Serve al dettaglio dei gestori
 * e al profilo, che mostrano le stesse informazioni; non confronta mai la persona con gli altri.
 */
@Component({
    selector: 'app-attendance-person',
    standalone: true,
    imports: [ImportsModule],
    templateUrl: './attendance-person.component.html',
    styleUrl: './attendance-person.component.scss',
    changeDetection: ChangeDetectionStrategy.Eager
})
export class AttendancePersonComponent {
    @Input({ required: true }) statistics!: AttendancePersonStatistics;
    /** Un evento è stato aperto: il dialogo che ospita il dettaglio si chiude. */
    @Output() readonly opened = new EventEmitter<void>();
    protected readonly formatRate = formatRate;

    protected typeLabel(event: AttendancePersonEvent): string {
        return ATTENDANCE_EVENT_TYPE_LABELS[event.eventType];
    }

    protected answer(event: AttendancePersonEvent): string {
        if (event.answer === 'AVAILABLE') return 'Disponibile';
        if (event.answer === 'UNAVAILABLE') return 'Non disponibile';
        return event.expected ? 'Nessuna risposta' : '—';
    }

    protected presence(event: AttendancePersonEvent): Presence {
        if (!event.registered) return { label: 'Presenze non registrate', severity: 'secondary' };
        return event.present ? { label: 'Presente', severity: 'success' } : { label: 'Assente', severity: 'warn' };
    }
}
