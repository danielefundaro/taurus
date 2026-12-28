import { ChangeDetectionStrategy, Component, EventEmitter, Input, Output } from '@angular/core';
import { TableLazyLoadEvent } from 'primeng/table';
import { ImportsModule } from '../../imports';
import { AttendanceGroup, AttendanceQuery, AttendanceRow, attendanceRowLabel, formatRate } from '../../module';

const GROUP_HEADINGS: Record<AttendanceGroup, string> = { MEMBER: 'Socio', INSTRUMENT: 'Strumento', EVENT_TYPE: 'Tipo di evento' };

/**
 * Le righe di un raggruppamento delle statistiche: i tassi in percentuale con i conteggi accanto. Ordina e pagina il
 * backend, che riceve la richiesta dalla pagina; solo i soci sono paginati, gli altri gruppi arrivano interi.
 */
@Component({
    selector: 'app-attendance-table',
    standalone: true,
    imports: [ImportsModule],
    templateUrl: './attendance-table.component.html',
    styleUrl: './attendance-table.component.scss',
    changeDetection: ChangeDetectionStrategy.Eager
})
export class AttendanceTableComponent {
    @Input({ required: true }) group!: AttendanceGroup;
    @Input() rows: AttendanceRow[] = [];
    @Input() totalRows = 0;
    @Input() loading = false;
    @Input({ required: true }) query!: AttendanceQuery;
    @Output() readonly queryChange = new EventEmitter<AttendanceQuery>();
    @Output() readonly member = new EventEmitter<AttendanceRow>();
    protected readonly formatRate = formatRate;
    protected readonly rowLabel = attendanceRowLabel;

    protected get heading(): string {
        return GROUP_HEADINGS[this.group];
    }

    protected get sortField(): string {
        return this.query.sort.split(',')[0];
    }

    protected get sortOrder(): 1 | -1 {
        return this.query.sort.endsWith(',desc') ? -1 : 1;
    }

    protected onLazyLoad(event: TableLazyLoadEvent): void {
        const size = event.rows ?? this.query.size;
        const field = Array.isArray(event.sortField) ? event.sortField[0] : event.sortField;
        this.queryChange.emit({ page: Math.floor((event.first ?? 0) / size), size, sort: field ? `${field},${event.sortOrder === -1 ? 'desc' : 'asc'}` : this.query.sort });
    }
}
