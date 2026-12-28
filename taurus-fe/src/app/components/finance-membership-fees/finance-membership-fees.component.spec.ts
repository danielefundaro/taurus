import { DialogService } from 'primeng/dynamicdialog';
import { of, Subject, throwError } from 'rxjs';
import { MembershipFeePayment, MembershipFeePlan, MembershipFeePosition } from '../../module';
import { ConfirmRequest, ConfirmService, MembershipFeesService, ToastService } from '../../service';
import { FinanceMembershipFeesComponent } from './finance-membership-fees.component';

const plan = (id: number, year: number): MembershipFeePlan => ({
    id,
    year,
    name: `Quota associativa ${year}`,
    dueDate: `${year}-03-31`,
    categoryId: 140,
    categoryName: 'Quote associative',
    currency: 'EUR',
    rates: [
        { id: 1, name: 'Ordinaria', amount: 30, defaultRate: true, displayOrder: 0, inUse: true },
        { id: 2, name: 'Ridotta', amount: 15, defaultRate: false, displayOrder: 1, inUse: false }
    ],
    totals: { positions: 1, due: 30, paid: 0, remaining: 30, exempt: 0, overpaid: 0, fullyPaid: 0, partiallyPaid: 0, unpaid: 1, overdue: 1 },
    version: 0
});

const position: MembershipFeePosition = {
    id: 18,
    planId: 4,
    userId: 1,
    userName: 'Anna Bianchi',
    userActive: true,
    rateId: 1,
    rateName: 'Ordinaria',
    amountDue: 30,
    amountOverridden: false,
    exempt: false,
    due: 30,
    paid: 0,
    remaining: 30,
    status: 'UNPAID',
    overdue: true,
    payments: [],
    version: 0
};

