import { ChangeDetectionStrategy, Component, Input, OnInit } from '@angular/core';
import { DynamicDialogRef } from 'primeng/dynamicdialog';
import { first } from 'rxjs';
import { AttendancePersonComponent } from '../../components/attendance-person/attendance-person.component';
import { ImportsModule } from '../../imports';
import { AttendanceFilters, AttendancePersonStatistics } from '../../module';
import { AttendanceStatisticsService, withErrorSummary } from '../../service';

export interface AttendanceMemberDialogData {
    userId: number;
    name: string;
    filters: AttendanceFilters;
}

/** Il dettaglio per evento di un socio, dalla pagina delle statistiche: atteso, risposta e presenza di ogni evento. */
@Component({
    selector: 'app-attendance-member-dialog',
    standalone: true,
    imports: [ImportsModule, AttendancePersonComponent],
    templateUrl: './attendance-member-dialog.component.html',
    changeDetection: ChangeDetectionStrategy.Eager
})
export class AttendanceMemberDialogComponent implements OnInit {
    @Input({ required: true }) userId!: number;
    @Input() name = '';
    @Input({ required: true }) filters!: AttendanceFilters;
    protected statistics?: AttendancePersonStatistics;

    constructor(
        private readonly statisticsService: AttendanceStatisticsService,
        private readonly dialogRef: DynamicDialogRef
    ) {}

    ngOnInit(): void {
        this.statisticsService
            .getMember(this.userId, this.filters, withErrorSummary('Dettaglio non disponibile'))
            .pipe(first())
            .subscribe({ next: (statistics) => (this.statistics = statistics), error: () => this.close() });
    }

    protected get period(): string {
        const format = (date: string) => date.split('-').reverse().join('/');
        return `Eventi conclusi dal ${format(this.filters.from)} al ${format(this.filters.to)}`;
    }

    protected close(): void {
        this.dialogRef.close();
    }
}
