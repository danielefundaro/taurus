import { Injector, runInInjectionContext } from '@angular/core';
import { DynamicDialogConfig, DynamicDialogRef } from 'primeng/dynamicdialog';
import { of, throwError } from 'rxjs';
import { FinancialAccount, MembershipFeeCandidate, MembershipFeePayment, MembershipFeePlan, MembershipFeePosition } from '../../module';
import { MembershipFeesService } from '../../service';
import { FeePaymentDialogData, FeePaymentMode, FinanceFeePaymentDialogComponent } from './finance-fee-payment-dialog.component';

const plan: MembershipFeePlan = {
    id: 4,
    year: 2027,
    name: 'Quota associativa 2027',
    dueDate: '2027-03-31',
    categoryId: 140,
    categoryName: 'Quote associative',
    currency: 'EUR',
    rates: [{ id: 1, name: 'Ordinaria', amount: 30, defaultRate: true, displayOrder: 0, inUse: true }],
    totals: { positions: 2, due: 60, paid: 0, remaining: 60, exempt: 0, overpaid: 0, fullyPaid: 0, partiallyPaid: 0, unpaid: 2, overdue: 0 },
    version: 0
};

const position = (id: number, userName: string, remaining: number): MembershipFeePosition => ({
    id,
    planId: 4,
    userId: id,
    userName,
    userActive: true,
    rateId: 1,
    rateName: 'Ordinaria',
    amountDue: 30,
    amountOverridden: false,
    exempt: false,
    due: 30,
    paid: 30 - remaining,
    remaining,
    status: remaining === 30 ? 'UNPAID' : 'PARTIALLY_PAID',
    overdue: false,
    payments: [],
    version: 0
});

const anna = position(18, 'Anna Bianchi', 30);
const bruno = position(19, 'Bruno Conti', 15);
const accounts: FinancialAccount[] = [{ id: 3, name: 'Cassa', accountType: 'CASH', currency: 'EUR', active: true }];
const payment: MembershipFeePayment = { movementId: 600, bookingDate: '2027-02-14', accountName: 'Cassa', amount: 45, allocations: [] };

describe('FinanceFeePaymentDialogComponent', () => {
    function create(mode: FeePaymentMode = 'register', dialogPlan: MembershipFeePlan = plan): { component: FinanceFeePaymentDialogComponent; close: jasmine.Spy; service: jasmine.SpyObj<MembershipFeesService> } {
        const close = jasmine.createSpy('close');
        const service = jasmine.createSpyObj<MembershipFeesService>('MembershipFeesService', ['getPositions', 'getCandidates', 'registerPayment', 'linkMovement']);
        service.getPositions.and.returnValue(of({ items: [anna, bruno], totalItems: 2 }));
        service.getCandidates.and.returnValue(of([] as MembershipFeeCandidate[]));
        const injector = Injector.create({ providers: [{ provide: MembershipFeesService, useValue: service }] });
        const inputValues: FeePaymentDialogData = { mode, plan: dialogPlan, position: anna, accounts };
        const component = runInInjectionContext(
            injector,
            () => new FinanceFeePaymentDialogComponent({ close } as unknown as DynamicDialogRef<FinanceFeePaymentDialogComponent>, { inputValues } as unknown as DynamicDialogConfig<never, FeePaymentDialogData>)
        );
        component.ngOnInit();
        return { component, close, service };
    }

    it('starts from the position with its remaining amount and proposes the description', () => {
        const { component } = create();

        expect(component['rows']).toEqual([{ positionId: 18, amount: 30 }]);
        expect(component['accountId']).toBe(3);
        expect(component['descriptionPlaceholder']).toBe('Quota associativa 2027 · Anna Bianchi');
        expect(component['positions'].length).toBe(2);
    });

    it('suggests the amount of the first rate of the plan with an amount', () => {
        const rates = [
            { id: 2, name: 'Ridotta', amount: 15, defaultRate: false, displayOrder: 2, inUse: false },
            { id: 3, name: 'Esente', amount: 0, defaultRate: false, displayOrder: 0, inUse: false },
            { id: 1, name: 'Ordinaria', amount: 30, defaultRate: true, displayOrder: 1, inUse: true }
        ];

        expect(create('link', { ...plan, rates }).component['amountPlaceholder']).toBe((30).toLocaleString('it-IT', { style: 'currency', currency: 'EUR' }));
    });

    it('suggests a sample amount when the plan has no rate with an amount', () => {
        const { component } = create('link', { ...plan, rates: [] });

        expect(component['amountPlaceholder']).toBe((10).toLocaleString('it-IT', { style: 'currency', currency: 'EUR' }));
        expect(component['amountPlaceholder']).toContain('10,00');
    });

    it('adds the other positions of the plan and sums the amounts', () => {
        const { component } = create();

        component['addRow']();
        expect(component['optionsFor'](1).map((item) => item.id)).toEqual([19]);
        component['onPositionChange'](component['rows'][1], 19);

        expect(component['rows'][1].amount).toBe(15);
        expect(component['total']).toBe(45);
        expect(component['invalidCount']).toBe(0);
    });

    it('keeps the same request key when a failed payment is sent again', () => {
        const { component, close, service } = create();
        service.registerPayment.and.returnValues(
            throwError(() => new Error('rete')),
            of(payment)
        );

        component['save']();
        expect(close).not.toHaveBeenCalled();
        expect(component['saving']).toBeFalse();
        component['save']();

        const keys = service.registerPayment.calls.allArgs().map(([request]) => request.requestKey);
        expect(keys.length).toBe(2);
        expect(keys[0]).toBe(keys[1]);
        expect(service.registerPayment.calls.mostRecent().args[0].allocations).toEqual([{ positionId: 18, amount: 30 }]);
        expect(close).toHaveBeenCalledWith(payment);
    });

    it('links a movement only with the exact sum of its amount', () => {
        const { component, close, service } = create('link');
        service.linkMovement.and.returnValue(of(payment));
        expect(service.getCandidates).toHaveBeenCalled();
        expect(component['invalidCount']).toBe(1);

        component['chooseMovement']({ movementId: 700, bookingDate: '2027-02-14', accountName: 'Cassa', amount: 45 });
        expect(component['rows'][0].amount).toBe(45);
        component['rows'][0].amount = 30;
        expect(component['sumError']).toContain('45,00');
        component['save']();
        expect(service.linkMovement).not.toHaveBeenCalled();

        component['addRow']();
        component['onPositionChange'](component['rows'][1], 19);
        expect(component['sumError']).toBeUndefined();
        component['save']();

        expect(service.linkMovement).toHaveBeenCalledWith(
            {
                movementId: 700,
                allocations: [
                    { positionId: 18, amount: 30 },
                    { positionId: 19, amount: 15 }
                ]
            },
            jasmine.anything()
        );
        expect(close).toHaveBeenCalledWith(payment);
    });
});
