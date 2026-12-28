import { provideHttpClient, withXhr } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { StateEnums } from '../constants';
import { HANDLED_ERRORS, withHandledErrors } from './api-error-context';
import { EventConvocationsService } from './event-convocations.service';

describe('EventConvocationsService', () => {
    let service: EventConvocationsService;
    let http: HttpTestingController;
    const base = environment.baseUrl;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(withXhr()), provideHttpClientTesting()] });
        service = TestBed.inject(EventConvocationsService);
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => http.verify());

    function expectRequest(call: Observable<unknown>, method: string, url: string, body: unknown): void {
        let response: unknown;
        call.subscribe((value) => (response = value));
        const request = http.expectOne(`${base}${url}`);
        expect(request.request.method).toBe(method);
        expect(request.request.body).toEqual(body);
        request.flush({ version: 1 });
        expect(response).toEqual({ version: 1 });
    }

    it('reads and changes the convocation of an event', () => {
        const request = { version: 2, mode: 'SELECTED' as const, rules: [{ type: 'INSTRUMENT' as const, instrumentId: 3 }] };
        expectRequest(service.get(42), 'GET', '/calendar-events/42/convocation', null);
        expectRequest(service.replace(42, request), 'PUT', '/calendar-events/42/convocation', request);
        expectRequest(service.refresh(42), 'POST', '/calendar-events/42/convocation/refresh', null);
        expectRequest(service.invite(42, 8), 'POST', '/calendar-events/42/convocation/invitees', { userId: 8 });
        expectRequest(service.changeInstrument(42, 8, null), 'PATCH', '/calendar-events/42/convocation/invitees/8', { instrumentId: null });
        expectRequest(service.preview({ state: StateEnums.PUBLIC, rules: request.rules }), 'POST', '/calendar-events/convocation/preview', { state: 'PUBLIC', rules: request.rules });
    });

    it('reads and changes the convocation of a series', () => {
        const request = { version: 1, mode: 'ALL' as const, staffing: [{ instrumentId: 3, requiredCount: 2 }], sourceOccurrenceId: 42 };
        expectRequest(service.getSeries(7), 'GET', '/calendar-event-series/7/convocation', null);
        expectRequest(service.replaceSeries(7, request), 'PUT', '/calendar-event-series/7/convocation', request);
    });

    it('lets the caller show the conflict by itself', () => {
        service.replace(42, { version: 1, mode: 'ALL' }, withHandledErrors(['calendar.convocation.versionConflict'])).subscribe();
        const request = http.expectOne(`${base}/calendar-events/42/convocation`);
        expect(request.request.context.get(HANDLED_ERRORS)).toEqual(['calendar.convocation.versionConflict']);
        request.flush({});
    });
});
