import { DynamicDialogConfig, DynamicDialogRef } from 'primeng/dynamicdialog';
import { FinancialCategory, MembershipFeePlan, MembershipFeePlanRequest } from '../../module';
import { FeePlanDialogData, FinanceFeePlanDialogComponent } from './finance-fee-plan-dialog.component';

const categories: FinancialCategory[] = [
    { id: 140, name: 'Quote associative', direction: 'INCOME', active: true },
    { id: 141, name: 'Varie', direction: 'BOTH', active: true },
    { id: 142, name: 'Compensi', direction: 'EXPENSE', active: true },
    { id: 143, name: 'Vecchia', direction: 'INCOME', active: false }
];

const plan: MembershipFeePlan = {
    id: 4,
    year: 2027,
    name: 'Quota associativa 2027',
    dueDate: '2027-03-31',
    categoryId: 140,
    categoryName: 'Quote associative',
    currency: 'EUR',
    rates: [
        { id: 1, name: 'Ordinaria', amount: 30, defaultRate: false, displayOrder: 0, inUse: true },
        { id: 2, name: 'Ridotta', amount: 15, defaultRate: true, displayOrder: 1, inUse: false }
    ],
    totals: { positions: 0, due: 0, paid: 0, remaining: 0, exempt: 0, overpaid: 0, fullyPaid: 0, partiallyPaid: 0, unpaid: 0, overdue: 0 },
    version: 6
};

describe('FinanceFeePlanDialogComponent', () => {
    function create(data: Partial<FeePlanDialogData> = {}): { component: FinanceFeePlanDialogComponent; close: jasmine.Spy } {
        const close = jasmine.createSpy('close');
        const inputValues: FeePlanDialogData = { categories, year: 2028, ...data };
        const component = new FinanceFeePlanDialogComponent({ close } as unknown as DynamicDialogRef<FinanceFeePlanDialogComponent>, { inputValues } as unknown as DynamicDialogConfig<never, FeePlanDialogData>);
        return { component, close };
    }

    it('proposes name, due date and the category of the fees for a new plan', () => {
        const { component } = create();

        expect(component['name']).toBe('Quota associativa 2028');
        expect(component['dueDate']).toEqual(new Date(2028, 2, 31));
        expect(component['categoryId']).toBe(140);
        expect(component['categories'].map((category) => category.id)).toEqual([140, 141]);

        component['onYearChange'](2029);
        expect(component['name']).toBe('Quota associativa 2029');
        expect(component['dueDate']?.getFullYear()).toBe(2029);
    });

    it('requires a valid amount and unique names for the rates', () => {
        const { component, close } = create();
        component['rates'][0].amount = 30;
        component['addRate']();
        component['rates'][1].name = 'ordinaria ';
        component['rates'][1].amount = -1;

        expect(component['rateError'](1)).toBe('Indica un importo, anche zero.');
        component['rates'][1].amount = 0;
        expect(component['rateError'](1)).toBe('Nome già usato.');
        component['save']();
        expect(close).not.toHaveBeenCalled();
    });

    it('keeps the rates in use and sends the version of the plan', () => {
        const { component, close } = create({ plan });

        expect(component['defaultIndex']).toBe(1);
        component['removeRate'](0);
        expect(component['rates'].length).toBe(2);
        component['removeRate'](1);
        expect(component['rates'].map((rate) => rate.name)).toEqual(['Ordinaria']);
        expect(component['defaultIndex']).toBe(0);

        component['save']();
        const request = close.calls.mostRecent().args[0] as MembershipFeePlanRequest;
        expect(request.version).toBe(6);
        expect(request.dueDate).toBe('2027-03-31');
        expect(request.rates).toEqual([{ id: 1, name: 'Ordinaria', amount: 30, defaultRate: true }]);
    });
});
