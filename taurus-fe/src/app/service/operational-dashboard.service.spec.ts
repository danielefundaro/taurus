import { provideHttpClient, withXhr } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../environments/environment';
import { OperationalDashboardService } from './operational-dashboard.service';

describe('OperationalDashboardService', () => {
    let service: OperationalDashboardService;
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(withXhr()), provideHttpClientTesting()] });
        service = TestBed.inject(OperationalDashboardService);
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => http.verify());

    it('reads the tracks counted by the row of the failed uploads, in the order of the row', () => {
        let ids: number[] | undefined;
        service.getAttentionTracks('upload-failed').subscribe((value) => (ids = value));

        const request = http.expectOne((candidate) => candidate.url === `${environment.baseUrl}/dashboard/operations/tracks`);
        expect(request.request.method).toBe('GET');
        expect(request.request.params.get('attention')).toBe('upload-failed');
        request.flush([7, 3]);

        expect(ids).toEqual([7, 3]);
    });
});