describe('FinanceMembershipFeesComponent', () => {
    const currentYear = new Date().getFullYear();

    function create(dialogResult?: unknown): {
        component: FinanceMembershipFeesComponent;
        service: jasmine.SpyObj<MembershipFeesService>;
        toast: jasmine.SpyObj<ToastService>;
        confirm: jasmine.SpyObj<ConfirmService>;
        dialog: { open: jasmine.Spy };
    } {
        const service = jasmine.createSpyObj<MembershipFeesService>('MembershipFeesService', [
            'getPlans',
            'getPositions',
            'generatePositions',
            'updatePosition',
            'applyRate',
            'sendReminders',
            'exportPositions',
            'getAvailableMembers',
            'addPosition',
            'deletePlan'
        ]);
        service.getPlans.and.returnValue(of([plan(4, currentYear), plan(3, currentYear - 1)]));
        service.getPositions.and.returnValue(of({ items: [position], totalItems: 1 }));
        const toast = jasmine.createSpyObj<ToastService>('ToastService', ['success']);
        const confirm = jasmine.createSpyObj<ConfirmService>('ConfirmService', ['confirmReversible', 'confirmDestructive']);
        confirm.confirmReversible.and.callFake((request: ConfirmRequest) => request.accept());
        confirm.confirmDestructive.and.callFake((request: ConfirmRequest) => request.accept());
        const closed = new Subject<unknown>();
        const dialog = { open: jasmine.createSpy('open').and.callFake(() => ({ onClose: closed })) };
        const component = new FinanceMembershipFeesComponent(service, dialog as unknown as DialogService, confirm, toast);
        dialog.open.and.callFake(() => {
            queueMicrotask(() => closed.next(dialogResult));
            return { onClose: closed };
        });
        return { component, service, toast, confirm, dialog };
    }

    it('opens the plan of the current year with the Italian labels of the states', () => {
        const { component, service } = create();
        component.ngOnInit();

        expect(component['plan']?.id).toBe(4);
        expect(component['yearOptions'].map((option) => option.label)).toEqual([String(currentYear), String(currentYear - 1)]);
        expect(service.getPositions).toHaveBeenCalledWith(4, jasmine.objectContaining({ size: 500 }));
        expect(component['statusLabel']('PAID').label).toBe('Versata');
        expect(component['statusLabel']('OVERPAID').label).toBe('Versata in eccesso');
        expect(component['statusLabel']('PARTIALLY_PAID').label).toBe('Parziale');
        expect(component['statusLabel']('UNPAID').label).toBe('Da versare');
        expect(component['statusLabel']('EXEMPT').label).toBe('Esente');
    });

    it('opens the overdue positions from the dashboard', () => {
        const { component, service } = create();
        component.initialAttention = 'overdue';
        component.ngOnInit();

        expect(service.getPositions).toHaveBeenCalledWith(4, jasmine.objectContaining({ overdue: true }));
        expect(component['hasFilters']).toBeTrue();
    });

    it('applies a rate to the chosen positions after the confirmation', () => {
        const { component, service, confirm, toast } = create();
        service.applyRate.and.returnValue(of({ updated: 1 }));
        component.ngOnInit();
        component['selection'] = [position];
        component['applyRateId'] = 2;

        component['applyRate']();

        expect(confirm.confirmReversible.calls.mostRecent().args[0].consequence).toContain('15,00');
        expect(service.applyRate).toHaveBeenCalledWith(4, 2, [18], jasmine.anything());
        expect(toast.success).toHaveBeenCalledWith('Tariffa applicata', 'Aggiornata 1 posizione.');
        expect(component['selection']).toEqual([]);
    });

    it('sends the reminders to the chosen positions or to all the open ones', () => {
        const { component, service, toast } = create();
        service.sendReminders.and.returnValue(of({ sent: 0 }));
        component.ngOnInit();

        component['sendReminders']();
        expect(service.sendReminders).toHaveBeenCalledWith(4, [], jasmine.anything());
        expect(toast.success).toHaveBeenCalledWith('Promemoria', 'Nessun promemoria da inviare oggi.');

        component['selection'] = [position];
        component['sendReminders']();
        expect(service.sendReminders).toHaveBeenCalledWith(4, [18], jasmine.anything());
    });

    it('downloads the positions of the plan in the chosen format', () => {
        const { component, service } = create();
        service.exportPositions.and.returnValue(of(new Blob(['x'])));
        const anchor = document.createElement('a');
        spyOn(anchor, 'click');
        spyOn(document, 'createElement').and.returnValue(anchor);
        component.ngOnInit();

        component['exportPositions']('xlsx');

        expect(service.exportPositions).toHaveBeenCalledWith(4, 'xlsx', jasmine.anything());
        expect(anchor.download).toBe(`quote-${currentYear}.xlsx`);
        expect(anchor.click).toHaveBeenCalled();
    });

    it('reloads the positions when a stale version is refused', async () => {
        const { component, service } = create({ rateId: 1, amountDue: 12, exempt: false, notes: null, version: 0 });
        service.updatePosition.and.returnValue(throwError(() => new Error('finance.feePosition.versionConflict')));
        component.ngOnInit();
        service.getPositions.calls.reset();

        component['editPosition'](position);
        await Promise.resolve();

        expect(service.updatePosition).toHaveBeenCalledWith(18, jasmine.objectContaining({ amountDue: 12, version: 0 }), jasmine.anything());
        expect(service.getPositions).toHaveBeenCalled();
    });

    it('tells the page that a payment changed the movements', async () => {
        const payment: MembershipFeePayment = {
            movementId: 600,
            bookingDate: '2027-02-14',
            accountName: 'Cassa',
            amount: 45,
            allocations: [
                { id: 1, positionId: 18, amount: 30 },
                { id: 2, positionId: 19, amount: 15 }
            ]
        };
        const { component, toast, dialog } = create(payment);
        const changed = jasmine.createSpy('changed');
        component.changed.subscribe(changed);
        component.ngOnInit();

        component['openPayment'](position, 'register');
        await Promise.resolve();

        expect(dialog.open.calls.mostRecent().args[1].inputValues.mode).toBe('register');
        expect(toast.success.calls.mostRecent().args[0]).toBe('Pagamento registrato');
        expect(toast.success.calls.mostRecent().args[1]).toContain('per 2 posizioni');
        expect(changed).toHaveBeenCalled();
    });

    it('reads payments and states again keeping the plan, the filters and the selection', () => {
        const { component, service } = create();
        component.ngOnInit();
        component['selectPlan'](3);
        component['filters'].text = 'Anna';
        component['selection'] = [{ ...position, status: 'PAID', paid: 30, remaining: 0 }];
        const released = { ...plan(3, currentYear - 1), totals: { ...plan(3, currentYear - 1).totals, paid: 0 } };
        service.getPlans.and.returnValue(of([plan(4, currentYear), released]));
        service.getPositions.and.returnValue(of({ items: [position], totalItems: 1 }));
        service.getPositions.calls.reset();

        component.refresh();

        expect(component['plan']).toBe(released);
        expect(service.getPositions).toHaveBeenCalledOnceWith(3, jasmine.objectContaining({ text: 'Anna' }));
        expect(component['positions'][0].status).toBe('UNPAID');
        expect(component['selection'].map((item) => item.id)).toEqual([18]);
    });

    it('opens the plan of the current year when the chosen plan is gone', () => {
        const { component, service } = create();
        component.ngOnInit();
        component['selectPlan'](3);
        service.getPlans.and.returnValue(of([plan(4, currentYear)]));

        component.refresh();

        expect(component['plan']?.id).toBe(4);
    });

    it('adds a member, external or inactive, and labels them', () => {
        const { component, service, toast } = create();
        service.getAvailableMembers.and.returnValue(of([{ id: 7, name: 'Elena Ferri', active: false, external: true }]));
        service.addPosition.and.returnValue(of({ ...position, id: 30, userId: 7, userName: 'Elena Ferri' }));
        component.ngOnInit();

        component['loadMembers']();
        expect(component['memberLabel'](component['members'][0])).toBe('Elena Ferri (esterno, non attivo)');
        component['memberId'] = 7;
        component['addMember']();

        expect(service.addPosition).toHaveBeenCalledWith(4, 7, null, jasmine.anything());
        expect(component['members']).toEqual([]);
        expect(toast.success).toHaveBeenCalledWith('Posizione aggiunta', 'Elena Ferri ha ora una posizione nel piano.');
    });
});
