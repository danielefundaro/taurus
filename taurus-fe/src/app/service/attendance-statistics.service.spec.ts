import { provideHttpClient, withXhr } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { AttendanceFilters } from '../module';
import { AttendanceStatisticsService } from './attendance-statistics.service';

describe('AttendanceStatisticsService', () => {
    let service: AttendanceStatisticsService;
    let http: HttpTestingController;
    const base = `${environment.baseUrl}/calendar-statistics/attendance`;
    const filters: AttendanceFilters = { from: '2027-01-01', to: '2027-06-30', instrumentId: 3, eventType: 'REHEARSAL' };

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(withXhr()), provideHttpClientTesting()] });
        service = TestBed.inject(AttendanceStatisticsService);
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => http.verify());

    function expectGet(call: Observable<unknown>, url: string): void {
        let response: unknown;
        call.subscribe((value) => (response = value));
        const request = http.expectOne((candidate) => candidate.urlWithParams === url);
        expect(request.request.method).toBe('GET');
        request.flush(request.request.responseType === 'blob' ? new Blob(['x']) : { rows: [] });
        expect(response).toBeTruthy();
    }

    it('asks for a grouping with period, filters, page and order', () => {
        expectGet(service.getOverview(filters, 'MEMBER', { page: 2, size: 25, sort: 'attendanceRate,desc' }), `${base}?from=2027-01-01&to=2027-06-30&instrumentId=3&eventType=REHEARSAL&groupBy=MEMBER&page=2&size=25&sort=attendanceRate,desc`);
        expectGet(
            service.getOverview({ from: '2027-01-01', to: '2027-06-30', instrumentId: null, eventType: null }, 'INSTRUMENT', { page: 0, size: 25, sort: 'name,asc' }),
            `${base}?from=2027-01-01&to=2027-06-30&groupBy=INSTRUMENT&page=0&size=25&sort=name,asc`
        );
    });

    it('leaves the instrument out of the reads about events', () => {
        expectGet(service.getMember(8, filters), `${base}/members/8?from=2027-01-01&to=2027-06-30&eventType=REHEARSAL`);
        expectGet(service.getUncoveredEvents(filters), `${base}/uncovered-events?from=2027-01-01&to=2027-06-30&eventType=REHEARSAL`);
    });

    it('downloads the report and reads the own statistics', () => {
        expectGet(service.export(filters, 'MEMBER', 'name,asc', 'xlsx'), `${base}/report?from=2027-01-01&to=2027-06-30&instrumentId=3&eventType=REHEARSAL&groupBy=MEMBER&sort=name,asc&format=xlsx`);
        expectGet(service.getOwn({ from: '2027-01-01', to: '2027-06-30' }), `${environment.baseUrl}/users/me/attendance-statistics?from=2027-01-01&to=2027-06-30`);
    });
});
