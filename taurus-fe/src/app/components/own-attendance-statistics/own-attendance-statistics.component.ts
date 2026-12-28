import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, OnDestroy, OnInit } from '@angular/core';
import { Subscription } from 'rxjs';
import { ImportsModule } from '../../imports';
import { AttendancePeriod, AttendancePersonStatistics } from '../../module';
import { ApiErrorService, AttendanceStatisticsService, withHandledErrors } from '../../service';
import { AttendancePeriodComponent, attendancePeriod } from '../attendance-period/attendance-period.component';
import { AttendancePersonComponent } from '../attendance-person/attendance-person.component';

/**
 * «La mia partecipazione» del profilo (docs/attendance-statistics-spec.md): gli indicatori di chi guarda e i suoi eventi
 * nel periodo scelto, senza confronti con gli altri soci né medie della sezione.
 */
@Component({
    selector: 'app-own-attendance-statistics',
    standalone: true,
    imports: [ImportsModule, AttendancePeriodComponent, AttendancePersonComponent],
    templateUrl: './own-attendance-statistics.component.html',
    changeDetection: ChangeDetectionStrategy.Eager
})
export class OwnAttendanceStatisticsComponent implements OnInit, OnDestroy {
    protected period: AttendancePeriod = attendancePeriod('YEAR');
    protected statistics?: AttendancePersonStatistics;
    protected loadError?: string;
    private request?: Subscription;

    constructor(
        private readonly statisticsService: AttendanceStatisticsService,
        private readonly apiErrorService: ApiErrorService
    ) {}

    ngOnInit(): void {
        this.load();
    }

    ngOnDestroy(): void {
        this.request?.unsubscribe();
    }

    protected changePeriod(period: AttendancePeriod): void {
        this.period = period;
        this.load();
    }

    /** L'errore si legge nel riquadro: il profilo ha altre sezioni che restano utilizzabili. */
    protected load(): void {
        this.request?.unsubscribe();
        this.loadError = undefined;
        this.request = this.statisticsService.getOwn(this.period, withHandledErrors(['*'])).subscribe({
            next: (statistics) => (this.statistics = statistics),
            error: (error: HttpErrorResponse) => {
                this.statistics = undefined;
                this.loadError = this.apiErrorService.resolve(error).detail;
            }
        });
    }
}
