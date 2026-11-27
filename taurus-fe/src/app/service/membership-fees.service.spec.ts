import { provideHttpClient, withXhr } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../environments/environment';
import { ERROR_SUMMARY, withErrorSummary } from './api-error-context';
import { MembershipFeesService } from './membership-fees.service';

describe('MembershipFeesService', () => {
    const base = `${environment.baseUrl}/finance/membership-fees`;
    let service: MembershipFeesService;
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(withXhr()), provideHttpClientTesting()] });
        service = TestBed.inject(MembershipFeesService);
        http = TestBed.inject(HttpTestingController);
    });
    afterEach(() => http.verify());

    it('keeps plans and positions on their own endpoints', () => {
        const plan = { year: 2027, name: 'Quota associativa 2027', dueDate: '2027-03-31', categoryId: 140, rates: [{ name: 'Ordinaria', amount: 30, defaultRate: true }], version: 3 };

        service.getPlans().subscribe();
        expect(http.expectOne(`${base}/plans`).request.method).toBe('GET');

        service.updatePlan(4, plan).subscribe();
        const update = http.expectOne(`${base}/plans/4`);
        expect(update.request.method).toBe('PUT');
        expect(update.request.body).toEqual(plan);

        service.generatePositions(4).subscribe();
        expect(http.expectOne(`${base}/plans/4/positions/generate`).request.method).toBe('POST');

        service.updatePosition(18, { rateId: 2, amountDue: null, exempt: true, notes: null, version: 1 }).subscribe();
        expect(http.expectOne(`${base}/positions/18`).request.method).toBe('PATCH');

        service.applyRate(4, 2, [18, 19]).subscribe();
        expect(http.expectOne(`${base}/plans/4/positions/rate`).request.body).toEqual({ rateId: 2, positionIds: [18, 19] });
    });

    it('sends only the filters that are set', () => {
        service.getPositions(4, { status: 'UNPAID', overdue: true, rateId: null, text: '  anna ', size: 500 }).subscribe();

        const request = http.expectOne((candidate) => candidate.url === `${base}/plans/4/positions`).request;
        expect(request.params.get('status')).toBe('UNPAID');
        expect(request.params.get('overdue')).toBe('true');
        expect(request.params.has('rateId')).toBeFalse();
        expect(request.params.get('text')).toBe('anna');
        expect(request.params.get('size')).toBe('500');
    });

    it('registers and links payments with the summary of their errors', () => {
        const payment = { requestKey: 'key-1', accountId: 3, bookingDate: '2027-02-14', allocations: [{ positionId: 18, amount: 30 }] };

        service.registerPayment(payment, withErrorSummary('Pagamento non registrato')).subscribe();
        const register = http.expectOne(`${base}/payments`);
        expect(register.request.body).toEqual(payment);
        expect(register.request.context.get(ERROR_SUMMARY)).toBe('Pagamento non registrato');

        service.linkMovement({ movementId: 700, allocations: [{ positionId: 18, amount: 30 }] }).subscribe();
        expect(http.expectOne(`${base}/payments/link`).request.method).toBe('POST');

        service.getMovementPayment(700).subscribe();
        expect(http.expectOne(`${base}/payments/movements/700`).request.method).toBe('GET');

        service.unlinkMovement(700).subscribe();
        expect(http.expectOne(`${base}/payments/movements/700`).request.method).toBe('DELETE');
    });

    it('searches the candidates and sends the reminders', () => {
        service.getCandidates({ from: '2027-01-01', amount: 30, text: ' ' }).subscribe();
        const candidates = http.expectOne((candidate) => candidate.url === `${base}/payments/candidates`).request;
        expect(candidates.params.get('from')).toBe('2027-01-01');
        expect(candidates.params.get('amount')).toBe('30');
        expect(candidates.params.has('text')).toBeFalse();

        service.sendReminders(4).subscribe();
        expect(http.expectOne(`${base}/plans/4/reminders`).request.body).toEqual({ positionIds: [] });
    });
});
