import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { AttendancePersonStatistics } from '../../module';
import { AttendanceStatisticsService } from '../../service';
import { attendancePeriod } from '../attendance-period/attendance-period.component';
import { person } from '../attendance-table/attendance-fixtures';
import { OwnAttendanceStatisticsComponent } from './own-attendance-statistics.component';

describe('OwnAttendanceStatisticsComponent', () => {
    let statisticsService: jasmine.SpyObj<AttendanceStatisticsService>;
    let fixture: ComponentFixture<OwnAttendanceStatisticsComponent>;

    beforeEach(() => {
        statisticsService = jasmine.createSpyObj<AttendanceStatisticsService>('AttendanceStatisticsService', ['getOwn']);
        statisticsService.getOwn.and.returnValue(of(person({ userId: null, name: null })));
        TestBed.configureTestingModule({ imports: [OwnAttendanceStatisticsComponent], providers: [provideRouter([]), { provide: AttendanceStatisticsService, useValue: statisticsService }] });
        fixture = TestBed.createComponent(OwnAttendanceStatisticsComponent);
    });

    function text(): string {
        fixture.changeDetectorRef.markForCheck();
        fixture.detectChanges();
        return (fixture.nativeElement as HTMLElement).textContent!;
    }

    it('shows the own participation of the last year, without comparing it with anyone', () => {
        const shown = text();
        expect(shown).toContain('La mia partecipazione');
        expect(shown).toContain('Concerto di Natale');
        expect(shown).not.toMatch(/media|classifica|altri soci/i);
        expect(statisticsService.getOwn).toHaveBeenCalledOnceWith(attendancePeriod('YEAR'), jasmine.anything());
    });

    it('keeps the answer to the last period chosen', () => {
        text();
        const slow = new Subject<AttendancePersonStatistics>();
        statisticsService.getOwn.and.returnValue(slow);
        fixture.componentInstance['changePeriod']({ from: '2027-01-01', to: '2027-03-31' });
        statisticsService.getOwn.and.returnValue(of(person({ events: [] })));
        fixture.componentInstance['changePeriod']({ from: '2027-04-01', to: '2027-06-30' });
        slow.next(person());
        expect(text()).toContain('Nessun evento nel periodo');
    });

    it('explains a refused period in the panel and tries again', () => {
        const refused = new HttpErrorResponse({ status: 422, error: { message: 'error.calendar.statisticsPeriod.limit', args: { maximum: 12, history: 36 } } });
        statisticsService.getOwn.and.returnValue(throwError(() => refused));
        expect(text()).toContain('Il periodo può durare al massimo 12 mesi e iniziare al più 36 mesi fa');

        statisticsService.getOwn.and.returnValue(of(person()));
        fixture.componentInstance['load']();
        expect(text()).toContain('Concerto di Natale');
    });
});
