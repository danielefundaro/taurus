import { DynamicDialogConfig, DynamicDialogRef } from 'primeng/dynamicdialog';
import { MembershipFeePosition, MembershipFeeRate } from '../../module';
import { FeePositionDialogData, FinanceFeePositionDialogComponent } from './finance-fee-position-dialog.component';

const rates: MembershipFeeRate[] = [
    { id: 1, name: 'Ordinaria', amount: 30, defaultRate: true, displayOrder: 0, inUse: true },
    { id: 2, name: 'Ridotta', amount: 15, defaultRate: false, displayOrder: 1, inUse: false }
];

const position = (overrides: Partial<MembershipFeePosition> = {}): MembershipFeePosition => ({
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
    overdue: false,
    notes: null,
    payments: [],
    version: 2,
    ...overrides
});

describe('FinanceFeePositionDialogComponent', () => {
    function create(value: MembershipFeePosition): { component: FinanceFeePositionDialogComponent; close: jasmine.Spy } {
        const close = jasmine.createSpy('close');
        const inputValues: FeePositionDialogData = { position: value, rates };
        const component = new FinanceFeePositionDialogComponent({ close } as unknown as DynamicDialogRef<FinanceFeePositionDialogComponent>, { inputValues } as unknown as DynamicDialogConfig<never, FeePositionDialogData>);
        return { component, close };
    }

    it('leaves the amount empty when the position owes its rate', () => {
        const { component, close } = create(position());

        expect(component['amountDue']).toBeNull();
        component['rateId'] = 2;
        expect(component['rateAmount']).toBe(15);
        component['exempt'] = true;
        component['notes'] = '  Socio onorario ';
        component['save']();

        expect(close).toHaveBeenCalledWith({ rateId: 2, amountDue: null, exempt: true, notes: 'Socio onorario', version: 2 });
    });

    it('keeps a manual correction and refuses a negative amount', () => {
        const { component, close } = create(position({ amountDue: 12, amountOverridden: true }));

        expect(component['amountDue']).toBe(12);
        component['amountDue'] = -1;
        expect(component['amountError']).toBe('L’importo non può essere negativo.');
        component['save']();
        expect(close).not.toHaveBeenCalled();
    });
});
